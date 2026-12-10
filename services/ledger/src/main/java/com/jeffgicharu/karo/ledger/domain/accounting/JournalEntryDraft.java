package com.jeffgicharu.karo.ledger.domain.accounting;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A journal entry ready to post. Construction enforces the double-entry rule: at least two lines, and
 * total debits equal to total credits. The database checks the same rule again when the entry commits.
 *
 * @param effectiveAt when the business event happened, for example when the parent paid
 * @param recordedBy who caused the entry: a user ID, or {@code system:<component>} for automatic entries
 * @param sourceType what the entry is about, for example {@code PAYMENT}
 * @param sourceId the ID of that thing
 */
public record JournalEntryDraft(
        UUID schoolId,
        EntryType type,
        String description,
        Instant effectiveAt,
        String recordedBy,
        String sourceType,
        UUID sourceId,
        List<PostingLine> lines) {

    public JournalEntryDraft {
        Objects.requireNonNull(schoolId, "schoolId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(effectiveAt, "effectiveAt");
        if (description == null || description.isBlank()) {
            throw new UnbalancedEntryException("An entry needs a description");
        }
        if (recordedBy == null || recordedBy.isBlank()) {
            throw new UnbalancedEntryException("An entry needs to say who recorded it");
        }
        if (lines == null || lines.size() < 2) {
            throw new UnbalancedEntryException("An entry needs at least two lines");
        }
        long net = lines.stream()
                .mapToLong(line -> line.side().signed(line.amountMinor()))
                .sum();
        if (net != 0) {
            throw new UnbalancedEntryException("Debits and credits differ by " + net + " minor units");
        }
        // Post in account order so concurrent entries lock balances in the same order and cannot deadlock.
        lines = lines.stream()
                .sorted(Comparator.comparing(PostingLine::ledgerAccountId))
                .toList();
    }

    /** Total of the debit lines, which equals the total of the credit lines. */
    public long amountMinor() {
        return lines.stream()
                .filter(line -> line.side() == Side.DEBIT)
                .mapToLong(PostingLine::amountMinor)
                .sum();
    }
}
