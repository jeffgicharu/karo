package com.jeffgicharu.karo.simulators.bank;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

/**
 * A few deposits into the demo school's account when the bank starts empty, written the way branch cashiers
 * and parents really write them. Names and numbers are invented.
 */
@Component
@ConditionalOnBooleanProperty("harambee.demo-deposits")
class DemoDeposits implements ApplicationRunner {

    static final String DEMO_ACCOUNT = "0120445566";

    private final TransactionStore store;

    DemoDeposits(TransactionStore store) {
        this.store = store;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!store.isEmpty(DEMO_ACCOUNT)) {
            return;
        }
        store.deposit(DEMO_ACCOUNT, 2_200_000, "CASH DEP HALIMA ABDI GRADE 8", "MA-2022-0219", "AMINA ABDI", null);
        store.deposit(DEMO_ACCOUNT, 1_000_000, "CHQ DEP 004512 FEES", null, "ROSE OUMA", "254700000106");
        store.deposit(DEMO_ACCOUNT, 1_500_000, "AGENCY DEP NATASHA NJERI ADM 0047", "0047", "PETER NJOROGE", null);
        store.add(DEMO_ACCOUNT, 35_000, false, "LEDGER FEE", null, null, null);
    }
}
