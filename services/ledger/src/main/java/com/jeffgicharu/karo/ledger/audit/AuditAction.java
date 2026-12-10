package com.jeffgicharu.karo.ledger.audit;

/** What happened, in the audit log. */
public enum AuditAction {
    PAYMENT_ALLOCATED("Payment applied"),
    ALLOCATION_REVERSED("Payment taken back"),
    REFUND_REQUESTED("Refund requested"),
    REFUND_PAID("Refund paid"),
    SUGGESTION_DISMISSED("Suggestion dismissed"),
    REMINDERS_REQUESTED("Reminders sent"),
    INVOICES_ISSUED("Term invoices issued"),
    CHARGE_ADDED("Charge added"),
    CREDIT_GRANTED("Credit granted"),
    STUDENT_ENROLLED("Student enrolled"),
    STUDENT_UPDATED("Student updated"),
    STUDENTS_IMPORTED("Students imported"),
    TERM_CREATED("Term created"),
    FEE_STRUCTURE_SET("Fees set"),
    DATA_EXPORTED("Data exported");

    private final String label;

    AuditAction(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
