package com.jeffgicharu.karo.ledger.exports;

import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditLog;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import com.jeffgicharu.karo.ledger.reports.Reports;
import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The dashboard's lists and reports as CSV or Excel files. Each export is recorded in the audit log, since it
 * takes families' details out of Karo.
 */
@Service
public class Exports {

    /** More rows than any one school has; a guard against an export that never ends. */
    static final int MAX_ROWS = 50_000;

    private static final int PAGE = 100;

    private final Reports reports;
    private final ReviewQueue queue;
    private final AuditLog audit;
    private final AuditTrail trail;
    private final TransactionTemplate transactions;

    public Exports(
            Reports reports, ReviewQueue queue, AuditLog audit, AuditTrail trail, TransactionTemplate transactions) {
        this.reports = reports;
        this.queue = queue;
        this.audit = audit;
        this.trail = trail;
        this.transactions = transactions;
    }

    public Export export(UUID schoolId, Report report, Format format, Criteria criteria) {
        Table table = switch (report) {
            case ARREARS -> arrears(schoolId, criteria);
            case PAYMENTS -> payments(schoolId, criteria);
            case STUDENTS -> students(schoolId, criteria);
            case DAILY_COLLECTIONS -> daily(schoolId, criteria);
            case TERM_SUMMARY -> termSummary(schoolId, criteria);
            case AUDIT_LOG -> auditLog(schoolId);
        };
        byte[] content = format == Format.CSV ? TableWriter.csv(table) : TableWriter.xlsx(table);
        transactions.executeWithoutResult(status -> trail.record(
                schoolId,
                AuditAction.DATA_EXPORTED,
                "REPORT",
                null,
                table.name() + " exported as " + format.name() + ", "
                        + table.rows().size() + (table.rows().size() == 1 ? " row" : " rows"),
                null,
                null));
        String file = report.fileName() + "-" + reports.today() + "." + format.extension();
        return new Export(file, format.contentType(), content);
    }

    private Table arrears(UUID schoolId, Criteria criteria) {
        var rows = new ArrayList<List<Object>>();
        for (var row : reports.arrears(schoolId, criteria.classId(), criteria.minimumBalanceMinor(), 0, MAX_ROWS)
                .items()) {
            rows.add(Arrays.asList(
                    row.admissionNumber(),
                    row.fullName(),
                    row.className(),
                    row.overdueMinor(),
                    row.oldestUnpaidOn(),
                    row.daysOwing(),
                    row.balanceMinor(),
                    row.guardianName(),
                    row.guardianPhone()));
        }
        return new Table(
                "Arrears",
                List.of(
                        Table.Column.text("Admission number", 16),
                        Table.Column.text("Student", 28),
                        Table.Column.text("Class", 14),
                        Table.Column.money("Overdue (KES)"),
                        Table.Column.date("Overdue since"),
                        Table.Column.number("Days overdue"),
                        Table.Column.money("Total owed (KES)"),
                        Table.Column.text("Guardian", 24),
                        Table.Column.text("Guardian phone", 16)),
                rows);
    }

    private Table payments(UUID schoolId, Criteria criteria) {
        var filter = new ReviewQueue.PaymentFilter(
                criteria.status(), criteria.channel(), criteria.from(), criteria.to(), criteria.search());
        var rows = new ArrayList<List<Object>>();
        for (int page = 0; rows.size() < MAX_ROWS; page++) {
            var items = queue.search(schoolId, filter, page, PAGE).items();
            for (var payment : items) {
                rows.add(Arrays.asList(
                        payment.paidAt(),
                        channel(payment.channel()),
                        payment.externalReference(),
                        payment.accountReference(),
                        payment.payerName(),
                        payment.amountMinor(),
                        payment.amountMinor() - payment.unallocatedMinor(),
                        payment.unallocatedMinor(),
                        status(payment.status())));
            }
            if (items.size() < PAGE) {
                break;
            }
        }
        return new Table(
                "Payments",
                List.of(
                        Table.Column.dateTime("Paid at"),
                        Table.Column.text("Channel", 14),
                        Table.Column.text("Reference", 16),
                        Table.Column.text("Account typed", 20),
                        Table.Column.text("Payer", 24),
                        Table.Column.money("Amount (KES)"),
                        Table.Column.money("Applied (KES)"),
                        Table.Column.money("Not applied (KES)"),
                        Table.Column.text("Status", 18)),
                rows);
    }

    private Table students(UUID schoolId, Criteria criteria) {
        var rows = new ArrayList<List<Object>>();
        for (int page = 0; rows.size() < MAX_ROWS; page++) {
            var items = reports.students(schoolId, criteria.search(), criteria.classId(), page, PAGE)
                    .items();
            for (var student : items) {
                rows.add(Arrays.asList(
                        student.admissionNumber(),
                        student.fullName(),
                        student.className(),
                        student.active() ? "Active" : "Left",
                        student.balanceMinor()));
            }
            if (items.size() < PAGE) {
                break;
            }
        }
        return new Table(
                "Students",
                List.of(
                        Table.Column.text("Admission number", 16),
                        Table.Column.text("Student", 28),
                        Table.Column.text("Class", 14),
                        Table.Column.text("Status", 10),
                        Table.Column.money("Balance (KES)")),
                rows);
    }

