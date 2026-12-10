package com.jeffgicharu.karo.ledger.setup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Something a school charges for. Optional items, such as transport or lunch, are billed only to students
 * who take them.
 */
@Entity
@Table(name = "fee_item")
public class FeeItem {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false, updatable = false)
    private UUID schoolId;

    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private boolean optional;

    protected FeeItem() {}

    public FeeItem(UUID schoolId, String code, String name, boolean optional) {
        this.id = UUID.randomUUID();
        this.schoolId = Objects.requireNonNull(schoolId);
        this.code = code.trim().toUpperCase(Locale.ROOT);
        this.name = name.trim();
        this.optional = optional;
    }

    public UUID id() {
        return id;
    }

    public UUID schoolId() {
        return schoolId;
    }

    public String code() {
        return code;
    }

    public String name() {
        return name;
    }

    public boolean optional() {
        return optional;
    }
}
