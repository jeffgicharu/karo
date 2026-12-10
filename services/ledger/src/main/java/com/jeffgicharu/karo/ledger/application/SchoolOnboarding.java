package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sets up a new school: the school itself, its chart of accounts and its collection accounts. */
@Service
public class SchoolOnboarding {

    private final Schools schools;
    private final LedgerAccounts accounts;

    public SchoolOnboarding(Schools schools, LedgerAccounts accounts) {
        this.schools = schools;
        this.accounts = accounts;
    }

    @Transactional
    public UUID createSchool(String name, String slug) {
        UUID schoolId = schools.create(name, slug);
        accounts.openSchoolAccounts(schoolId);
        return schoolId;
    }

    @Transactional
    public UUID addPaybill(UUID schoolId, String shortCode) {
        return schools.addCollectionAccount(
                schoolId, CollectionChannel.MPESA_PAYBILL, shortCode, "M-Pesa paybill " + shortCode);
    }

    @Transactional
    public UUID addBankAccount(UUID schoolId, String accountNumber, String bankName) {
        return schools.addCollectionAccount(
                schoolId, CollectionChannel.BANK_ACCOUNT, accountNumber, bankName + " " + accountNumber);
    }
}
