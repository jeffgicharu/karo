package com.jeffgicharu.karo.intake.domain.statement;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads SWIFT MT940 customer statements, the format Kenyan banks offer corporate customers for automated
 * reconciliation. Only the fields Karo needs are read:
 *
 * <ul>
 *   <li>{@code :25:} the account;
 *   <li>{@code :61:} each statement line: value date, credit or debit mark, amount (comma as decimal
 *       separator), the depositor's reference and, after {@code //}, the bank's reference;
 *   <li>{@code :86:} the narrative that follows a line, which may run over several lines.
 * </ul>
 */
public final class Mt940Parser {

    /** Value date, optional entry date, mark (C, D, RC, RD), optional funds code, amount, type, references. */
    private static final Pattern STATEMENT_LINE = Pattern.compile(
            "^(\\d{6})(\\d{4})?(RC|RD|C|D)([A-Z])?(\\d+,\\d{0,2})([NSF][A-Z0-9]{3})([^\\n]*?)(?://([^\\n]*))?(?:\\n(.*))?$",
            Pattern.DOTALL);

    private static final DateTimeFormatter YYMMDD = DateTimeFormatter.ofPattern("yyMMdd");

    public Statement parse(String text) {
        String account = null;
        List<StatementLine> lines = new ArrayList<>();
        PendingLine pending = null;
        for (Field field : fields(text)) {
            switch (field.tag()) {
                case "25" ->
                    account = field.value().contains("/")
                            ? field.value()
                                    .substring(field.value().indexOf('/') + 1)
                                    .strip()
                            : field.value().strip();
                case "61" -> {
                    if (pending != null) {
                        lines.add(pending.toLine(""));
                    }
                    pending = statementLine(field.value());
                }
                case "86" -> {
                    if (pending != null) {
                        lines.add(pending.toLine(field.value().replaceAll("\\s*\\n\\s*", " ")));
                        pending = null;
                    }
                }
                default -> {
                    if (pending != null
                            && (field.tag().equals("62F") || field.tag().equals("62M"))) {
                        lines.add(pending.toLine(""));
                        pending = null;
                    }
                }
            }
        }
        if (pending != null) {
            lines.add(pending.toLine(""));
        }
        if (account == null && lines.isEmpty()) {
            throw new StatementFormatException("Not an MT940 statement: no :25: account or :61: lines");
        }
        return new Statement(account, lines);
    }

    private static PendingLine statementLine(String value) {
        Matcher match = STATEMENT_LINE.matcher(value.strip());
        if (!match.matches()) {
            throw new StatementFormatException(
                    "Unreadable :61: line: " + value.lines().findFirst().orElse(""));
        }
        LocalDate valueDate;
        try {
            valueDate = LocalDate.parse(match.group(1), YYMMDD);
        } catch (DateTimeParseException e) {
            throw new StatementFormatException("Bad value date in :61: line: " + match.group(1));
        }
        String mark = match.group(3);
        // A reversal of a credit takes money out, and a reversal of a debit puts it back.
        StatementLine.Direction direction = switch (mark) {
            case "C", "RD" -> StatementLine.Direction.CREDIT;
            default -> StatementLine.Direction.DEBIT;
        };
        long amount = Money.minorUnits(match.group(5), true);
        return new PendingLine(valueDate, amount, direction, match.group(8), match.group(7));
    }

    private static List<Field> fields(String text) {
        List<Field> fields = new ArrayList<>();
        Matcher tag = Pattern.compile("(?m)^:(\\d{2}[A-Z]?):").matcher(text.replace("\r\n", "\n"));
        String normalised = text.replace("\r\n", "\n");
        int previousStart = -1;
        String previousTag = null;
        while (tag.find()) {
            if (previousTag != null) {
                fields.add(new Field(
                        previousTag,
                        normalised.substring(previousStart, tag.start()).strip()));
            }
            previousTag = tag.group(1);
            previousStart = tag.end();
        }
        if (previousTag != null) {
            String rest = normalised.substring(previousStart);
            int end = rest.indexOf("\n-");
            fields.add(new Field(previousTag, (end >= 0 ? rest.substring(0, end) : rest).strip()));
        }
        return fields;
    }

    private record Field(String tag, String value) {}

    private record PendingLine(
            LocalDate valueDate,
            long amountMinor,
            StatementLine.Direction direction,
            String bankReference,
            String customerReference) {

        StatementLine toLine(String narrative) {
            return new StatementLine(valueDate, amountMinor, direction, bankReference, customerReference, narrative);
        }
    }
}
