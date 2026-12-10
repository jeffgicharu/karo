package com.jeffgicharu.karo.ledger.setup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Every lookup names the school; there is deliberately no way to load a row by ID alone (ADR 15). */
public interface FeeStructures extends Repository<FeeStructure, UUID> {

    FeeStructure save(FeeStructure entity);

    Optional<FeeStructure> findBySchoolIdAndTermIdAndClassId(UUID schoolId, UUID termId, UUID classId);

    List<FeeStructure> findBySchoolIdAndTermId(UUID schoolId, UUID termId);
}
