package com.jeffgicharu.karo.ledger.setup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

/** Every lookup names the school; there is deliberately no way to load a row by ID alone (ADR 15). */
public interface StudentProfiles extends Repository<StudentProfile, UUID>, JpaSpecificationExecutor<StudentProfile> {

    StudentProfile save(StudentProfile entity);

    Optional<StudentProfile> findByIdAndSchoolId(UUID id, UUID schoolId);

    Optional<StudentProfile> findBySchoolIdAndAdmissionNumber(UUID schoolId, String admissionNumber);

    List<StudentProfile> findBySchoolIdAndClassIdAndStatus(UUID schoolId, UUID classId, String status);
}
