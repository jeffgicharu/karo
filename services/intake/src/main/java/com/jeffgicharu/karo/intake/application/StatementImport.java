package com.jeffgicharu.karo.intake.application;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import com.jeffgicharu.karo.intake.domain.PayerPhone;
import com.jeffgicharu.karo.intake.domain.statement.CsvStatementParser;
import com.jeffgicharu.karo.intake.domain.statement.Mt940Parser;
import com.jeffgicharu.karo.intake.domain.statement.Statement;
import com.jeffgicharu.karo.intake.domain.statement.StatementFormatException;
import com.jeffgicharu.karo.intake.domain.statement.StatementLine;
import java.io.IOException;
import java.io.StringReader;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Imports a bank statement uploaded by a school. Each credit becomes a payment, through the same intake path
 * as M-Pesa, so it is stored once and announced once. Debits are ignored: Karo tracks money coming in.
 */
@Service
public class StatementImport {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final Pattern PHONE_IN_TEXT = Pattern.compile("(?<!\\d)(?:\\+?254|0)([17]\\d{8})(?!\\d)");

    private final PaymentIntake intake;
    private final CollectionAccounts accounts;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    public StatementImport(PaymentIntake intake, CollectionAccounts accounts, JdbcClient jdbc, JsonMapper json) {
        this.intake = intake;
        this.accounts = accounts;
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param callerToken the uploader's own token, used to ask the ledger which accounts their school owns
     * @throws StatementRejectedException if the account is not the school's, the file was already imported, or
     *     the file cannot be read
     */
    public ImportSummary importStatement(
            UUID schoolId,
            String accountNumber,
            String fileName,
            byte[] content,
            String uploadedBy,
            String callerToken) {
        String account = accountNumber.replaceAll("\\s", "");
        if (!accounts.isBankAccountOf(account, callerToken)) {
            throw new StatementRejectedException("Account " + account + " is not one of your school's bank accounts");
        }
        String fingerprint = sha256(content);
        Optional<Instant> previous = jdbc.sql(
                        "select uploaded_at from statement_import where account_number = :account and file_sha256 = :sha")
                .param("account", account)
                .param("sha", fingerprint)
                .query(java.sql.Timestamp.class)
                .optional()
                .map(java.sql.Timestamp::toInstant);
        if (previous.isPresent()) {
            throw new StatementRejectedException("This exact file was already imported at " + previous.get());
        }
        String text = new String(content, UTF_8);
        boolean mt940 = text.contains(":61:") || text.stripLeading().startsWith(":20:") || text.contains("{4:");
        Statement statement;
        try {
            statement = mt940 ? new Mt940Parser().parse(text) : new CsvStatementParser().parse(new StringReader(text));
        } catch (StatementFormatException e) {
            throw new StatementRejectedException(e.getMessage());
        } catch (IOException e) {
            throw new StatementRejectedException("The file could not be read");
        }
        if (statement.accountNumber() != null
                && !statement.accountNumber().replaceAll("\\s", "").equals(account)) {
            throw new StatementRejectedException(
                    "The statement is for account " + statement.accountNumber() + ", not " + account);
        }

        int accepted = 0;
        int duplicates = 0;
        Map<String, Integer> seen = new HashMap<>();
        for (StatementLine line : statement.credits()) {
            IncomingPayment payment = toPayment(account, line, seen);
            if (intake.accept(payment) == PaymentIntake.Outcome.ACCEPTED) {
                accepted++;
            } else {
                duplicates++;
            }
        }
        ImportSummary summary = new ImportSummary(
                UUID.randomUUID(),
                account,
                mt940 ? "MT940" : "CSV",
                statement.lines().size(),
                statement.credits().size(),
                accepted,
                duplicates);
        record(schoolId, fileName, fingerprint, summary, uploadedBy);
        return summary;
    }

    private IncomingPayment toPayment(String account, StatementLine line, Map<String, Integer> seen) {
        String reference = line.bankReference();
        if (reference == null) {
            // Without a bank reference, a line is identified by its content. Identical lines in one file are
            // distinct payments, so each repeat gets its own number; an overlapping statement numbers them alike.
            String content = account + "|" + line.valueDate() + "|" + line.amountMinor() + "|" + line.narrative();
            int occurrence = seen.merge(content, 1, Integer::sum);
            reference =
                    "L" + sha256((content + "|" + occurrence).getBytes(UTF_8)).substring(0, 24);
        }
        String accountReference = line.customerReference() != null ? line.customerReference() : line.narrative();
        return new IncomingPayment(
                PaymentChannel.BANK_FILE,
                account,
                reference,
                accountReference,
                line.amountMinor(),
                "KES",
                line.valueDate().atTime(12, 0).atZone(NAIROBI).toInstant(),
                null,
                phoneIn(line.narrative()),
                line.narrative(),
                json.writeValueAsString(line));
    }

    private static PayerPhone phoneIn(String narrative) {
        Matcher match = PHONE_IN_TEXT.matcher(narrative);
        return match.find() ? PayerPhone.parse("254" + match.group(1)) : PayerPhone.UNKNOWN;
    }

    private void record(UUID schoolId, String fileName, String fingerprint, ImportSummary summary, String uploadedBy) {
        jdbc.sql("""
                        insert into statement_import (id, school_id, account_number, format, file_name, file_sha256, lines,
                                                      credits, accepted, duplicates, uploaded_by)
                        values (:id, :school, :account, :format, :fileName, :sha, :lines, :credits, :accepted,
                                :duplicates, :uploadedBy)
                        """)
                .param("id", summary.importId())
                .param("school", schoolId)
                .param("account", summary.accountNumber())
                .param("format", summary.format())
                .param("fileName", fileName)
                .param("sha", fingerprint)
                .param("lines", summary.lines())
                .param("credits", summary.credits())
                .param("accepted", summary.accepted())
                .param("duplicates", summary.duplicates())
                .param("uploadedBy", uploadedBy)
                .update();
    }

    public List<ImportSummary> history(UUID schoolId) {
        return jdbc.sql("""
                        select id, account_number, format, lines, credits, accepted, duplicates
                        from statement_import where school_id = :school order by uploaded_at desc limit 100
                        """)
                .param("school", schoolId)
                .query((rs, n) -> new ImportSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("account_number"),
                        rs.getString("format"),
                        rs.getInt("lines"),
                        rs.getInt("credits"),
                        rs.getInt("accepted"),
                        rs.getInt("duplicates")))
                .list();
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /**
     * @param accepted credits recorded as new payments
     * @param duplicates credits already recorded from an earlier, overlapping statement
     */
    public record ImportSummary(
            UUID importId, String accountNumber, String format, int lines, int credits, int accepted, int duplicates) {}

    /** The file was not imported; the message says why. */
    public static class StatementRejectedException extends RuntimeException {
        public StatementRejectedException(String message) {
            super(message);
        }
    }
}
