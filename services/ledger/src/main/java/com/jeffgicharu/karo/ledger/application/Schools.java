package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.school.CollectionAccount;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import java.util.Optional;
import java.util.UUID;

/** Schools and the accounts they collect fees into. */
public interface Schools {

    UUID create(String name, String slug);

    Optional<UUID> findIdBySlug(String slug);

    UUID addCollectionAccount(UUID schoolId, CollectionChannel channel, String accountNumber, String label);

    /** The school account a payment was made into, if any school has registered it. */
    Optional<CollectionAccount> findCollectionAccount(CollectionChannel channel, String accountNumber);
}
