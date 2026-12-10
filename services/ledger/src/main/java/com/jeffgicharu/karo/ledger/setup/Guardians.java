package com.jeffgicharu.karo.ledger.setup;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Every lookup names the school; there is deliberately no way to load a row by ID alone (ADR 15). */
public interface Guardians extends Repository<Guardian, UUID> {

    Guardian save(Guardian entity);

    /** Saves and writes at once, for when SQL later in the same transaction refers to the row. */
    Guardian saveAndFlush(Guardian entity);

    Optional<Guardian> findBySchoolIdAndPhone(UUID schoolId, String phone);
}
