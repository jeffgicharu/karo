package com.jeffgicharu.karo.ledger.adapter.out.persistence;

import com.jeffgicharu.karo.ledger.application.MatchCandidates;
import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import com.jeffgicharu.karo.ledger.domain.matching.PaymentClues;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Narrows a school's students to those any clue points at: the admission number in the reference, a number
 * ending, a guardian's phone (full, hashed or masked), or a name in the text. At most fifty, so scoring stays
 * cheap during the term-start rush.
 */
@Repository
class JdbcMatchCandidates implements MatchCandidates {

    private final JdbcClient jdbc;

    JdbcMatchCandidates(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CandidateStudent> candidatesFor(UUID schoolId, PaymentClues clues) {
        String[] tokens = clues.tokens().toArray(String[]::new);
        String[] endings = clues.digitGroups().stream()
                .flatMap(d -> java.util.stream.Stream.of(d, d.replaceFirst("^0+(?=\\d{3})", "")))
                .distinct()
                .toArray(String[]::new);
        String[] nameTokens = java.util.stream.Stream.concat(clues.tokens().stream(), clues.payerNameTokens().stream())
                .filter(t -> t.length() >= 4 && t.chars().allMatch(Character::isLetter))
                .distinct()
                .toArray(String[]::new);
        String maskPattern =
                clues.maskedPhone() == null ? null : clues.maskedPhone().replace('*', '_');

        List<Row> rows = jdbc.sql("""
                        select s.id, s.admission_number, s.admission_key, s.full_name, a.balance_minor,
                               coalesce(c.name || coalesce(' ' || c.stream, ''), null) as class_name
                        from student s
                        join ledger_account a on a.student_id = s.id
                        left join school_class c on c.id = s.class_id
                        where s.school_id = :school and s.status = 'ACTIVE' and (
                              s.admission_key = :referenceKey
                           or s.admission_key = any(:tokens)
                           or exists (select 1 from unnest(cast(:endings as text[])) e where s.admission_key like '%' || e)
                           or exists (select 1 from unnest(cast(:names as text[])) n where upper(s.full_name) like '%' || n || '%')
                           or exists (select 1 from student_guardian sg join guardian g on g.id = sg.guardian_id
                                      where sg.student_id = s.id
                                        and (g.phone_hash = :phoneHash or g.phone like :maskPattern
                                             or exists (select 1 from unnest(cast(:names as text[])) n
                                                        where upper(g.full_name) like '%' || n || '%')))
                        )
                        order by s.admission_number
                        limit 50
                        """)
                .param("school", schoolId)
                .param("referenceKey", clues.referenceKey())
                .param("tokens", tokens)
                .param("endings", endings)
                .param("names", nameTokens)
                .param("phoneHash", clues.phoneHash())
                .param("maskPattern", maskPattern)
                .query((rs, n) -> new Row(
                        rs.getObject("id", UUID.class),
                        rs.getString("admission_number"),
                        rs.getString("admission_key"),
                        rs.getString("full_name"),
                        rs.getString("class_name"),
                        rs.getLong("balance_minor")))
                .list();
        return withGuardians(schoolId, rows);
    }

    @Override
    public List<CandidateStudent> everyStudent(UUID schoolId, int limit) {
        List<Row> rows = jdbc.sql("""
                        select s.id, s.admission_number, s.admission_key, s.full_name, a.balance_minor,
                               coalesce(c.name || coalesce(' ' || c.stream, ''), null) as class_name
                        from student s
                        join ledger_account a on a.student_id = s.id
                        left join school_class c on c.id = s.class_id
                        where s.school_id = :school and s.status = 'ACTIVE'
                        order by s.admission_number
                        limit :limit
                        """)
                .param("school", schoolId)
                .param("limit", limit)
                .query((rs, n) -> new Row(
                        rs.getObject("id", UUID.class),
                        rs.getString("admission_number"),
                        rs.getString("admission_key"),
                        rs.getString("full_name"),
                        rs.getString("class_name"),
                        rs.getLong("balance_minor")))
                .list();
        return withGuardians(schoolId, rows);
    }

    private List<CandidateStudent> withGuardians(UUID schoolId, List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<CandidateStudent.GuardianClue>> guardians = new HashMap<>();
        jdbc.sql("""
                        select sg.student_id, g.full_name, g.phone, g.phone_hash
                        from student_guardian sg join guardian g on g.id = sg.guardian_id
                        where sg.student_id = any(:students) and g.school_id = :school
                        """)
                .param("students", rows.stream().map(Row::id).toArray(UUID[]::new))
                .param("school", schoolId)
                .query((rs, n) -> {
                    guardians
                            .computeIfAbsent(rs.getObject("student_id", UUID.class), k -> new ArrayList<>())
                            .add(new CandidateStudent.GuardianClue(
                                    rs.getString("full_name"), rs.getString("phone"), rs.getString("phone_hash")));
                    return null;
                })
                .list();
        return rows.stream()
                .map(r -> new CandidateStudent(
                        r.id(),
                        r.admissionNumber(),
                        r.admissionKey(),
                        r.fullName(),
                        r.className(),
                        r.balanceMinor(),
                        guardians.getOrDefault(r.id(), List.of())))
                .toList();
    }

    private record Row(
            UUID id,
            String admissionNumber,
            String admissionKey,
            String fullName,
            String className,
            long balanceMinor) {}
}
