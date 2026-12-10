package com.jeffgicharu.karo.intake.adapter.in.bankfile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class BankStatementUploadTest {

    /** Stands in for the ledger: the caller's school owns the accounts in {@link #OWNED_ACCOUNTS}. */
    static final HttpServer ledger = start();

    @DynamicPropertySource
    static void ledger(DynamicPropertyRegistry registry) {
        registry.add(
                "karo.services.ledger",
                () -> "http://localhost:" + ledger.getAddress().getPort());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    final String bursar = TestTokens.bursar(UUID.randomUUID());

    @Test
    void importsTheCreditsOfAnMt940StatementOnceEvenIfUploadedTwice() throws Exception {
        String account = "0120" + random(6);
        String statement = mt940(account, "FT" + random(8), "FT" + random(8));

        mvc.perform(upload(account, "statement.sta", statement))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format").value("MT940"))
                .andExpect(jsonPath("$.lines").value(3))
                .andExpect(jsonPath("$.credits").value(2))
                .andExpect(jsonPath("$.accepted").value(2));
        mvc.perform(upload(account, "statement.sta", statement))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail")
                        .value(org.hamcrest.Matchers.startsWith("This exact file was already imported")));

        assertThat(jdbc.sql(
                                "select count(*) from received_payment where collection_account = :a and channel = 'BANK_FILE'")
                        .param("a", account)
                        .query(Long.class)
                        .single())
                .isEqualTo(2);
        assertThat(jdbc.sql(
                                "select payer_phone from received_payment where collection_account = :a and amount_minor = 2400000")
                        .param("a", account)
                        .query(String.class)
                        .single())
                .as("phone numbers in the narrative help matching")
                .isEqualTo("254700000103");
    }

    @Test
    void recognisesLinesAlreadyImportedFromAnOverlappingStatement() throws Exception {
        String account = "0120" + random(6);
        String sharedReference = "FT" + random(8);
        mvc.perform(upload(account, "week1.sta", mt940(account, sharedReference, "FT" + random(8))))
                .andExpect(jsonPath("$.accepted").value(2));

        String csv = """
                Value Date,Narrative,Reference,Debit,Credit
                06/01/2027,CASH DEPOSIT ACHIENG OTIENO,%s,,"15,000.00"
                09/01/2027,DEP HALIMA 219,FT%s,,"22,000.00"
                """.formatted(sharedReference, random(8));
        mvc.perform(upload(account, "week2.csv", csv))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format").value("CSV"))
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.duplicates").value(1));
    }

    @Test
    void refusesAccountsThatAreNotTheSchoolsOwn() throws Exception {
        mvc.perform(upload("9999999999", "x.csv", "Date,Credit\n2027-01-06,100\n"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Account 9999999999 is not one of your school's bank accounts"));
    }

    @Test
    void refusesAStatementForADifferentAccountThanTheOneChosen() throws Exception {
        String chosen = "0120" + random(6);
        mvc.perform(upload(chosen, "other.sta", mt940("0120000000", "FT1", "FT2")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("The statement is for account 0120000000, not " + chosen));
    }

    @Test
    void keepsUploadsForSchoolStaff() throws Exception {
        mvc.perform(upload("0120445566", "x.csv", "Date,Credit\n", TestTokens.parent("254712345678")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/bank-statements")).andExpect(status().isUnauthorized());
    }

    private MockMultipartHttpServletRequestBuilder upload(String account, String fileName, String content) {
        return upload(account, fileName, content, bursar);
    }

    private MockMultipartHttpServletRequestBuilder upload(
            String account, String fileName, String content, String token) {
        if (account.startsWith("0120")) {
            OWNED_ACCOUNTS.add(account);
        }
        var builder = multipart("/bank-statements")
                .file(new MockMultipartFile(
                        "file", fileName, "application/octet-stream", content.getBytes(StandardCharsets.UTF_8)));
        builder.param("accountNumber", account);
        builder.header("Authorization", token);
        return builder;
    }

    private static String mt940(String account, String depositReference, String eftReference) {
        return """
                :20:STMT270106
                :25:HRMBKENA/%s
                :28C:00006/001
                :60F:C270105KES1000,00
                :61:2701060106C15000,00NTRFMA-2023-0142//%s
                :86:CASH DEPOSIT ACHIENG OTIENO
                :61:2701060106D150,00NCHGNONREF//FTCHG%s
                :86:LEDGER FEE
                :61:2701070107C24000,00NTRFNONREF//%s
                :86:EFT J MWANGI 0700000103 FEES FAITH AND KEVIN
                :62F:C270107KES39850,00
                -
                """.formatted(account, depositReference, random(4), eftReference);
    }

    private static String random(int digits) {
        return String.valueOf((long) (Math.random() * Math.pow(10, digits)) + (long) Math.pow(10, digits))
                .substring(1);
    }

    @AfterAll
    static void stop() {
        ledger.stop(0);
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/collection-accounts", exchange -> {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                String body = auth == null || !auth.startsWith("Bearer ")
                        ? "[]"
                        : "[{\"channel\":\"MPESA_PAYBILL\",\"accountNumber\":\"600984\"}" + ownedAccounts() + "]";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String ownedAccounts() {
        return OWNED_ACCOUNTS.stream()
                .map(a -> ",{\"channel\":\"BANK_ACCOUNT\",\"accountNumber\":\"" + a + "\"}")
                .reduce("", String::concat);
    }

    static final java.util.Set<String> OWNED_ACCOUNTS = java.util.concurrent.ConcurrentHashMap.newKeySet();
}