    private Table daily(UUID schoolId, Criteria criteria) {
        LocalDate to = criteria.to() != null ? criteria.to() : reports.today();
        LocalDate from = criteria.from() != null ? criteria.from() : to.minusDays(29);
        var rows = new ArrayList<List<Object>>();
        for (var day : reports.dailyCollections(schoolId, from, to)) {
            rows.add(Arrays.asList(
                    day.date(), day.payments(), day.receivedMinor(), day.appliedMinor(), day.waitingMinor()));
        }
        return new Table(
                "Daily collections",
                List.of(
                        Table.Column.date("Date"),
                        Table.Column.number("Payments"),
                        Table.Column.money("Received (KES)"),
                        Table.Column.money("Applied (KES)"),
                        Table.Column.money("Not applied (KES)")),
                rows);
    }

    private Table termSummary(UUID schoolId, Criteria criteria) {
        var summary = reports.termSummary(schoolId, criteria.termId()).orElseThrow(() -> new NotFoundException("Term"));
        var rows = new ArrayList<List<Object>>();
        for (var c : summary.classes()) {
            rows.add(Arrays.asList(
                    c.className(),
                    c.students(),
                    c.billedMinor(),
                    c.creditedMinor(),
                    c.collectedMinor(),
                    c.outstandingMinor(),
                    c.rate()));
        }
        rows.add(Arrays.asList(
                "All classes",
                summary.students(),
                summary.billedMinor(),
                summary.creditedMinor(),
                summary.collectedMinor(),
                summary.outstandingMinor(),
                summary.rate()));
        return new Table(
                "Term summary " + summary.term().name(),
                List.of(
                        Table.Column.text("Class", 16),
                        Table.Column.number("Students"),
                        Table.Column.money("Billed (KES)"),
                        Table.Column.money("Credits (KES)"),
                        Table.Column.money("Collected (KES)"),
                        Table.Column.money("Outstanding (KES)"),
                        Table.Column.percent("Collected")),
                rows);
    }

    private Table auditLog(UUID schoolId) {
        var rows = new ArrayList<List<Object>>();
        for (int page = 0; rows.size() < MAX_ROWS; page++) {
            var items =
                    audit.entries(schoolId, AuditLog.Filter.NONE, page, PAGE).items();
            for (var entry : items) {
                rows.add(Arrays.asList(
                        entry.occurredAt(), entry.actorName(), entry.action().label(), entry.summary()));
            }
            if (items.size() < PAGE) {
                break;
            }
        }
        return new Table(
                "Audit log",
                List.of(
                        Table.Column.dateTime("When"),
                        Table.Column.text("Who", 22),
                        Table.Column.text("What", 22),
                        Table.Column.text("Details", 80)),
                rows);
    }

    private static String channel(String channel) {
        return switch (channel) {
            case "MPESA_C2B" -> "M-Pesa";
            case "BANK_FILE" -> "Bank statement";
            case "BANK_FEED" -> "Bank feed";
            default -> channel;
        };
    }

    private static String status(String status) {
        return switch (status) {
            case "MATCHED" -> "Applied";
            case "PARTIALLY_ALLOCATED" -> "Partly applied";
            case "UNMATCHED" -> "Waiting for review";
            case "REFUND_REQUESTED" -> "Refund requested";
            case "REFUNDED" -> "Refunded";
            default -> status;
        };
    }

    public enum Report {
        ARREARS("arrears"),
        PAYMENTS("payments"),
        STUDENTS("students"),
        DAILY_COLLECTIONS("daily-collections"),
        TERM_SUMMARY("term-summary"),
        AUDIT_LOG("audit-log");

        private final String fileName;

        Report(String fileName) {
            this.fileName = fileName;
        }

        public String fileName() {
            return fileName;
        }

        public static Report fromFileName(String name) {
            return Arrays.stream(values())
                    .filter(r -> r.fileName.equals(name))
                    .findFirst()
                    .orElseThrow(() -> new NotFoundException("Report"));
        }
    }

    public enum Format {
        CSV("csv", "text/csv; charset=utf-8"),
        XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

        private final String extension;
        private final String contentType;

        Format(String extension, String contentType) {
            this.extension = extension;
            this.contentType = contentType;
        }

        public String extension() {
            return extension;
        }

        public String contentType() {
            return contentType;
        }

        public static Format fromExtension(String extension) {
            try {
                return valueOf(extension.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new SetupRuleException("Export as csv or xlsx");
            }
        }
    }

    /** Optional filters; each report uses the ones that apply to it. */
    public record Criteria(
            UUID classId,
            Long minimumBalanceMinor,
            UUID termId,
            String status,
            String channel,
            LocalDate from,
            LocalDate to,
            String search) {}

    public record Export(String fileName, String contentType, byte[] content) {}
}
