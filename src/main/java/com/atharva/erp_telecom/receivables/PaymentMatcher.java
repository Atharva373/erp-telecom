package com.atharva.erp_telecom.receivables;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Decides which money pays which invoice of one billing account.
 *
 * <p>First, money is set free where an invoice has more than it still needs (a credit note came later) or a payment
 * has given more than it is worth (it was reversed). Then all unused money goes to the open invoices, the oldest
 * due date first and the oldest payment first. What was matched before stays as it is, so running this again on
 * its own result changes nothing.
 */
public final class PaymentMatcher {

    private PaymentMatcher() {
    }

    /** @param owed the total minus credit notes */
    public record Invoice(Long id, LocalDate dueDate, BigDecimal owed) {
    }

    /** @param amount what the payment is worth, 0 once it is reversed */
    public record Money(Long paymentId, LocalDate receivedOn, BigDecimal amount) {
    }

    /** An amount of a payment that pays an invoice; as a change, negative when it is set free. */
    public record Match(Long paymentId, Long invoiceId, BigDecimal amount) {
    }

    private record Pair(Long paymentId, Long invoiceId) {
    }

    /**
     * @param matched the sum of all earlier changes for each payment and invoice
     * @return what to add to it, at most one change for each payment and invoice
     */
    public static List<Match> changes(Collection<Invoice> invoices, Collection<Money> payments, Collection<Match> matched) {
        List<Invoice> oldestInvoices = invoices.stream()
                .sorted(Comparator.comparing(Invoice::dueDate).thenComparing(Invoice::id)).toList();
        List<Money> oldestPayments = payments.stream()
                .sorted(Comparator.comparing(Money::receivedOn).thenComparing(Money::paymentId)).toList();

        Map<Pair, BigDecimal> before = matched.stream()
                .collect(Collectors.toMap(m -> new Pair(m.paymentId(), m.invoiceId()), Match::amount));
        Map<Pair, BigDecimal> after = new LinkedHashMap<>(before);
        // What a payment can still give and what an invoice still needs. Negative when it is too much already.
        Map<Long, BigDecimal> unused = oldestPayments.stream().collect(Collectors.toMap(Money::paymentId, Money::amount));
        Map<Long, BigDecimal> open = oldestInvoices.stream().collect(Collectors.toMap(Invoice::id, Invoice::owed));
        before.forEach((pair, amount) -> {
            unused.merge(pair.paymentId(), amount.negate(), BigDecimal::add);
            open.merge(pair.invoiceId(), amount.negate(), BigDecimal::add);
        });

        // Set free, the newest first: that is what was matched last.
        for (Money payment : newestFirst(oldestPayments)) {
            for (Invoice invoice : newestFirst(oldestInvoices)) {
                Pair pair = new Pair(payment.paymentId(), invoice.id());
                BigDecimal tooMuch = unused.get(pair.paymentId()).min(open.get(pair.invoiceId())).negate();
                BigDecimal free = tooMuch.min(after.getOrDefault(pair, BigDecimal.ZERO));
                if (free.signum() > 0) {
                    move(pair, free.negate(), after, unused, open);
                }
            }
        }
        for (Invoice invoice : oldestInvoices) {
            for (Money payment : oldestPayments) {
                BigDecimal amount = open.get(invoice.id()).min(unused.get(payment.paymentId()));
                if (amount.signum() > 0) {
                    move(new Pair(payment.paymentId(), invoice.id()), amount, after, unused, open);
                }
            }
        }

        List<Match> changes = new ArrayList<>();
        after.forEach((pair, amount) -> {
            BigDecimal change = amount.subtract(before.getOrDefault(pair, BigDecimal.ZERO));
            if (change.signum() != 0) {
                changes.add(new Match(pair.paymentId(), pair.invoiceId(), change));
            }
        });
        return changes;
    }

    private static void move(Pair pair, BigDecimal amount, Map<Pair, BigDecimal> matched,
                             Map<Long, BigDecimal> unused, Map<Long, BigDecimal> open) {
        matched.merge(pair, amount, BigDecimal::add);
        unused.merge(pair.paymentId(), amount.negate(), BigDecimal::add);
        open.merge(pair.invoiceId(), amount.negate(), BigDecimal::add);
    }

    private static <T> List<T> newestFirst(List<T> oldestFirst) {
        List<T> copy = new ArrayList<>(oldestFirst);
        Collections.reverse(copy);
        return copy;
    }
}
