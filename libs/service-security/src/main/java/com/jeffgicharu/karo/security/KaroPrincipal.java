package com.jeffgicharu.karo.security;

import java.util.Objects;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;

/**
 * Who is calling, as stated by a token the gateway signed.
 *
 * @param subject the user's ID, or the client ID for {@link Role#SERVICE} callers
 * @param schoolId the school the caller acts for; null for platform admins and services
 * @param phone the verified phone number of a parent, in 2547XXXXXXXX form; null otherwise
 */
public record KaroPrincipal(String subject, Role role, UUID schoolId, String displayName, String phone) {

    public KaroPrincipal {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(role, "role");
    }

    /**
     * The school every query in this request must be limited to.
     *
     * @throws AccessDeniedException if the caller does not act for a single school
     */
    public UUID requireSchool() {
        if (schoolId == null) {
            throw new AccessDeniedException("This operation needs a school; the caller acts for none");
        }
        return schoolId;
    }

    public boolean is(Role candidate) {
        return role == candidate;
    }

    /** The user ID; for service callers this is not a UUID and the call fails. */
    public UUID userId() {
        return UUID.fromString(subject);
    }
}
