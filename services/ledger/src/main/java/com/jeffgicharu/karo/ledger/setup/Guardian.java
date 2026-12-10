package com.jeffgicharu.karo.ledger.setup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/** A parent or guardian, identified within a school by phone number. */
@Entity
@Table(name = "guardian")
public class Guardian {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false, updatable = false)
    private UUID schoolId;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false, updatable = false)
    private String phone;

    @Column(name = "phone_hash", nullable = false, updatable = false)
    private String phoneHash;

    private String relationship;

    /** {@code en} or {@code sw}: the language text messages to this guardian are written in. */
    @Column(name = "sms_language", nullable = false)
    private String smsLanguage;

    protected Guardian() {}

    public Guardian(UUID schoolId, String fullName, PhoneNumber phone, String relationship, String smsLanguage) {
        this.id = UUID.randomUUID();
        this.schoolId = Objects.requireNonNull(schoolId);
        this.fullName = fullName.trim();
        this.phone = phone.value();
        this.phoneHash = phone.sha256();
        this.relationship = relationship == null || relationship.isBlank() ? null : relationship.trim();
        this.smsLanguage = smsLanguage == null ? DEFAULT_LANGUAGE : checkedLanguage(smsLanguage);
    }

    public static final String DEFAULT_LANGUAGE = "en";

    /** Changes the language messages are sent in. */
    public void writeTo(String smsLanguage) {
        this.smsLanguage = checkedLanguage(smsLanguage);
    }

    private static String checkedLanguage(String language) {
        String value = language.trim().toLowerCase(java.util.Locale.ROOT);
        if (!value.equals("en") && !value.equals("sw")) {
            throw new SetupRuleException("Message language must be en (English) or sw (Kiswahili)");
        }
        return value;
    }

    public void rename(String fullName, String relationship) {
        this.fullName = fullName.trim();
        if (relationship != null && !relationship.isBlank()) {
            this.relationship = relationship.trim();
        }
    }

    public UUID id() {
        return id;
    }

    public UUID schoolId() {
        return schoolId;
    }

    public String fullName() {
        return fullName;
    }

    public String phone() {
        return phone;
    }

    public String relationship() {
        return relationship;
    }

    public String smsLanguage() {
        return smsLanguage;
    }
}
