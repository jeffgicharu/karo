package com.jeffgicharu.karo.ledger.domain.student;

import java.util.UUID;

/**
 * A student enrolled at a school.
 *
 * @param receivableAccountId the student's own account in the school ledger: positive when fees are owed,
 *     negative when the family has paid ahead
 */
public record Student(
        UUID id, UUID schoolId, String admissionNumber, String fullName, String className, UUID receivableAccountId) {}
