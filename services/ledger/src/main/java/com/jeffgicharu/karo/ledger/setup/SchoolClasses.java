package com.jeffgicharu.karo.ledger.setup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Every lookup names the school; there is deliberately no way to load a row by ID alone (ADR 15). */
public interface SchoolClasses extends Repository<SchoolClass, UUID> {

    SchoolClass save(SchoolClass entity);

    /** Saves and writes at once, for when SQL later in the same transaction refers to the row. */
    SchoolClass saveAndFlush(SchoolClass entity);

    List<SchoolClass> findBySchoolIdOrderByNameAscStreamAsc(UUID schoolId);

    Optional<SchoolClass> findByIdAndSchoolId(UUID id, UUID schoolId);

    Optional<SchoolClass> findBySchoolIdAndNameIgnoreCaseAndStreamIgnoreCase(UUID schoolId, String name, String stream);

    Optional<SchoolClass> findBySchoolIdAndNameIgnoreCaseAndStreamIsNull(UUID schoolId, String name);
}
