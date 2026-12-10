package com.jeffgicharu.karo.ledger.setup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Every lookup names the school; there is deliberately no way to load a row by ID alone (ADR 15). */
public interface AcademicTerms extends Repository<AcademicTerm, UUID> {

    AcademicTerm save(AcademicTerm entity);

    List<AcademicTerm> findBySchoolIdOrderByStartsOnDesc(UUID schoolId);

    Optional<AcademicTerm> findByIdAndSchoolId(UUID id, UUID schoolId);
}
