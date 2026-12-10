package com.jeffgicharu.karo.ledger.reports;

import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The figures a bursar and head teacher look at: what came in, what has been collected against what was
 * billed, who is behind and for how long, and how well matching is doing. Days are Nairobi days.
 *
 * <p>Payments are taken to clear a student's oldest fees first. So what a student still owes belongs to their
 * newest invoices, and a term is "collected" by what was billed for it less what is still owed for it.
 */
@Service
@Transactional(readOnly = true)
public class Reports {

    public static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    static final int MAX_DAYS = 366;

    /**
     * A student's overdue amount, for a query that joins student {@code s} to ledger_account {@code a} and binds
     * {@code :today}: the balance less what was invoiced for later dates, never below nothing.
     */
    public static final String OVERDUE = """
            greatest(a.balance_minor - coalesce((select sum(i.total_minor) from invoice i
                                                 where i.student_id = s.id and i.due_on > :today), 0), 0)
                as overdue_minor
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    public Reports(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(NAIROBI));
    }

    /** One row per day from {@code from} to {@code to} inclusive, including days with nothing received. */
    public List<DayCollection> dailyCollections(UUID schoolId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new SetupRuleException("The end date is before the start date");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new SetupRuleException("Ask for at most " + MAX_DAYS + " days at a time");
        }
        Map<LocalDate, DayBuilder> days = new LinkedHashMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            days.put(day, new DayBuilder(day));
        }
        jdbc.sql("""
                        select (paid_at at time zone 'Africa/Nairobi')::date as day, channel, count(*) as payments,
                               sum(amount_minor) as received,
                               sum(amount_minor - unallocated_minor - refunded_minor) as applied,
                               sum(unallocated_minor) as waiting
                        from payment
                        where school_id = :school and paid_at >= :from and paid_at < :until
                        group by 1, 2
                        """)
                .param("school", schoolId)
                .param("from", Timestamp.from(startOf(from)))
                .param("until", Timestamp.from(startOf(to.plusDays(1))))
                .query(rs -> {
                    var day = days.get(rs.getObject("day", LocalDate.class));
                    if (day != null) {
                        day.add(
                                rs.getString("channel"),
                                rs.getInt("payments"),
                                rs.getLong("received"),
                                rs.getLong("applied"),
                                rs.getLong("waiting"));
                    }
                });
        return days.values().stream().map(DayBuilder::build).toList();
    }

    public DayCollection collectionsOn(UUID schoolId, LocalDate day) {
        return dailyCollections(schoolId, day, day).getFirst();
    }

    public List<Term> terms(UUID schoolId) {
        LocalDate today = today();
        return jdbc.sql("""
                        select id, name, starts_on, ends_on from academic_term
                        where school_id = :school order by starts_on desc
                        """)
                .param("school", schoolId)
                .query((rs, n) -> term(rs, today))
                .list();
    }

    /**
     * The term families are paying for now: the one running today; between terms, the next one once its invoices
     * are out; failing that, the most recent one; failing that, the next.
     */
    public Optional<Term> currentTerm(UUID schoolId) {
        List<Term> terms = terms(schoolId);
        LocalDate today = today();
        return terms.stream()
                .filter(Term::current)
                .findFirst()
                .or(() -> terms.stream()
                        .filter(t -> t.startsOn().isAfter(today))
                        .reduce((later, sooner) -> sooner)
                        .filter(next -> invoiced(schoolId, next.id())))
                .or(() ->
                        terms.stream().filter(t -> !t.startsOn().isAfter(today)).findFirst())
                .or(() -> terms.stream().reduce((newer, older) -> older));
    }

    private boolean invoiced(UUID schoolId, UUID termId) {
        return jdbc.sql("select exists (select 1 from invoice where school_id = :school and term_id = :term)")
                .param("school", schoolId)
                .param("term", termId)
                .query(Boolean.class)
                .single();
    }

    /** What was billed for a term, what is still owed for it, and so what has been collected, by class. */
    public Optional<TermSummary> termSummary(UUID schoolId, UUID termId) {
        Optional<Term> term = termId == null
                ? currentTerm(schoolId)
                : terms(schoolId).stream().filter(t -> t.id().equals(termId)).findFirst();
        if (term.isEmpty()) {
            return Optional.empty();
        }
        Map<String, ClassBuilder> classes = new LinkedHashMap<>();
        ClassBuilder total = new ClassBuilder(null, "All classes");
        jdbc.sql("""
                        with billed as (
                            select student_id, sum(total_minor) as billed from invoice
                            where school_id = :school and term_id = :term group by student_id),
                        credited as (
                            select student_id, sum(amount_minor) as credited from student_credit
                            where school_id = :school and term_id = :term group by student_id),
                        -- Invoices issued after this term's: under oldest-first, they take the balance first.
                        newer as (
                            select i.student_id, sum(i.total_minor) as billed from invoice i
                            where i.school_id = :school and i.issued_at > (
                                select max(t.issued_at) from invoice t
                                where t.student_id = i.student_id and t.term_id = :term)
                            group by i.student_id)
                        select s.class_id, c.name || coalesce(' ' || c.stream, '') as class_name,
                               b.billed, coalesce(cr.credited, 0) as credited,
                               a.balance_minor - coalesce(n.billed, 0) as balance_for_term
                        from billed b
                        join student s on s.id = b.student_id
                        join ledger_account a on a.student_id = s.id
                        left join school_class c on c.id = s.class_id
                        left join credited cr on cr.student_id = s.id
                        left join newer n on n.student_id = s.id
                        order by c.name, c.stream nulls first
                        """).param("school", schoolId).param("term", term.get().id()).query(rs -> {
            UUID classId = rs.getObject("class_id", UUID.class);
            String name = rs.getString("class_name") != null ? rs.getString("class_name") : "No class";
            long due = Math.max(rs.getLong("billed") - rs.getLong("credited"), 0);
            long outstanding = Math.min(Math.max(rs.getLong("balance_for_term"), 0), due);
            classes.computeIfAbsent(String.valueOf(classId), key -> new ClassBuilder(classId, name))
                    .add(rs.getLong("billed"), rs.getLong("credited"), outstanding);
            total.add(rs.getLong("billed"), rs.getLong("credited"), outstanding);
        });
        var byClass = classes.values().stream().map(ClassBuilder::build).toList();
        var all = total.build();
        return Optional.of(new TermSummary(
                term.get(),
                all.students(),
                all.billedMinor(),
                all.creditedMinor(),
                all.collectedMinor(),
                all.outstandingMinor(),
                all.rate(),
                byClass));
    }

    public QueueSummary queue(UUID schoolId) {
        return jdbc.sql("""
                        select count(*) as payments, coalesce(sum(unallocated_minor), 0) as waiting from payment
                        where school_id = :school and status in ('UNMATCHED', 'PARTIALLY_ALLOCATED')
                        """)
                .param("school", schoolId)
                .query((rs, n) -> new QueueSummary(rs.getInt("payments"), rs.getLong("waiting")))
                .single();
    }

    /**
     * Every student with fees past their due date, most overdue first, with how long the oldest of them has been
     * overdue. Fees invoiced ahead of their due date are owed but not arrears.
     */
    public ArrearsPage arrears(UUID schoolId, UUID classId, Long minimumBalanceMinor, int page, int size) {
        List<ArrearsRow> all = owing(schoolId, classId, minimumBalanceMinor);
        long owed = all.stream().mapToLong(ArrearsRow::overdueMinor).sum();
        int from = Math.min(page * size, all.size());
        int to = Math.min(from + size, all.size());
        return new ArrearsPage(List.copyOf(all.subList(from, to)), page, size, all.size(), owed);
    }

    /** Arrears grouped by how long the oldest overdue fee has been overdue. */
    public List<AgeingBucket> arrearsAgeing(UUID schoolId) {
        int[][] ranges = {{0, 30}, {31, 60}, {61, 90}, {91, Integer.MAX_VALUE}};
        var students = new int[ranges.length];
        var owed = new long[ranges.length];
        for (ArrearsRow row : owing(schoolId, null, null)) {
            for (int i = 0; i < ranges.length; i++) {
                if (row.daysOwing() >= ranges[i][0] && row.daysOwing() <= ranges[i][1]) {
                    students[i]++;
                    owed[i] += row.overdueMinor();
                }
            }
        }
        List<AgeingBucket> buckets = new ArrayList<>();
        for (int i = 0; i < ranges.length; i++) {
            boolean open = ranges[i][1] == Integer.MAX_VALUE;
            String label =
                    open ? "More than " + (ranges[i][0] - 1) + " days" : ranges[i][0] + " to " + ranges[i][1] + " days";
            buckets.add(new AgeingBucket(label, ranges[i][0], open ? null : ranges[i][1], students[i], owed[i]));
        }
        return buckets;
    }

    /**
     * What families owe, split into what is overdue and what falls due later. Payments clear the oldest fees
     * first, so whatever a student still owes belongs to their newest invoices: the part not due yet is what was
     * invoiced for later dates, up to the balance, and the rest is overdue.
     */
    public OwedSummary owedSummary(UUID schoolId) {
        return jdbc.sql("""
                        with accounts as (
                            select s.id, greatest(a.balance_minor, 0) as owed,
                                   coalesce((select sum(i.total_minor) from invoice i
                                             where i.student_id = s.id and i.due_on > :today), 0) as later
                            from student s join ledger_account a on a.student_id = s.id
                            where s.school_id = :school and s.status = 'ACTIVE' and a.balance_minor > 0)
                        select count(*) filter (where owed > later) as students_overdue,
                               coalesce(sum(greatest(owed - later, 0)), 0) as overdue,
                               coalesce(sum(least(owed, later)), 0) as upcoming,
                               (select min(i.due_on) from invoice i join accounts a on a.id = i.student_id
                                where i.due_on > :today and a.later > 0) as next_due
                        from accounts
                        """)
                .param("school", schoolId)
                .param("today", today())
                .query((rs, n) -> new OwedSummary(
                        rs.getInt("students_overdue"),
                        rs.getLong("overdue"),
                        rs.getLong("upcoming"),
                        rs.getObject("next_due", LocalDate.class)))
                .single();
    }

    private List<ArrearsRow> owing(UUID schoolId, UUID classId, Long minimumBalanceMinor) {
        LocalDate today = today();
        return jdbc.sql("""
                        with accounts as (
                            select s.id, s.admission_number, s.full_name, s.class_id, a.balance_minor,
                                   coalesce((select sum(i.total_minor) from invoice i
                                             where i.student_id = s.id and i.due_on > :today), 0) as later,
                                   coalesce((select sum(i.total_minor) from invoice i
                                             where i.student_id = s.id and i.due_on <= :today), 0) as due
                            from student s
                            join ledger_account a on a.student_id = s.id
                            where s.school_id = :school and s.status = 'ACTIVE' and a.balance_minor > 0
                              and (cast(:classId as uuid) is null or s.class_id = cast(:classId as uuid))),
                        owing as (
                            select *, balance_minor - later as overdue from accounts
                            where balance_minor - later > 0 and balance_minor - later >= :minimum)
                        select o.id, o.admission_number, o.full_name, o.balance_minor, o.overdue,
                               c.name || coalesce(' ' || c.stream, '') as class_name,
                               -- The oldest fee still unpaid among those already due: the one that takes the
                               -- running total of due fees past what has been paid of them.
                               (select min(x.due_on) from (
                                    select i.due_on,
                                           sum(i.total_minor) over (order by i.due_on, i.issued_at, i.id) as cumulative
                                    from invoice i where i.student_id = o.id and i.due_on <= :today) x
                                where x.cumulative > o.due - o.overdue) as overdue_since,
                               g.full_name as guardian_name, g.phone as guardian_phone
                        from owing o
                        left join school_class c on c.id = o.class_id
                        left join lateral (
                            select g.full_name, g.phone from student_guardian sg
                            join guardian g on g.id = sg.guardian_id
                            where sg.student_id = o.id order by sg.is_primary desc, g.full_name limit 1) g on true
                        order by o.overdue desc, o.admission_number
                        """)
                .param("school", schoolId)
                .param("today", today)
                .param("minimum", minimumBalanceMinor == null ? 1 : minimumBalanceMinor)
                .param("classId", classId)
                .query((rs, n) -> {
                    LocalDate since = rs.getObject("overdue_since", LocalDate.class);
                    return new ArrearsRow(
                            rs.getObject("id", UUID.class),
                            rs.getString("admission_number"),
                            rs.getString("full_name"),
                            rs.getString("class_name"),
                            rs.getLong("balance_minor"),
                            rs.getLong("overdue"),
                            since,
                            since == null ? 0 : (int) Math.max(ChronoUnit.DAYS.between(since, today), 0),
                            rs.getString("guardian_name"),
                            rs.getString("guardian_phone"));
                })
                .list();
    }

    /** How payments received in a period were placed: by the rules, by a person, with the AI's help, or not yet. */
    public MatchingStatistics matching(UUID schoolId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new SetupRuleException("The end date is before the start date");
        }
        return jdbc.sql("""
                        with received as (
                            select p.id, p.status, p.received_at,
                                   (select pa.method from payment_allocation pa where pa.payment_id = p.id
                                    order by pa.decided_at limit 1) as first_method,
                                   (select min(pa.decided_at) from payment_allocation pa where pa.payment_id = p.id
                                      and pa.decided_by not like 'system:%') as person_decided_at,
                                   exists (select 1 from payment_suggestion s where s.payment_id = p.id
                                           and s.source = 'AI') as ai_suggested
                            from payment p
                            where p.school_id = :school and p.paid_at >= :from and p.paid_at < :until)
                        select count(*) as payments,
                               count(*) filter (where first_method in ('EXACT_REFERENCE', 'RULE')) as automatic,
                               count(*) filter (where first_method = 'MANUAL') as by_bursar,
                               count(*) filter (where first_method = 'AI_ASSISTED') as ai_assisted,
                               count(*) filter (where first_method is null
                                                and status in ('REFUND_REQUESTED', 'REFUNDED')) as refunds,
                               count(*) filter (where first_method is null
                                                and status not in ('REFUND_REQUESTED', 'REFUNDED')) as waiting,
                               count(*) filter (where ai_suggested) as ai_suggested,
                               percentile_cont(0.5) within group (
                                   order by extract(epoch from person_decided_at - received_at) / 60)
                                   filter (where person_decided_at is not null) as median_minutes
                        from received
                        """)
                .param("school", schoolId)
                .param("from", Timestamp.from(startOf(from)))
                .param("until", Timestamp.from(startOf(to.plusDays(1))))
                .query((rs, n) -> {
                    int payments = rs.getInt("payments");
                    int automatic = rs.getInt("automatic");
                    Number median = (Number) rs.getObject("median_minutes");
                    return new MatchingStatistics(
                            from,
                            to,
                            payments,
                            automatic,
                            rs.getInt("by_bursar"),
                            rs.getInt("ai_assisted"),
                            rs.getInt("waiting"),
                            rs.getInt("refunds"),
                            rs.getInt("ai_suggested"),
                            payments == 0 ? 0 : (double) automatic / payments,
                            median == null ? null : median.doubleValue());
                })
                .single();
    }

    public StudentPage students(UUID schoolId, String search, UUID classId, int page, int size) {
        var where = new StringBuilder("where s.school_id = :school");
        Map<String, Object> params = new HashMap<>();
        params.put("school", schoolId);
        if (classId != null) {
            where.append(" and s.class_id = :classId");
            params.put("classId", classId);
        }
        if (search != null && !search.isBlank()) {
            where.append(" and (s.full_name ilike :search or s.admission_number ilike :search"
                    + " or s.admission_key like upper(regexp_replace(:raw, '[^A-Za-z0-9]', '', 'g')) || '%')");
            params.put("search", "%" + like(search) + "%");
            params.put("raw", search.trim());
        }
        long total = jdbc.sql("select count(*) from student s " + where)
                .params(params)
                .query(Long.class)
                .single();
        params.put("limit", size);
        params.put("offset", (long) page * size);
        params.put("today", today());
        var items = jdbc.sql("""
                        select s.id, s.admission_number, s.full_name, s.status, a.balance_minor,
                               """ + OVERDUE + """
                               , c.name || coalesce(' ' || c.stream, '') as class_name
                        from student s
                        join ledger_account a on a.student_id = s.id
                        left join school_class c on c.id = s.class_id
                        """ + where + " order by s.admission_number limit :limit offset :offset")
                .params(params)
                .query((rs, n) -> studentRow(rs))
                .list();
        return new StudentPage(items, page, size, total);
    }

    public Optional<StudentRow> student(UUID schoolId, UUID studentId) {
        return jdbc.sql("""
                        select s.id, s.admission_number, s.full_name, s.status, a.balance_minor,
                               """ + OVERDUE + """
                               , c.name || coalesce(' ' || c.stream, '') as class_name
                        from student s
                        join ledger_account a on a.student_id = s.id
                        left join school_class c on c.id = s.class_id
                        where s.school_id = :school and s.id = :student
                        """)
                .param("school", schoolId)
                .param("student", studentId)
                .param("today", today())
                .query((rs, n) -> studentRow(rs))
                .optional();
    }

    /** Every application of money to a student, newest first, with its receipt number. */
    public List<ReceiptRow> receipts(UUID schoolId, UUID studentId) {
        return jdbc.sql("""
                        select pa.id, pa.receipt_number, pa.amount_minor, pa.decided_at, pa.reversed_at,
                               p.paid_at, p.channel, p.external_reference
                        from payment_allocation pa join payment p on p.id = pa.payment_id
                        where pa.school_id = :school and pa.student_id = :student
                        order by pa.decided_at desc
                        """)
                .param("school", schoolId)
                .param("student", studentId)
                .query((rs, n) -> new ReceiptRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("receipt_number"),
                        rs.getLong("amount_minor"),
                        rs.getTimestamp("paid_at").toInstant(),
                        rs.getString("channel"),
                        rs.getString("external_reference"),
                        rs.getTimestamp("decided_at").toInstant(),
                        rs.getTimestamp("reversed_at") != null))
                .list();
    }

    public List<SchoolClassRow> classes(UUID schoolId) {
        return jdbc.sql("""
                        select id, name || coalesce(' ' || stream, '') as name from school_class
                        where school_id = :school order by name, stream nulls first
                        """)
                .param("school", schoolId)
                .query((rs, n) -> new SchoolClassRow(rs.getObject("id", UUID.class), rs.getString("name")))
                .list();
    }

    public String schoolName(UUID schoolId) {
        return jdbc.sql("select name from school where id = :school")
                .param("school", schoolId)
                .query(String.class)
                .optional()
                .orElse("");
    }

    private static StudentRow studentRow(ResultSet rs) throws SQLException {
        return new StudentRow(
                rs.getObject("id", UUID.class),
                rs.getString("admission_number"),
                rs.getString("full_name"),
                rs.getString("class_name"),
                "ACTIVE".equals(rs.getString("status")),
                rs.getLong("balance_minor"),
                rs.getLong("overdue_minor"));
    }

    private static Term term(ResultSet rs, LocalDate today) throws SQLException {
        LocalDate starts = rs.getObject("starts_on", LocalDate.class);
        LocalDate ends = rs.getObject("ends_on", LocalDate.class);
        return new Term(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                starts,
                ends,
                !today.isBefore(starts) && !today.isAfter(ends));
    }

    static Instant startOf(LocalDate day) {
        return day.atStartOfDay(NAIROBI).toInstant();
    }

    static String like(String text) {
        return text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static double rate(long collected, long due) {
        return due == 0 ? 0 : (double) collected / due;
    }

    private static final class DayBuilder {
        private final LocalDate day;
        private final List<ChannelTotal> channels = new ArrayList<>();
        private int payments;
        private long received;
        private long applied;
        private long waiting;

        DayBuilder(LocalDate day) {
            this.day = day;
        }

        void add(String channel, int count, long amount, long appliedAmount, long waitingAmount) {
            channels.add(new ChannelTotal(channel, count, amount));
            payments += count;
            received += amount;
            applied += appliedAmount;
            waiting += waitingAmount;
        }

        /** Received money is applied, waiting, or (the rest) refunded. */
        DayCollection build() {
            return new DayCollection(day, payments, received, applied, waiting, List.copyOf(channels));
        }
    }

    private static final class ClassBuilder {
        private final UUID classId;
        private final String name;
        private int students;
        private long billed;
        private long credited;
        private long outstanding;

        ClassBuilder(UUID classId, String name) {
            this.classId = classId;
            this.name = name;
        }

        void add(long billedMinor, long creditedMinor, long outstandingMinor) {
            students++;
            billed += billedMinor;
            credited += creditedMinor;
            outstanding += outstandingMinor;
        }

        ClassCollection build() {
            long due = Math.max(billed - credited, 0);
            long collected = due - outstanding;
            return new ClassCollection(
                    classId, name, students, billed, credited, collected, outstanding, rate(collected, due));
        }
    }

    /**
     * @param appliedMinor the part already applied to students
     * @param waitingMinor the part not applied yet: in the review queue, or waiting for a refund
     */
    public record DayCollection(
            LocalDate date,
            int payments,
            long receivedMinor,
            long appliedMinor,
            long waitingMinor,
            List<ChannelTotal> byChannel) {}

    public record ChannelTotal(String channel, int payments, long receivedMinor) {}

    public record Term(UUID id, String name, LocalDate startsOn, LocalDate endsOn, boolean current) {}

    /**
     * @param rate collected divided by billed less credits, from 0 to 1
     */
    public record TermSummary(
            Term term,
            int students,
            long billedMinor,
            long creditedMinor,
            long collectedMinor,
            long outstandingMinor,
            double rate,
            List<ClassCollection> classes) {}

    public record ClassCollection(
            UUID classId,
            String className,
            int students,
            long billedMinor,
            long creditedMinor,
            long collectedMinor,
            long outstandingMinor,
            double rate) {}

    public record QueueSummary(int payments, long waitingMinor) {}

    /**
     * @param balanceMinor everything the student owes, including fees not due yet
     * @param overdueMinor the part past its due date
     * @param oldestUnpaidOn when the oldest overdue fee fell due; null if no invoice explains the balance
     * @param daysOwing days since then
     */
    public record ArrearsRow(
            UUID studentId,
            String admissionNumber,
            String fullName,
            String className,
            long balanceMinor,
            long overdueMinor,
            LocalDate oldestUnpaidOn,
            int daysOwing,
            String guardianName,
            String guardianPhone) {}

    /** @param owedMinor the overdue total of every student in the list, not just this page */
    public record ArrearsPage(List<ArrearsRow> items, int page, int size, long total, long owedMinor) {}

    /**
     * @param studentsOverdue students with fees past their due date
     * @param upcomingMinor owed but not due yet
     * @param upcomingDueOn the next day fees fall due; null when nothing is owed ahead
     */
    public record OwedSummary(int studentsOverdue, long overdueMinor, long upcomingMinor, LocalDate upcomingDueOn) {}

    /** @param toDays inclusive; null for the open-ended last bucket */
    public record AgeingBucket(String label, int fromDays, Integer toDays, int students, long owedMinor) {}

    /**
     * @param medianMinutesToDecision for payments a person placed, the median time from arrival to decision; null
     *     when there were none
     */
    public record MatchingStatistics(
            LocalDate from,
            LocalDate to,
            int payments,
            int automatic,
            int byBursar,
            int aiAssisted,
            int waiting,
            int refundRequested,
            int aiSuggested,
            double automaticRate,
            Double medianMinutesToDecision) {}

    /**
     * @param balanceMinor everything owed, including fees not due yet; negative when paid ahead
     * @param overdueMinor the part past its due date
     */
    public record StudentRow(
            UUID id,
            String admissionNumber,
            String fullName,
            String className,
            boolean active,
            long balanceMinor,
            long overdueMinor) {}

    public record StudentPage(List<StudentRow> items, int page, int size, long total) {}

    public record ReceiptRow(
            UUID allocationId,
            String receiptNumber,
            long amountMinor,
            Instant paidAt,
            String channel,
            String externalReference,
            Instant appliedAt,
            boolean reversed) {}

    public record SchoolClassRow(UUID id, String name) {}
}
