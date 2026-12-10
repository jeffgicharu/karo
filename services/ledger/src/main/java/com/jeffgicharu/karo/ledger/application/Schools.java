package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.school.CollectionAccount;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import java.util.Optional;
import java.util.UUID;

/** Schools and the accounts they collect fees into. */
public interface Schools {

    void create(UUID id, String name, String slug);

    Optional<UUID> findIdBySlug(String slug);

    /** Flags a school as the public demo, whose data is rebuilt every night. */
    void markDemo(UUID schoolId);

    UUID addCollectionAccount(UUID schoolId, CollectionChannel channel, String accountNumber, String label);

    /** The school's paybills and bank accounts, oldest first. */
    java.util.List<AccountView> collectionAccounts(UUID schoolId);

    record AccountView(UUID id, CollectionChannel channel, String accountNumber, String label) {}

    /** The school account a payment was made into, if any school has registered it. */
    Optional<CollectionAccount> findCollectionAccount(CollectionChannel channel, String accountNumber);
}
