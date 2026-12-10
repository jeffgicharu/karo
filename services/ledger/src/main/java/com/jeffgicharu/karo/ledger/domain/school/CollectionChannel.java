package com.jeffgicharu.karo.ledger.domain.school;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;

/** The kind of account a school collects fees into. */
public enum CollectionChannel {
    MPESA_PAYBILL(ChartOfAccounts.MPESA_CLEARING),
    BANK_ACCOUNT(ChartOfAccounts.BANK);

    private final ChartOfAccounts ledgerAccount;

    CollectionChannel(ChartOfAccounts ledgerAccount) {
        this.ledgerAccount = ledgerAccount;
    }

    /** The school ledger account that money arriving through this channel is debited to. */
    public ChartOfAccounts ledgerAccount() {
        return ledgerAccount;
    }

    public static CollectionChannel of(PaymentChannel channel) {
        return switch (channel) {
            case MPESA_C2B -> MPESA_PAYBILL;
            case BANK_FILE, BANK_FEED -> BANK_ACCOUNT;
        };
    }
}
