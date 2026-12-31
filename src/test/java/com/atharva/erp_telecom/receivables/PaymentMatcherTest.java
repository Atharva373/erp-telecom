package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.receivables.PaymentMatcher.Invoice;
import com.atharva.erp_telecom.receivables.PaymentMatcher.Match;
import com.atharva.erp_telecom.receivables.PaymentMatcher.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentMatcherTest {

    private static Invoice invoice(long id, String due, String owed) {
        return new Invoice(id, LocalDate.parse(due), new BigDecimal(owed));
    }

    private static Money money(long id, String receivedOn, String amount) {
        return new Money(id, LocalDate.parse(receivedOn), new BigDecimal(amount));
    }

    private static Match match(long payment, long invoice, String amount) {
        return new Match(payment, invoice, new BigDecimal(amount));
    }

    private static final Invoice FIRST = invoice(1, "2027-01-19", "999.50");
    private static final Invoice SECOND = invoice(2, "2027-02-19", "588.82");
    private static final Money CHEQUE = money(7, "2027-01-10", "1200.00");

    @Test
    void theExampleOfTheDesign() {
        List<Match> afterPayment = PaymentMatcher.changes(List.of(FIRST), List.of(CHEQUE), List.of());
        assertThat(afterPayment).containsExactly(match(7, 1, "999.50"));

        List<Match> afterSecondInvoice = PaymentMatcher.changes(List.of(FIRST, SECOND), List.of(CHEQUE), afterPayment);
        assertThat(afterSecondInvoice).containsExactly(match(7, 2, "200.50"));

        List<Match> matched = List.of(match(7, 1, "999.50"), match(7, 2, "200.50"));
        Invoice credited = invoice(1, "2027-01-19", "988.88");
        assertThat(PaymentMatcher.changes(List.of(credited, SECOND), List.of(CHEQUE), matched))
                .containsExactlyInAnyOrder(match(7, 1, "-10.62"), match(7, 2, "10.62"));

        matched = List.of(match(7, 1, "988.88"), match(7, 2, "211.12"));
        Money returned = money(7, "2027-01-10", "0");
        assertThat(PaymentMatcher.changes(List.of(credited, SECOND), List.of(returned), matched))
                .containsExactlyInAnyOrder(match(7, 1, "-988.88"), match(7, 2, "-211.12"));
    }

    @Test
    void theOldestDueDateIsPaidFirstWhateverTheOrder() {
        assertThat(PaymentMatcher.changes(List.of(SECOND, FIRST), List.of(money(7, "2027-01-10", "1000.00")), List.of()))
                .containsExactly(match(7, 1, "999.50"), match(7, 2, "0.50"));
    }

    @Test
    void theOldestPaymentIsUsedFirst() {
        assertThat(PaymentMatcher.changes(List.of(SECOND),
                List.of(money(8, "2027-02-02", "500.00"), money(7, "2027-02-01", "100.00")), List.of()))
                .containsExactly(match(7, 2, "100.00"), match(8, 2, "488.82"));
    }

    @Test
    void aReversedPaymentIsReplacedByMoneyThatIsUnused() {
        assertThat(PaymentMatcher.changes(List.of(SECOND),
                List.of(money(7, "2027-02-01", "0"), money(8, "2027-02-02", "600.00")), List.of(match(7, 2, "588.82"))))
                .containsExactlyInAnyOrder(match(7, 2, "-588.82"), match(8, 2, "588.82"));
    }

    @Test
    void theNewestPaymentIsSetFreeFirst() {
        assertThat(PaymentMatcher.changes(List.of(invoice(1, "2027-01-19", "70.00")),
                List.of(money(7, "2027-01-10", "60.00"), money(8, "2027-01-11", "40.00")),
                List.of(match(7, 1, "60.00"), match(8, 1, "40.00"))))
                .containsExactly(match(8, 1, "-30.00"));
    }

    /** Whatever happens to an account: nothing is over-used, no money lies next to an open invoice, a second run does nothing. */
    @Test
    void theRulesHoldAfterAnyRowOfEvents() {
        Random random = new Random(8);
        for (int account = 0; account < 300; account++) {
            List<Invoice> invoices = new ArrayList<>();
            List<Money> payments = new ArrayList<>();
            Map<String, Match> matched = new HashMap<>();
            for (int event = 0; event < 12; event++) {
                LocalDate day = LocalDate.of(2027, 1, 1).plusDays(random.nextInt(60));
                switch (random.nextInt(4)) {
                    case 0 -> invoices.add(new Invoice((long) event, day, BigDecimal.valueOf(1 + random.nextInt(50000), 2)));
                    case 1 -> payments.add(new Money((long) event, day, BigDecimal.valueOf(1 + random.nextInt(50000), 2)));
                    case 2 -> {     // a credit note on some invoice
                        if (!invoices.isEmpty()) {
                            int i = random.nextInt(invoices.size());
                            Invoice old = invoices.get(i);
                            invoices.set(i, new Invoice(old.id(), old.dueDate(),
                                    BigDecimal.valueOf(random.nextInt(old.owed().unscaledValue().intValue() + 1), 2)));
                        }
                    }
                    default -> {    // some payment is reversed
                        if (!payments.isEmpty()) {
                            int i = random.nextInt(payments.size());
                            payments.set(i, new Money(payments.get(i).paymentId(), payments.get(i).receivedOn(), BigDecimal.ZERO));
                        }
                    }
                }
                for (Match change : PaymentMatcher.changes(invoices, payments, matched.values())) {
                    matched.merge(change.paymentId() + "/" + change.invoiceId(), change, (a, b) ->
                            new Match(a.paymentId(), a.invoiceId(), a.amount().add(b.amount())));
                }
                assertThat(PaymentMatcher.changes(invoices, payments, matched.values())).isEmpty();
                assertThat(matched.values()).allMatch(m -> m.amount().signum() >= 0);

                BigDecimal open = BigDecimal.ZERO;
                for (Invoice i : invoices) {
                    BigDecimal left = i.owed().subtract(sum(matched, m -> m.invoiceId().equals(i.id())));
                    assertThat(left).isNotNegative();
                    open = open.add(left);
                }
                BigDecimal unused = BigDecimal.ZERO;
                for (Money p : payments) {
                    BigDecimal left = p.amount().subtract(sum(matched, m -> m.paymentId().equals(p.paymentId())));
                    assertThat(left).isNotNegative();
                    unused = unused.add(left);
                }
                assertThat(open.min(unused)).isEqualByComparingTo("0");
            }
        }
    }

    private static BigDecimal sum(Map<String, Match> matched, java.util.function.Predicate<Match> which) {
        return matched.values().stream().filter(which).map(Match::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
