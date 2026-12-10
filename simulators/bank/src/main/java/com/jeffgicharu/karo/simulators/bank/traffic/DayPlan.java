package com.jeffgicharu.karo.simulators.bank.traffic;

import com.jeffgicharu.karo.demo.DemoCalendar;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

/**
 * How busy a day is for a school of the demo's size: a dozen or so payments on an ordinary day, about twice as
 * many in the fortnight around a term start (when fees fall due), fewer at weekends and over the holidays, and
 * within a day, more before work, at lunch and in the evening.
 */
final class DayPlan {

    private final double perOrdinaryDay;

    DayPlan(double perOrdinaryDay) {
        this.perOrdinaryDay = perOrdinaryDay;
    }

    /** The payments to expect on a day. */
    double expected(LocalDate day) {
        double factor = 1.0;
        long toStart = daysToNearestTermStart(day);
        if (toStart >= -3 && toStart <= 3) {
            factor = 2.0; // the days around the due date
        } else if (toStart >= -14 && toStart <= 10) {
            factor = 1.5; // the run-up to term and its first fortnight
        } else if (inHoliday(day)) {
            factor = 0.6;
        }
        if (day.getDayOfWeek() == DayOfWeek.SATURDAY) {
            factor *= 0.7;
        } else if (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
            factor *= 0.3;
        }
        return perOrdinaryDay * factor;
    }

    /** How much of the day's traffic falls in an hour, relative to an even spread. */
    static double hourWeight(LocalTime time) {
        int hour = time.getHour();
        if (hour >= 7 && hour < 9) return 1.3;
        if (hour >= 12 && hour < 14) return 1.3;
        if (hour >= 17 && hour < 20) return 1.5;
        return 0.6;
    }

    /** The sum of the hour weights over the open hours, so a day's chances add up to its expected count. */
    static double weightOfDay(LocalTime opens, LocalTime closes) {
        double total = 0;
        for (LocalTime hour = opens; hour.isBefore(closes); hour = hour.plusHours(1)) {
            total += hourWeight(hour);
            if (hour.getHour() == 23) {
                break;
            }
        }
        return total;
    }

    /** Negative before a term starts, positive after; the nearest start either way. */
    private static long daysToNearestTermStart(LocalDate day) {
        long best = Long.MAX_VALUE;
        for (var term : DemoCalendar.terms(day.getYear() - 1, day.getYear() + 1)) {
            long distance = ChronoUnit.DAYS.between(term.startsOn(), day);
            if (Math.abs(distance) < Math.abs(best)) {
                best = distance;
            }
        }
        return best;
    }

    private static boolean inHoliday(LocalDate day) {
        return DemoCalendar.terms(day.getYear() - 1, day.getYear() + 1).stream()
                .noneMatch(term -> !day.isBefore(term.startsOn()) && !day.isAfter(term.endsOn()));
    }
}
