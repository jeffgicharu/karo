package com.jeffgicharu.karo.intake.domain.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class Mt940ParserTest {

    final Mt940Parser parser = new Mt940Parser();

    static final String STATEMENT = """
            {1:F01HRMBKENAXXXX0000000000}{2:I940HRMBKENAXXXXN}{4:
            :20:STMT270106
            :25:HRMBKENA/0120445566
            :28C:00006/001
            :60F:C270105KES1000,00
            :61:2701060106C15000,00NTRFMA-2023-0142//FT27006A1B2C
            :86:CASH DEPOSIT ACHIENG OTIENO
            ADM MA-2023-0142
            :61:2701060106D150,00NCHGNONREF//FT27006CHG01
            :86:LEDGER FEE
            :61:2701070107C24000,NTRFADM/0031//FT27007X9Y8Z
            :86:EFT J MWANGI 0700000103 FEES FAITH AND KEVIN
            :61:2701070107RC500,00NTRFNONREF//FT27007REV01
            :86:REVERSAL OF DEPOSIT FT27004ZZZZ
            :62F:C270107KES39350,00
            -}
            """;

    @Test
    void readsTheAccountAndEveryStatementLine() {
        Statement statement = parser.parse(STATEMENT);

        assertThat(statement.accountNumber()).isEqualTo("0120445566");
        assertThat(statement.lines()).hasSize(4);
        assertThat(statement.credits()).hasSize(2);
    }

    @Test
    void separatesTheDepositorsReferenceFromTheBanksAndJoinsMultiLineNarratives() {
        StatementLine deposit = parser.parse(STATEMENT).lines().getFirst();

        assertThat(deposit.valueDate()).isEqualTo(LocalDate.of(2027, 1, 6));
        assertThat(deposit.amountMinor()).isEqualTo(1_500_000);
        assertThat(deposit.customerReference()).isEqualTo("MA-2023-0142");
        assertThat(deposit.bankReference()).isEqualTo("FT27006A1B2C");
        assertThat(deposit.narrative()).isEqualTo("CASH DEPOSIT ACHIENG OTIENO ADM MA-2023-0142");
    }

    @Test
    void handlesReferencesWithSlashesAndAmountsWithoutDecimals() {
        StatementLine eft = parser.parse(STATEMENT).lines().get(2);

        assertThat(eft.customerReference()).isEqualTo("ADM/0031");
        assertThat(eft.amountMinor()).isEqualTo(2_400_000);
    }

    @Test
    void treatsAReversedCreditAsMoneyGoingOutAndNonrefAsNoReference() {
        var lines = parser.parse(STATEMENT).lines();

        assertThat(lines.get(1).customerReference()).isNull();
        assertThat(lines.get(3).direction()).isEqualTo(StatementLine.Direction.DEBIT);
    }

    @Test
    void refusesTextThatIsNotMt940() {
        assertThatThrownBy(() -> parser.parse("Date,Amount\n2027-01-01,100"))
                .isInstanceOf(StatementFormatException.class);
    }
}
