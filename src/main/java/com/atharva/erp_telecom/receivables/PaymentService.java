package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.accounting.domain.event.PaymentAccountingEvent;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.billing.BillingAccountRepository;
import com.atharva.erp_telecom.billing.InvoiceNumberGenerator;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Records money that customers pay. The payment and its journal are saved together or not at all. */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository payments;
    private final BillingAccountRepository billingAccounts;
    private final InvoiceNumberGenerator numbers;
    private final AccountingService accountingService;
    private final PostingDateRule postingDateRule;
    private final Clock ledgerClock;

    /** @param created false when the same payment had been recorded before */
    public record Recorded(PaymentEntity payment, boolean created) {
    }

    /**
     * Safe to send twice: a payment is recognised by its method and reference, and the second call returns the
     * first payment. The lock on the billing account makes two calls at the same moment wait for each other.
     */
    @Transactional
    public Recorded record(Long billingAccountId, PaymentRequest request, String by) {
        FinanceProfile account = billingAccounts.findByIdForUpdate(billingAccountId)
                .filter(a -> a.getProfileType() == FinanceProfileType.AR)
                .orElseThrow(() -> new ResourceNotFoundException("Billing account " + billingAccountId + " not found"));
        LocalDate today = LocalDate.now(ledgerClock);
        LocalDate receivedOn = Objects.requireNonNullElse(request.receivedOn(), today);
        if (receivedOn.isAfter(today)) {
            throw new InvalidRequestException("receivedOn " + receivedOn + " is in the future; today is " + today);
        }
        String reference = request.reference().strip().toUpperCase(Locale.ROOT);
        String activeReference = request.method() + ":" + reference;
        Optional<PaymentEntity> earlier = payments.findByActiveReference(activeReference);
        if (earlier.isPresent()) {
            return new Recorded(same(earlier.get(), billingAccountId, request), false);
        }

        PaymentEntity payment = new PaymentEntity();
        payment.setPaymentNumber(numbers.nextPayment(account.getCompanyCode()));
        payment.setFinanceProfileId(billingAccountId);
        payment.setCompanyCode(account.getCompanyCode());
        payment.setCurrencyCode(account.getCurrencyCode());
        payment.setAmount(request.amount().setScale(2));
        payment.setMethod(request.method());
        payment.setReference(reference);
        payment.setActiveReference(activeReference);
        payment.setReceivedOn(receivedOn);
        payment.setNote(request.note());
        payment.setCreatedOn(LocalDateTime.now(ledgerClock));
        payment.setCreatedBy(by);
        JournalEntryEntity journal = post(payment);
        payment.setPostingDate(journal.getPostingDate());
        payment.setJournalEntryId(journal.getId());
        try {
            payments.saveAndFlush(payment);
        } catch (DataIntegrityViolationException e) {
            // Only possible for another billing account, because this one is locked. Everything rolls back.
            throw new ConflictException(activeReference + " was just recorded for another billing account");
        }
        log.info("Payment {} of {} for billing account {} recorded by {}", payment.getPaymentNumber(),
                payment.getAmount(), billingAccountId, by);
        return new Recorded(payment, true);
    }

    @Transactional(readOnly = true)
    public PaymentEntity get(String paymentNumber) {
        return payments.findByPaymentNumber(paymentNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Payment " + paymentNumber + " not found"));
    }

    /** The day is not compared when the request leaves it out: a retry after midnight is still the same payment. */
    private static PaymentEntity same(PaymentEntity earlier, Long billingAccountId, PaymentRequest request) {
        if (!earlier.getFinanceProfileId().equals(billingAccountId)
                || earlier.getAmount().compareTo(request.amount()) != 0
                || request.receivedOn() != null && !request.receivedOn().equals(earlier.getReceivedOn())) {
            throw new ConflictException(earlier.getActiveReference() + " is already payment " + earlier.getPaymentNumber()
                    + " of " + earlier.getAmount() + " received on " + earlier.getReceivedOn() + " for billing account "
                    + earlier.getFinanceProfileId());
        }
        return earlier;
    }

    private JournalEntryEntity post(PaymentEntity payment) {
        try {
            return accountingService.postInTransaction(PaymentAccountingEvent.builder()
                    .paymentNumber(payment.getPaymentNumber())
                    .companyCode(payment.getCompanyCode())
                    .currencyCode(payment.getCurrencyCode())
                    .financeProfileId(String.valueOf(payment.getFinanceProfileId()))
                    .amount(payment.getAmount())
                    .postingDate(postingDateRule.dateFor(payment.getCompanyCode(), payment.getReceivedOn().atStartOfDay()))
                    .build());
        } catch (IllegalPostingRuleException e) {
            throw new ConflictException("The payment cannot be posted: " + e.getMessage());
        }
    }
}
