package com.jeffgicharu.karo.ledger.domain.matching;

/**
 * One reason to think a payment is for a student, with how much it counts on its own. Independent pieces of
 * evidence are combined as probabilities: two 60% signals make 84%, not 120%.
 */
public enum Evidence {
    ADMISSION_NUMBER_EXACT(1.0, "The reference is the student's admission number"),
    ADMISSION_NUMBER_IN_TEXT(0.85, "The student's admission number appears in the reference"),
    ADMISSION_NUMBER_ENDING(0.6, "The reference contains the distinctive end of the student's admission number"),
    GUARDIAN_PHONE(0.8, "The payment came from a guardian's phone"),
    GUARDIAN_PHONE_MASKED(0.35, "The payer's partly hidden number fits a guardian's phone"),
    STUDENT_FULL_NAME(0.75, "The student's full name is in the reference"),
    STUDENT_NAME_PART(0.4, "Part of the student's name is in the reference"),
    GUARDIAN_NAME(0.35, "The payer's name matches a guardian's"),
    AMOUNT_CLEARS_BALANCE(0.3, "The amount is exactly what the student owes"),
    CLASS_MENTIONED(0.15, "The reference mentions the student's class");

    private final double weight;
    private final String description;

    Evidence(double weight, String description) {
        this.weight = weight;
        this.description = description;
    }

    public double weight() {
        return weight;
    }

    public String description() {
        return description;
    }
}
