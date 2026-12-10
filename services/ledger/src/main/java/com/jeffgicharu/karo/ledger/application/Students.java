package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.student.Student;
import java.util.Optional;
import java.util.UUID;

/** Students and their receivable accounts. */
public interface Students {

    /** Stores a new student; the receivable account is opened separately. */
    void insert(UUID studentId, UUID schoolId, String admissionNumber, String fullName, String className);

    /**
     * Finds a student by normalised admission number within one school.
     *
     * @param admissionKey the output of {@code AccountReferences.normalise}
     */
    Optional<Student> findByAdmissionKey(UUID schoolId, String admissionKey);

    Optional<Student> findById(UUID schoolId, UUID studentId);
}
