package com.jeffgicharu.karo.ledger.setup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/**
 * A student as the set-up screens and imports see them. The ledger's matching code reads the same table
 * through {@code Students}; see ADR 15.
 */
@Entity
@Table(name = "student")
public class StudentProfile {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false, updatable = false)
    private UUID schoolId;

    @Column(name = "admission_number", nullable = false)
    private String admissionNumber;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "class_id")
    private UUID classId;

    @Column(nullable = false)
    private String status;

    protected StudentProfile() {}

    public StudentProfile(UUID id, UUID schoolId, String admissionNumber, String fullName, UUID classId) {
        this.id = Objects.requireNonNull(id);
        this.schoolId = Objects.requireNonNull(schoolId);
        this.admissionNumber = admissionNumber.trim();
        this.fullName = fullName.trim();
        this.classId = classId;
        this.status = "ACTIVE";
    }

    public void update(String fullName, UUID classId) {
        this.fullName = fullName.trim();
        this.classId = classId;
    }

    public void markLeft() {
        this.status = "LEFT";
    }

    public UUID id() {
        return id;
    }

    public UUID schoolId() {
        return schoolId;
    }

    public String admissionNumber() {
        return admissionNumber;
    }

    public String fullName() {
        return fullName;
    }

    public UUID classId() {
        return classId;
    }

    public boolean active() {
        return "ACTIVE".equals(status);
    }
}
