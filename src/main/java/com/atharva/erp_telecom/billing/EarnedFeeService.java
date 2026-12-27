package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.domain.event.EarnedFeesAccountingEvent;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.billing.EarnedFeeCalculator.Part;
import com.atharva.erp_telecom.billing.EarnedFeeRepository.Booked;
import com.atharva.erp_telecom.billing.FeeService.SubscriptionTerms;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Books plan fees as revenue in the month of the service: DR 1150 Unbilled Receivables, CR fee revenue. The invoice
 * takes them out of 1150 later, as it does with usage.
 *
 * <p>There is one rule: work out what is earned up to a day, and book the difference to what is booked already. A
 * second run finds no difference, a run after a missed one books both months, and when a subscription ended earlier
 * the difference is negative and is taken back. Fees that are on an invoice are settled and never looked at again.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EarnedFeeService {

    private final BillingAccountRepository billingAccounts;
    private final FeeService fees;
    private final EarnedFeeRepository earnedFees;
    private final AccountingService accountingService;
    private final PostingDateRule postingDateRule;

    private record PartKey(Long contractId, FeeType type, LocalDate firstDay) {
    }

    /** What has to be booked for one part. */
    private record Change(PartKey part, LocalDate lastDay, BigDecimal amount) {
    }

    /** One journal: everything of one day that goes in the same direction. */
    private record JournalKey(LocalDate day, boolean takenBack) {
    }

    /**
     * Books what this billing account has earned up to a day and is not booked yet, in the caller's transaction.
     * The day must be the end of a month or of a bill cycle. Returns the number of journals.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int earn(Long billingAccountId, LocalDate upTo) {
        // Two runs would both see the same difference and book it twice.
        FinanceProfile account = billingAccounts.findByIdForUpdate(billingAccountId)
                .orElseThrow(() -> new IllegalStateException("Billing account " + billingAccountId + " does not exist"));
        Map<JournalKey, List<Change>> journals = differences(fees.terms(account, upTo), upTo);
        journals.forEach((journal, changes) -> post(account, journal, changes));
        return journals.size();
    }

    private Map<JournalKey, List<Change>> differences(List<SubscriptionTerms> subscriptions, LocalDate upTo) {
        Map<JournalKey, List<Change>> journals = new TreeMap<>(
                Comparator.comparing(JournalKey::day).thenComparing(JournalKey::takenBack));
        if (subscriptions.isEmpty()) {
            return journals;
        }
        Map<PartKey, Booked> booked = new HashMap<>();
        earnedFees.findBooked(subscriptions.stream().map(s -> s.subscription().getContractId()).toList(), upTo)
                .forEach(b -> booked.put(new PartKey(b.contractId(), b.feeType(), b.firstDay()), b));

        for (SubscriptionTerms subscription : subscriptions) {
            Long contractId = subscription.subscription().getContractId();
            for (Part part : EarnedFeeCalculator.upTo(subscription.terms(), upTo)) {
                Booked before = booked.remove(new PartKey(contractId, part.type(), part.firstDay()));
                add(journals, new PartKey(contractId, part.type(), part.firstDay()), part.lastDay(), part.amount(), before);
            }
        }
        // Booked parts that are not earned: settled by an invoice, or the subscription ended before them.
        Map<Long, FeeCalculator.Terms> terms = new HashMap<>();
        subscriptions.forEach(s -> terms.put(s.subscription().getContractId(), s.terms()));
        booked.forEach((part, before) -> {
            if (!isInvoiced(terms.get(part.contractId()), part)) {
                add(journals, part, part.firstDay().minusDays(1), BigDecimal.ZERO, before);
            }
        });
        return journals;
    }

    private static boolean isInvoiced(FeeCalculator.Terms terms, PartKey part) {
        return part.type() == FeeType.ONE_OFF ? terms.oneOffCharged()
                : terms.chargedUntil() != null && !part.firstDay().isAfter(terms.chargedUntil());
    }

    private static void add(Map<JournalKey, List<Change>> journals, PartKey part, LocalDate lastDay, BigDecimal earned,
                            Booked before) {
        BigDecimal difference = before == null ? earned : earned.subtract(before.amount());
        if (difference.signum() == 0) {
            return;
        }
        // A correction belongs to the day of what it corrects.
        LocalDate day = before != null && before.lastDay().isAfter(lastDay) ? before.lastDay() : lastDay;
        journals.computeIfAbsent(new JournalKey(day, difference.signum() < 0), k -> new ArrayList<>())
                .add(new Change(part, lastDay, difference));
    }

    private void post(FinanceProfile account, JournalKey key, List<Change> changes) {
        Long accountId = account.getFinanceProfileId();
        LocalDateTime lastSecond = key.day().atTime(LocalTime.of(23, 59, 59));
        JournalEntryEntity journal = accountingService.postInTransaction(EarnedFeesAccountingEvent.builder()
                .billingAccountId(accountId)
                .number(earnedFees.countByFinanceProfileId(accountId) + 1)
                .companyCode(account.getCompanyCode())
                .currencyCode(account.getCurrencyCode())
                .monthlyFeeAmount(sum(changes, FeeType.MONTHLY))
                .oneOffFeeAmount(sum(changes, FeeType.ONE_OFF))
                .takenBack(key.takenBack())
                .postingDate(postingDateRule.dateFor(account.getCompanyCode(), lastSecond))
                .build());
        LocalDateTime now = postingDateRule.today();
        earnedFees.saveAllAndFlush(changes.stream().map(c -> new EarnedFeeEntity(c.part().contractId(), accountId,
                c.part().type(), c.part().firstDay(), c.lastDay(), c.amount(), journal.getPostingDate(), journal.getId(),
                now)).toList());
        log.info("Billing account {}: {} fee part(s) up to {} {}, journal {}", accountId, changes.size(), key.day(),
                key.takenBack() ? "taken back" : "earned", journal.getId());
    }

    /** Without the sign: a journal has only positive amounts, and its rule decides the side. */
    private static BigDecimal sum(List<Change> changes, FeeType type) {
        return changes.stream().filter(c -> c.part().type() == type).map(Change::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).abs();
    }
}
