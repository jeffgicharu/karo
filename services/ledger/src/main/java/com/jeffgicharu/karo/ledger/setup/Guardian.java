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

    protected Guardian() {}

    public Guardian(UUID schoolId, String fullName, PhoneNumber phone, String relationship) {
        this.id = UUID.randomUUID();
        this.schoolId = Objects.requireNonNull(schoolId);
        this.fullName = fullName.trim();
        this.phone = phone.value();
        this.phoneHash = phone.sha256();
        this.relationship = relationship == null || relationship.isBlank() ? null : relationship.trim();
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
}
