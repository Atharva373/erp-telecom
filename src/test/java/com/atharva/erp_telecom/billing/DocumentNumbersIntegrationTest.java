package com.atharva.erp_telecom.billing;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.atharva.erp_telecom.billing.DocumentKind.CREDIT_NOTE;
import static com.atharva.erp_telecom.billing.DocumentKind.INVOICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(DocumentNumbers.class)
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@Sql(statements = "DELETE FROM document_counter")
class DocumentNumbersIntegrationTest {

    private static final String MH = "PHOTON_MH";
    private static final LocalDate MARCH = LocalDate.parse("2027-03-31");
    private static final LocalDate APRIL = LocalDate.parse("2027-04-01");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired DocumentNumbers numbers;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private String next(DocumentKind kind, LocalDate date) {
        return tx.execute(status -> numbers.next(kind, MH, date));
    }

    @Test
    void everyYearAndKindHasItsOwnSeries() {
        assertThat(next(INVOICE, MARCH)).isEqualTo("MH-2627-000001");
        assertThat(next(INVOICE, APRIL)).isEqualTo("MH-2728-000001");
        // The March bill run often runs in April: back to the old year.
        assertThat(next(INVOICE, MARCH)).isEqualTo("MH-2627-000002");
        assertThat(next(CREDIT_NOTE, MARCH)).isEqualTo("MHC-2627-000001");
    }

    @Test
    void anInvoiceThatFailsGivesItsNumberBack() {
        next(INVOICE, MARCH);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            assertThat(numbers.next(INVOICE, MH, MARCH)).isEqualTo("MH-2627-000002");
            throw new IllegalArgumentException("something went wrong later");
        })).isInstanceOf(IllegalArgumentException.class);
        assertThat(next(INVOICE, MARCH)).isEqualTo("MH-2627-000002");
    }

    @Test
    void twoAtOnceWaitForEachOther() throws Exception {
        CountDownLatch taken = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            numbers.next(INVOICE, MH, MARCH);
            taken.countDown();
            await(goOn);
            status.setRollbackOnly();
        }));
        await(taken);
        CompletableFuture<String> second = CompletableFuture.supplyAsync(() -> next(INVOICE, MARCH));
        Thread.sleep(300);
        assertThat(second).isNotDone();
        goOn.countDown();
        first.get(10, TimeUnit.SECONDS);
        // The first one failed, so the second one got its number.
        assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo("MH-2627-000001");
    }

    @Test
    void manyAtOnceLeaveNoGap() {
        List<CompletableFuture<String>> all = IntStream.range(0, 40)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> next(INVOICE, MARCH))).toList();
        assertThat(all.stream().map(CompletableFuture::join))
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, 40).mapToObj("MH-2627-%06d"::formatted).toList());
    }

    @Test
    void refusesWhatTheLawDoesNotAllow() {
        jdbc.update("INSERT INTO document_counter VALUES ('PHOTON_MH', '2627', 'CREDIT_NOTE', 999999)");
        assertThat(next(CREDIT_NOTE, MARCH)).isEqualTo("MHC-2627-1000000").hasSize(16);
        jdbc.update("UPDATE document_counter SET last_number = 9999999");
        assertThatThrownBy(() -> next(CREDIT_NOTE, MARCH)).hasMessageContaining("longer than the 16 characters");

        assertThatThrownBy(() -> tx.execute(status -> numbers.next(INVOICE, "NOPE", MARCH)))
                .hasMessageContaining("NOPE has no documentPrefix");
        // Without a transaction the number could not be given back.
        assertThatThrownBy(() -> numbers.next(INVOICE, MH, MARCH)).isInstanceOf(IllegalTransactionStateException.class);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
