package com.jeffgicharu.karo.ledger.audit;

import com.jeffgicharu.karo.security.KaroPrincipal;
import com.jeffgicharu.karo.security.Role;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the audit log, inside the transaction that made the change, so the log and the books never disagree.
 * The actor is the signed-in person when there is one; otherwise the part of Karo that acted, such as
 * automatic matching.
 */
@Component
public class AuditTrail {

    private static final Map<String, String> SYSTEM_NAMES = Map.of(
            "system:matching", "Automatic matching",
            "system:ai-assistant", "AI assistant",
            "system:demo", "Demo set-up",
            "system", "Karo");

    private final JdbcClient jdbc;
    private final JsonMapper json;

    private final java.time.Clock clock;

    public AuditTrail(JdbcClient jdbc, JsonMapper json, java.time.Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param fallbackActor who acted when no one is signed in, as recorded elsewhere (for example a decision's
     *     {@code decided_by}); null means Karo itself
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            UUID schoolId,
            AuditAction action,
            String subjectType,
            UUID subjectId,
            String summary,
            Map<String, ?> details,
            String fallbackActor) {
        String actor;
        String actorName;
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof KaroPrincipal person
                && person.role() != Role.SERVICE) {
            actor = person.subject();
            actorName = person.displayName() != null ? person.displayName() : actor;
        } else {
            actor = fallbackActor != null ? fallbackActor : "system";
            actorName = SYSTEM_NAMES.getOrDefault(actor, actor);
        }
        jdbc.sql("""
                        insert into audit_event (id, school_id, actor, actor_name, action, subject_type, subject_id,
                                                 summary, details, occurred_at)
                        values (:id, :school, :actor, :actorName, :action, :subjectType, :subjectId, :summary,
                                cast(:details as jsonb), :at)
                        """)
                .param("at", java.sql.Timestamp.from(clock.instant()))
                .param("id", UUID.randomUUID())
                .param("school", schoolId)
                .param("actor", actor)
                .param("actorName", actorName)
                .param("action", action.name())
                .param("subjectType", subjectType)
                .param("subjectId", subjectId)
                .param("summary", summary)
                .param("details", details == null || details.isEmpty() ? null : json.writeValueAsString(details))
                .update();
    }

    /** 1500000 cents as "KES 15,000"; 1500050 as "KES 15,000.50". */
    /**
     * The name to show for an actor when nothing better was recorded: the system's own processes by name, and
     * anyone else as a member of staff.
     */
    public static String nameOf(String actor) {
        return SYSTEM_NAMES.getOrDefault(actor, "A member of staff");
    }

    public static String kes(long minor) {
        var format =
                new DecimalFormat(minor % 100 == 0 ? "#,##0" : "#,##0.00", DecimalFormatSymbols.getInstance(Locale.UK));
        return "KES " + format.format(minor / 100.0);
    }
}
