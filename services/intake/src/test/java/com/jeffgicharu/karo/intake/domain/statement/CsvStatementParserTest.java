package com.jeffgicharu.karo.intake.domain.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.StringReader;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CsvStatementParserTest {

    final CsvStatementParser parser = new CsvStatementParser();

    @Test
    void readsAStatementWithSeparateCreditAndDebitColumnsAfterAPreamble() throws Exception {
        String csv = """
                Harambee Bank,,,,,
                Account,0120445566,,,,
                Period,01/01/2027 - 31/01/2027,,,,
                Transaction Date,Value Date,Narrative,Reference,Debit,Credit
                06/01/2027,06/01/2027,CASH DEP MA-2023-0142 ACHIENG,FT27006A1B2C,,"15,000.00"
                06/01/2027,06/01/2027,BANK CHARGES,FT27006CHG01,150.00,
                07/01/2027,07/01/2027,EFT FROM J MWANGI FEES FAITH KEVIN,FT27007X9Y8Z,,"24,000.00"
                ,,Closing balance,,,"38,850.00"
                """;

        Statement statement = parser.parse(new StringReader(csv));

        assertThat(statement.lines()).hasSize(3);
        assertThat(statement.credits()).hasSize(2);
        StatementLine first = statement.credits().getFirst();
        assertThat(first.valueDate()).isEqualTo(LocalDate.of(2027, 1, 6));
        assertThat(first.amountMinor()).isEqualTo(1_500_000);
        assertThat(first.bankReference()).isEqualTo("FT27006A1B2C");
        assertThat(first.narrative()).isEqualTo("CASH DEP MA-2023-0142 ACHIENG");
    }

    @Test
    void readsASignedAmountColumnAndOtherDateStyles() throws Exception {
        String csv = """
                Date,Description,Amount
                2027-01-08,Deposit HALIMA ABDI 219,22000
                08-Jan-2027,Cheque 000123,-5000.50
                """;

        Statement statement = parser.parse(new StringReader(csv));

        assertThat(statement.lines())
                .extracting(StatementLine::direction)
                .containsExactly(StatementLine.Direction.CREDIT, StatementLine.Direction.DEBIT);
        assertThat(statement.lines().get(1).amountMinor()).isEqualTo(500_050);
        assertThat(statement.lines().get(1).valueDate()).isEqualTo(LocalDate.of(2027, 1, 8));
    }

    @Test
    void explainsWhichRowCouldNotBeRead() {
        String csv = """
                Date,Narrative,Credit
                06/01/2027,Fine,100.00
                not-a-date,Broken,200.00
                """;

        assertThatThrownBy(() -> parser.parse(new StringReader(csv)))
                .isInstanceOf(StatementFormatException.class)
                .hasMessage("Row 3: not a date: not-a-date");
    }

    @Test
    void refusesFilesWithoutARecognisableHeader() {
        assertThatThrownBy(() -> parser.parse(new StringReader("a,b,c\n1,2,3\n")))
                .isInstanceOf(StatementFormatException.class)
                .hasMessageContaining("No header row");
    }
}
