package com.jeffgicharu.karo.demo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The demo school's year, on the Kenyan school calendar: three terms with a long break over December. The
 * ledger replays the last finished term from it, and the traffic simulator is busiest around term starts.
 */
public final class DemoCalendar {

    private DemoCalendar() {}

    /** The term a school is in or about to start, and the one before it. */
    public record Terms(TermDates previous, TermDates next) {

        public static Terms around(LocalDate today) {
            List<TermDates> all = terms(today.getYear() - 1, today.getYear() + 1);
            TermDates next = all.stream()
                    .filter(t -> !t.endsOn().isBefore(today))
                    .findFirst()
                    .orElseThrow();
            TermDates previous = all.get(all.indexOf(next) - 1);
            return new Terms(previous, next);
        }
    }

    public record TermDates(String name, LocalDate startsOn, LocalDate endsOn) {

        /** Fees are invoiced a week before a term starts, or five weeks before when it follows a long break. */
        public LocalDate invoicedOn() {
            return startsOn.getMonthValue() == 1 ? startsOn.minusDays(35) : startsOn.minusDays(7);
        }
    }

    /** Every term from the first year to the last, in order. */
    public static List<TermDates> terms(int fromYear, int toYear) {
        List<TermDates> all = new ArrayList<>();
        for (int year = fromYear; year <= toYear; year++) {
            all.add(new TermDates("Term 1 " + year, LocalDate.of(year, 1, 5), LocalDate.of(year, 4, 2)));
            all.add(new TermDates("Term 2 " + year, LocalDate.of(year, 4, 27), LocalDate.of(year, 7, 31)));
            all.add(new TermDates("Term 3 " + year, LocalDate.of(year, 8, 31), LocalDate.of(year, 11, 13)));
        }
        return all;
    }
}
