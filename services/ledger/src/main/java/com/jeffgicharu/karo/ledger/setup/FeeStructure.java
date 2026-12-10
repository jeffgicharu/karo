package com.jeffgicharu.karo.ledger.setup;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** What each fee item costs for one class in one term. */
@Entity
@Table(name = "fee_structure")
public class FeeStructure {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false, updatable = false)
    private UUID schoolId;

    @Column(name = "term_id", nullable = false, updatable = false)
    private UUID termId;

    @Column(name = "class_id", nullable = false, updatable = false)
    private UUID classId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "fee_structure_line", joinColumns = @JoinColumn(name = "fee_structure_id"))
    private Set<Line> lines = new HashSet<>();

    protected FeeStructure() {}

    public FeeStructure(UUID schoolId, UUID termId, UUID classId) {
        this.id = UUID.randomUUID();
        this.schoolId = Objects.requireNonNull(schoolId);
        this.termId = Objects.requireNonNull(termId);
        this.classId = Objects.requireNonNull(classId);
        this.updatedAt = Instant.now();
    }

    /** Replaces every amount. Items not in the map are no longer charged for this class and term. */
    public void setAmounts(Map<UUID, Long> amountsByFeeItem) {
        if (amountsByFeeItem.isEmpty()) {
            throw new SetupRuleException("A fee structure needs at least one item");
        }
        amountsByFeeItem.forEach((item, amount) -> {
            if (amount == null || amount <= 0) {
                throw new SetupRuleException("Fee amounts must be positive");
            }
        });
        lines.clear();
        amountsByFeeItem.forEach((item, amount) -> lines.add(new Line(item, amount)));
        updatedAt = Instant.now();
    }

    public Map<UUID, Long> amounts() {
        return lines.stream().collect(Collectors.toUnmodifiableMap(Line::feeItemId, Line::amountMinor));
    }

    public UUID id() {
        return id;
    }

    public UUID termId() {
        return termId;
    }

    public UUID classId() {
        return classId;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    @Embeddable
    public record Line(
            @Column(name = "fee_item_id", nullable = false) UUID feeItemId,
            @Column(name = "amount_minor", nullable = false) Long amountMinor) {}
}
