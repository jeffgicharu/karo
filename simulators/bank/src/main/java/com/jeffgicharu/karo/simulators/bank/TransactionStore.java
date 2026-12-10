package com.jeffgicharu.karo.simulators.bank;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * The bank's transactions, in memory. Sequence numbers start from the current time in microseconds, so they
 * keep increasing across restarts and a client's saved cursor never points past new transactions.
 */
@Component
public class TransactionStore {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    private final Map<String, ConcurrentSkipListMap<Long, BankTransaction>> accounts = new ConcurrentHashMap<>();
    private final AtomicLong sequence;
    private final AtomicLong reference = new AtomicLong();
    private final Clock clock;

    public TransactionStore(Clock clock) {
        this.clock = clock;
        this.sequence = new AtomicLong(clock.millis() * 1000);
    }

    public BankTransaction deposit(
            String accountNumber, long amountMinor, String narrative, String reference, String name, String phone) {
        return add(accountNumber, amountMinor, true, narrative, reference, name, phone);
    }

    public BankTransaction add(
            String accountNumber,
            long amountMinor,
            boolean credit,
            String narrative,
            String depositorReference,
            String depositorName,
            String depositorPhone) {
        long next = sequence.incrementAndGet();
        LocalDate today = LocalDate.now(clock.withZone(NAIROBI));
        String id = "HB%s%06d"
                .formatted(today.toString().replace("-", "").substring(2), reference.incrementAndGet() % 1_000_000);
        var transaction = new BankTransaction(
                next,
                id,
                accountNumber,
                today,
                amountMinor,
                credit,
                narrative,
                depositorReference,
                depositorName,
                depositorPhone);
        accounts.computeIfAbsent(accountNumber, a -> new ConcurrentSkipListMap<>())
                .put(next, transaction);
        return transaction;
    }

    /** Transactions after the cursor, oldest first, and whether more remain. */
    public Page after(String accountNumber, long afterSequence, int limit) {
        var transactions = accounts.getOrDefault(accountNumber, new ConcurrentSkipListMap<>())
                .tailMap(afterSequence, false);
        List<BankTransaction> page = transactions.values().stream().limit(limit).toList();
        return new Page(page, transactions.size() > page.size());
    }

    public boolean isEmpty(String accountNumber) {
        return accounts.getOrDefault(accountNumber, new ConcurrentSkipListMap<>())
                .isEmpty();
    }

    public record Page(List<BankTransaction> transactions, boolean hasMore) {}
}
