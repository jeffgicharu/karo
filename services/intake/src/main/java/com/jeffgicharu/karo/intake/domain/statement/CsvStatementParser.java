package com.jeffgicharu.karo.intake.domain.statement;

import java.io.IOException;
import java.io.Reader;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Reads bank statements exported to CSV. Banks name their columns differently, so each column is found by
 * any of its common names: a date, a narrative, an optional reference, and either separate credit and debit
 * columns or one signed amount. Rows before the header (bank name, account, period) are skipped.
 */
public final class CsvStatementParser {

    private static final List<String> DATE =
            List.of("value date", "transaction date", "posting date", "date", "txn date");
    private static final List<String> NARRATIVE =
            List.of("narrative", "description", "details", "particulars", "transaction details");
    private static final List<String> REFERENCE =
            List.of("reference", "ref", "transaction reference", "bank reference", "cheque/ref", "ref no");
    private static final List<String> CREDIT =
            List.of("credit", "credits", "money in", "deposits", "deposit", "cr", "paid in");
    private static final List<String> DEBIT =
            List.of("debit", "debits", "money out", "withdrawals", "withdrawal", "dr", "paid out");
    private static final List<String> AMOUNT = List.of("amount", "transaction amount");

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/uuuu"),
            DateTimeFormatter.ofPattern("d-M-uuuu"),
            new DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern("d-MMM-uuuu")
                    .toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern("d MMM uuuu")
                    .toFormatter(Locale.ENGLISH));

    public Statement parse(Reader reader) throws IOException {
        List<CSVRecord> records;
        try (CSVParser parser = CSVFormat.DEFAULT
                .builder()
                .setTrim(true)
                .setIgnoreEmptyLines(true)
                .get()
                .parse(reader)) {
            records = parser.getRecords();
        }
        int headerRow = -1;
        Map<String, Integer> columns = Map.of();
        for (int i = 0; i < Math.min(records.size(), 20); i++) {
            Map<String, Integer> candidate = header(records.get(i));
            if (find(candidate, DATE).isPresent()
                    && (find(candidate, CREDIT).isPresent()
                            || find(candidate, AMOUNT).isPresent())) {
                headerRow = i;
                columns = candidate;
                break;
            }
        }
        if (headerRow < 0) {
            throw new StatementFormatException(
                    "No header row found. The file needs a date column and either a credit or an amount column.");
        }
        int date = find(columns, DATE).orElseThrow();
        Optional<Integer> narrative = find(columns, NARRATIVE);
        Optional<Integer> reference = find(columns, REFERENCE);
        Optional<Integer> credit = find(columns, CREDIT);
        Optional<Integer> debit = find(columns, DEBIT);
        Optional<Integer> amount = find(columns, AMOUNT);

        List<StatementLine> lines = new ArrayList<>();
        for (int i = headerRow + 1; i < records.size(); i++) {
            CSVRecord record = records.get(i);
            int row = i + 1;
            String dateText = cell(record, date);
            if (dateText.isEmpty() || dateText.toLowerCase(Locale.ROOT).contains("total")) {
                continue; // closing-balance and total rows
            }
            LocalDate valueDate = date(dateText, row);
            String text = narrative.map(c -> cell(record, c)).orElse("");
            String ref = reference.map(c -> cell(record, c)).orElse(null);
            try {
                if (credit.isPresent() && !cell(record, credit.get()).isEmpty()) {
                    lines.add(new StatementLine(
                            valueDate,
                            Money.minorUnits(cell(record, credit.get()), false),
                            StatementLine.Direction.CREDIT,
                            ref,
                            null,
                            text));
                } else if (debit.isPresent() && !cell(record, debit.get()).isEmpty()) {
                    lines.add(new StatementLine(
                            valueDate,
                            Money.minorUnits(cell(record, debit.get()), false),
                            StatementLine.Direction.DEBIT,
                            ref,
                            null,
                            text));
                } else if (amount.isPresent() && !cell(record, amount.get()).isEmpty()) {
                    String signed = cell(record, amount.get());
                    boolean out = signed.startsWith("-") || signed.startsWith("(");
                    long minor = Money.minorUnits(signed.replaceAll("[-()]", ""), false);
                    lines.add(new StatementLine(
                            valueDate,
                            minor,
                            out ? StatementLine.Direction.DEBIT : StatementLine.Direction.CREDIT,
                            ref,
                            null,
                            text));
                }
            } catch (StatementFormatException e) {
                throw new StatementFormatException("Row " + row + ": " + e.getMessage());
            }
        }
        return new Statement(null, lines);
    }

    private static Map<String, Integer> header(CSVRecord record) {
        return java.util.stream.IntStream.range(0, record.size())
                .boxed()
                .collect(Collectors.toMap(
                        i -> record.get(i)
                                .toLowerCase(Locale.ROOT)
                                .replaceAll("[^a-z/ ]", "")
                                .strip(),
                        i -> i,
                        (first, second) -> first));
    }

    private static Optional<Integer> find(Map<String, Integer> columns, List<String> names) {
        return names.stream().filter(columns::containsKey).map(columns::get).findFirst();
    }

    private static String cell(CSVRecord record, int column) {
        return column < record.size() ? record.get(column).strip() : "";
    }

    private static LocalDate date(String text, int row) {
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return LocalDate.parse(text, format);
            } catch (DateTimeParseException e) {
                // try the next format
            }
        }
        throw new StatementFormatException("Row " + row + ": not a date: " + text);
    }
}
