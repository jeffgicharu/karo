package com.jeffgicharu.karo.ledger.exports;

import java.util.List;

/**
 * A report as rows and typed columns, ready to write as CSV or Excel.
 *
 * @param rows one list of cells per row, in column order; a MONEY cell is a Long of minor units
 */
public record Table(String name, List<Column> columns, List<List<Object>> rows) {

    public record Column(String heading, Kind kind, double width) {
        public static Column text(String heading, double width) {
            return new Column(heading, Kind.TEXT, width);
        }

        public static Column money(String heading) {
            return new Column(heading, Kind.MONEY, 16);
        }

        public static Column number(String heading) {
            return new Column(heading, Kind.NUMBER, 12);
        }

        public static Column percent(String heading) {
            return new Column(heading, Kind.PERCENT, 12);
        }

        public static Column date(String heading) {
            return new Column(heading, Kind.DATE, 13);
        }

        public static Column dateTime(String heading) {
            return new Column(heading, Kind.DATE_TIME, 18);
        }
    }

    public enum Kind {
        TEXT,
        MONEY,
        NUMBER,
        PERCENT,
        DATE,
        DATE_TIME
    }
}
