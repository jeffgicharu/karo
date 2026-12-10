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
        return createSchool(UUID.randomUUID(), name, slug);
    }

    /** Creates a school with a known ID, as the demo does so the gateway's demo accounts can refer to it. */
    @Transactional
    public UUID createSchool(UUID schoolId, String name, String slug) {
        schools.create(schoolId, name, slug);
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
        String label = bankName == null || bankName.isBlank()
                ? "Bank account " + accountNumber
                : bankName.trim() + " " + accountNumber;
        return schools.addCollectionAccount(schoolId, CollectionChannel.BANK_ACCOUNT, accountNumber, label);
    }
}
