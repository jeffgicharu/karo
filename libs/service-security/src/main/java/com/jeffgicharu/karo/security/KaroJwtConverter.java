package com.jeffgicharu.karo.security;

import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

/** Reads Karo's claims from a validated token. A token without a known role is rejected. */
public final class KaroJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    public static final String ROLE = "role";
    public static final String SCHOOL_ID = "school_id";
    public static final String NAME = "name";
    public static final String PHONE = "phone";

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Role role;
        try {
            role = Role.valueOf(jwt.getClaimAsString(ROLE));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BadCredentialsException("Token has no valid role");
        }
        String school = jwt.getClaimAsString(SCHOOL_ID);
        UUID schoolId;
        try {
            schoolId = school == null ? null : UUID.fromString(school);
        } catch (IllegalArgumentException e) {
            throw new BadCredentialsException("Token has an invalid school");
        }
        if ((role == Role.SCHOOL_ADMIN || role == Role.BURSAR) && schoolId == null) {
            throw new BadCredentialsException("School staff tokens must name their school");
        }
        if (role == Role.PARENT && jwt.getClaimAsString(PHONE) == null) {
            throw new BadCredentialsException("Parent tokens must carry the verified phone number");
        }
        var principal = new KaroPrincipal(
                jwt.getSubject(), role, schoolId, jwt.getClaimAsString(NAME), jwt.getClaimAsString(PHONE));
        return new KaroAuthentication(principal, jwt);
    }
}
