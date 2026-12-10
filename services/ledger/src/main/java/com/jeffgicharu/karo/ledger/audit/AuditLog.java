package com.jeffgicharu.karo.ledger.audit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads a school's audit log, newest first, filtered and a page at a time. */
@Service
public class AuditLog {

    private final JdbcClient jdbc;

    public AuditLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page entries(UUID schoolId, Filter filter, int page, int size) {
        var where = new StringBuilder("where school_id = :school");
        var params = new java.util.HashMap<String, Object>();
        params.put("school", schoolId);
        if (filter.action() != null) {
            where.append(" and action = :action");
            params.put("action", filter.action().name());
        }
        if (filter.from() != null) {
            where.append(" and occurred_at >= :from");
            params.put("from", Timestamp.from(filter.from()));
        }
        if (filter.until() != null) {
            where.append(" and occurred_at < :until");
            params.put("until", Timestamp.from(filter.until()));
        }
        if (filter.search() != null && !filter.search().isBlank()) {
            where.append(" and (summary ilike :search or actor_name ilike :search)");
            params.put(
                    "search", "%" + filter.search().trim().replace("%", "\\%").replace("_", "\\_") + "%");
        }
        long total = jdbc.sql("select count(*) from audit_event " + where)
                .params(params)
                .query(Long.class)
                .single();
        params.put("limit", size);
        params.put("offset", (long) page * size);
        List<Entry> items = new ArrayList<>(
                jdbc.sql("""
                        select id, occurred_at, actor, actor_name, action, subject_type, subject_id, summary
                        from audit_event
                        """ + where + " order by occurred_at desc, position desc limit :limit offset :offset")
                        .params(params)
                        .query((rs, n) -> new Entry(
                                rs.getObject("id", UUID.class),
                                rs.getTimestamp("occurred_at").toInstant(),
                                rs.getString("actor"),
                                rs.getString("actor_name"),
                                AuditAction.valueOf(rs.getString("action")),
                                rs.getString("subject_type"),
                                rs.getObject("subject_id", UUID.class),
                                rs.getString("summary")))
                        .list());
        return new Page(items, page, size, total);
    }

    /** Every filter is optional. {@code until} is exclusive. */
    public record Filter(AuditAction action, Instant from, Instant until, String search) {
        public static final Filter NONE = new Filter(null, null, null, null);
    }

    public record Entry(
            UUID id,
            Instant occurredAt,
            String actor,
            String actorName,
            AuditAction action,
            String subjectType,
            UUID subjectId,
            String summary) {}

    public record Page(List<Entry> items, int page, int size, long total) {}
}
