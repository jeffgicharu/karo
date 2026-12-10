package com.jeffgicharu.karo.gateway.identity;

import com.jeffgicharu.karo.security.Role;
import java.io.Serial;
import java.io.Serializable;
import java.util.UUID;

/**
 * The signed-in person, as kept in their session. Holds no credentials.
 *
 * @param schoolId null for platform admins and parents
 * @param phone the verified phone number, for parents only
 */
public record KaroUser(UUID id, String displayName, Role role, UUID schoolId, String email, String phone)
        implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
