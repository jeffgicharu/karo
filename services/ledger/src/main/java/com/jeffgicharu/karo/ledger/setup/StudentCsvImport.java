package com.jeffgicharu.karo.ledger.setup;

import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Imports students and guardians from a spreadsheet saved as CSV. Each row is applied in its own
 * transaction, so one bad row is reported and skipped without undoing the rest.
 *
 * <p>Columns (header names are case-insensitive; only the first two are required):
 * {@code admission_number, full_name, class, stream, guardian_name, guardian_phone, guardian_relationship,
 * guardian2_name, guardian2_phone, guardian2_relationship, optional_items}. {@code optional_items} lists fee
 * item codes separated by semicolons, for example {@code TRANSPORT;LUNCH}.
 */
@Service
public class StudentCsvImport {

    static final int MAX_ROWS = 10_000;

    private final StudentDirectory directory;
    private final TransactionTemplate transactions;
    private final AuditTrail audit;

    public StudentCsvImport(StudentDirectory directory, TransactionTemplate transactions, AuditTrail audit) {
        this.directory = directory;
        this.transactions = transactions;
        this.audit = audit;
    }

    public ImportReport importStudents(UUID schoolId, Reader csv) throws IOException {
        CSVFormat format = CSVFormat.DEFAULT
                .builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .setIgnoreHeaderCase(true)
                .get();
        int created = 0;
        int updated = 0;
        List<RowError> errors = new ArrayList<>();
        try (CSVParser parser = format.parse(csv)) {
            Map<String, String> headers = parser.getHeaderNames().stream()
                    .collect(Collectors.toMap(h -> h.toLowerCase(Locale.ROOT), Function.identity(), (a, b) -> a));
            if (!headers.containsKey("admission_number") || !headers.containsKey("full_name")) {
                throw new SetupRuleException("The file needs admission_number and full_name columns");
            }
            for (CSVRecord record : parser) {
                long row = record.getRecordNumber() + 1; // the header is row 1, as in a spreadsheet
                if (record.getRecordNumber() > MAX_ROWS) {
                    errors.add(new RowError(row, "Too many rows; import at most " + MAX_ROWS + " at a time"));
                    break;
                }
                try {
                    StudentDirectory.Enrolment enrolment = toEnrolment(record, headers);
                    Boolean isNew = transactions.execute(status -> directory.enrolOrUpdate(schoolId, enrolment));
                    if (Boolean.TRUE.equals(isNew)) {
                        created++;
                    } else {
                        updated++;
                    }
                } catch (SetupRuleException | NotFoundException e) {
                    errors.add(new RowError(row, e.getMessage()));
                } catch (DataAccessException e) {
                    errors.add(new RowError(row, "Could not save this row; check for duplicates"));
                }
            }
        }
        int added = created;
        int changed = updated;
        int failed = errors.size();
        if (added + changed + failed > 0) {
            transactions.executeWithoutResult(status -> audit.record(
                    schoolId,
                    AuditAction.STUDENTS_IMPORTED,
                    "SCHOOL",
                    schoolId,
                    "Student list imported: " + added + " new, " + changed + " updated, " + failed
                            + (failed == 1 ? " row" : " rows") + " with problems",
                    null,
                    null));
        }
        return new ImportReport(created, updated, List.copyOf(errors));
    }

    private static StudentDirectory.Enrolment toEnrolment(CSVRecord record, Map<String, String> headers) {
        String admission = value(record, headers, "admission_number");
        String name = value(record, headers, "full_name");
        if (admission == null) {
            throw new SetupRuleException("admission_number is empty");
        }
        if (name == null) {
            throw new SetupRuleException("full_name is empty");
        }
        if (admission.length() > 40 || name.length() > 200) {
            throw new SetupRuleException("admission_number or full_name is too long");
        }
        List<StudentDirectory.GuardianDetails> guardians = new ArrayList<>();
        for (String prefix : List.of("guardian", "guardian2")) {
            String guardianName = value(record, headers, prefix + "_name");
            String phone = value(record, headers, prefix + "_phone");
            if (phone != null) {
                guardians.add(new StudentDirectory.GuardianDetails(
                        guardianName == null ? "Guardian of " + name : guardianName,
                        phone,
                        value(record, headers, prefix + "_relationship")));
            }
        }
        String items = value(record, headers, "optional_items");
        List<String> optionalItems = items == null
                ? (headers.containsKey("optional_items") ? List.of() : null)
                : Arrays.stream(items.split(";"))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList();
        return new StudentDirectory.Enrolment(
                admission,
                name,
                value(record, headers, "class"),
                value(record, headers, "stream"),
                guardians,
                optionalItems);
    }

    private static String value(CSVRecord record, Map<String, String> headers, String column) {
        String header = headers.get(column);
        if (header == null || !record.isMapped(header) || !record.isSet(header)) {
            return null;
        }
        String value = record.get(header);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** @param row the spreadsheet row number, counting the header as row 1 */
    public record RowError(long row, String message) {}

    public record ImportReport(int created, int updated, List<RowError> errors) {}
}
