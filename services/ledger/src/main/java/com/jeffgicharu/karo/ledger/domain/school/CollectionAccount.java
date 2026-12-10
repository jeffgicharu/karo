package com.jeffgicharu.karo.ledger.domain.school;

import java.util.UUID;

/** A paybill or bank account that belongs to one school. Payments into it are that school's. */
public record CollectionAccount(UUID id, UUID schoolId, CollectionChannel channel, String accountNumber) {}
