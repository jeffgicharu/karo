package com.jeffgicharu.karo.events;

/** Where a payment notification came from. */
public enum PaymentChannel {
    /** Safaricom Daraja C2B confirmation for a paybill. */
    MPESA_C2B,
    /** A line in a bank statement file uploaded by a bursar. */
    BANK_FILE,
    /** A transaction pulled from a bank's statement feed. */
    BANK_FEED
}
