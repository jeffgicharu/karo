package com.jeffgicharu.karo.ledger.setup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/** A class and optional stream, such as "Grade 7" stream "East". Fees are set per class and term. */
@Entity
@Table(name = "school_class")
public class SchoolClass {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false, updatable = false)
    private UUID schoolId;

    @Column(nullable = false)
    private String name;

    private String stream;

    protected SchoolClass() {}

    public SchoolClass(UUID schoolId, String name, String stream) {
        this.id = UUID.randomUUID();
        this.schoolId = Objects.requireNonNull(schoolId);
        this.name = name.trim();
        this.stream = stream == null || stream.isBlank() ? null : stream.trim();
    }

    public UUID id() {
        return id;
    }

    public UUID schoolId() {
        return schoolId;
    }

    public String name() {
        return name;
    }

    public String stream() {
        return stream;
    }

    /** "Grade 7 East", or just "Grade 7" without a stream. */
    public String displayName() {
        return stream == null ? name : name + " " + stream;
    }
}
