package com.jeffgicharu.karo.security;

/** What a caller may do. Carried in the {@code role} claim of every token the gateway mints. */
public enum Role {
    /** Runs the platform for all schools. */
    PLATFORM_ADMIN,
    /** Oversight of one school: reports, users, settings. */
    SCHOOL_ADMIN,
    /** Day-to-day finance of one school: matching, invoices, exports. */
    BURSAR,
    /** A guardian, who sees only their own children. */
    PARENT,
    /** Another system calling Karo with client credentials, such as the payment simulator. */
    SERVICE;

    public String authority() {
        return "ROLE_" + name();
    }
}
