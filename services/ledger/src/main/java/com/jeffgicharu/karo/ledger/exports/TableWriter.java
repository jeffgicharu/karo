package com.jeffgicharu.karo.ledger.exports;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

/**
 * Writes a table as CSV or as an Excel workbook. Money becomes shillings with two decimals, numbers in Excel so
 * a bursar can add them up; times are Nairobi times.
 */
final class TableWriter {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private TableWriter() {}

    /**
     * UTF-8 with a byte-order mark, so Excel opens names with accents correctly. Text that a spreadsheet would
     * read as a formula (starting with =, +, - or @) is prefixed with an apostrophe: a payer's name typed into
     * M-Pesa must never run as a formula on the bursar's computer.
     */
    static byte[] csv(Table table) {
        var out = new StringBuilder("\uFEFF");
        line(out, table.columns().stream().map(Table.Column::heading).toList());
        for (List<Object> row : table.rows()) {
            List<String> cells = new ArrayList<>(row.size());
            for (int c = 0; c < row.size(); c++) {
                Table.Kind kind = table.columns().get(c).kind();
                String text = text(kind, row.get(c));
                cells.add(kind == Table.Kind.TEXT ? defused(text) : text);
            }
            line(out, cells);
        }
        return out.toString().getBytes(UTF_8);
    }

    private static void line(StringBuilder out, List<String> cells) {
        for (int c = 0; c < cells.size(); c++) {
            if (c > 0) {
                out.append(',');
            }
            String cell = cells.get(c);
            if (cell.indexOf(',') >= 0
                    || cell.indexOf('"') >= 0
                    || cell.indexOf('\n') >= 0
                    || cell.indexOf('\r') >= 0) {
                out.append('"').append(cell.replace("\"", "\"\"")).append('"');
            } else {
                out.append(cell);
            }
        }
        out.append("\r\n");
    }

    static String defused(String text) {
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            return "'" + text;
        }
        return text;
    }

    static byte[] xlsx(Table table) {
        var bytes = new ByteArrayOutputStream();
        try (Workbook workbook = new Workbook(bytes, "Karo", "1.0")) {
            Worksheet sheet = workbook.newWorksheet(table.name());
            for (int c = 0; c < table.columns().size(); c++) {
                Table.Column column = table.columns().get(c);
                sheet.value(0, c, column.heading());
                sheet.style(0, c).bold().fillColor("E8EEF5").set();
                sheet.width(c, column.width());
            }
            int r = 1;
            for (List<Object> row : table.rows()) {
                for (int c = 0; c < row.size(); c++) {
                    cell(sheet, r, c, table.columns().get(c).kind(), row.get(c));
                }
                r++;
            }
            sheet.freezePane(0, 1);
            if (!table.rows().isEmpty()) {
                sheet.setAutoFilter(0, 0, table.columns().size() - 1);
            }
            workbook.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void cell(Worksheet sheet, int r, int c, Table.Kind kind, Object value) {
        if (value == null) {
            return;
        }
        switch (kind) {
            case MONEY -> {
                sheet.value(r, c, BigDecimal.valueOf((Long) value, 2));
                sheet.style(r, c).format("#,##0.00").set();
            }
            case PERCENT -> {
                sheet.value(r, c, (Number) value);
                sheet.style(r, c).format("0.0%").set();
            }
            case NUMBER -> sheet.value(r, c, (Number) value);
            case DATE -> {
                sheet.value(r, c, (LocalDate) value);
                sheet.style(r, c).format("yyyy-mm-dd").set();
            }
            case DATE_TIME -> {
                sheet.value(r, c, ((Instant) value).atZone(NAIROBI).toLocalDateTime());
                sheet.style(r, c).format("yyyy-mm-dd hh:mm").set();
            }
            case TEXT -> sheet.value(r, c, String.valueOf(value));
        }
    }

    private static String text(Table.Kind kind, Object value) {
        if (value == null) {
            return "";
        }
        return switch (kind) {
            case MONEY -> BigDecimal.valueOf((Long) value, 2).toPlainString();
            case PERCENT ->
                BigDecimal.valueOf(((Number) value).doubleValue() * 100)
                        .setScale(1, java.math.RoundingMode.HALF_UP)
                        .toPlainString();
            case DATE_TIME -> MINUTE.format(((Instant) value).atZone(NAIROBI));
            default -> String.valueOf(value);
        };
    }
}
