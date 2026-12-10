package com.jeffgicharu.karo.ledger.setup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Every lookup names the school; there is deliberately no way to load a row by ID alone (ADR 15). */
public interface FeeItems extends Repository<FeeItem, UUID> {

    FeeItem save(FeeItem entity);

    /** Saves and writes at once, for when SQL later in the same transaction refers to the row. */
    FeeItem saveAndFlush(FeeItem entity);

    List<FeeItem> findBySchoolIdOrderByCodeAsc(UUID schoolId);

    List<FeeItem> findBySchoolIdAndIdIn(UUID schoolId, Collection<UUID> ids);

    Optional<FeeItem> findBySchoolIdAndCode(UUID schoolId, String code);
}
