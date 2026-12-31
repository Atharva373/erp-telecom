package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.persistence.config.PostingRuleEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingRuleRepository;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceItemRepository;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceItemRepository.ChargedFee;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.invoicing.enums.BillingCycle;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.salesorder.persistence.repository.ContractRepository;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Finds the plan fees of a billing account that are not on an invoice yet. */
@Service
@RequiredArgsConstructor
public class FeeService {

    private final ContractRepository contracts;
    private final InvoiceItemRepository invoiceLines;
    private final PostingRuleRepository postingRules;

    /** What decides the fees of one subscription. */
    record SubscriptionTerms(Contract subscription, FeeCalculator.Terms terms) {
    }

    /**
     * The fees that are due at the end of this cycle and not on any invoice yet, by subscription. Runs in the
     * transaction that saves the invoice: it locks the subscriptions, so that none can end in between.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<InvoiceFee> due(FinanceProfile account, LocalDate cycleEnd) {
        List<InvoiceFee> due = new ArrayList<>();
        for (SubscriptionTerms subscription : terms(account, cycleEnd)) {
            FeeCalculator.due(subscription.terms(), cycleEnd)
                    .forEach(fee -> due.add(new InvoiceFee(subscription.subscription(), fee)));
        }
        if (!due.isEmpty()) {
            requireRuleWithoutFees(account.getCompanyCode(), cycleEnd);
        }
        return due;
    }

    /** The subscriptions of a billing account that started by this day, locked, with what their invoices have so far. */
    @Transactional(propagation = Propagation.MANDATORY)
    List<SubscriptionTerms> terms(FinanceProfile account, LocalDate day) {
        List<Contract> subscriptions = contracts.findStartedForShare(account.getFinanceProfileId(), day);
        if (subscriptions.isEmpty()) {
            return List.of();
        }
        Map<Long, Map<FeeType, LocalDate>> charged = invoiceLines
                .findChargedFees(subscriptions.stream().map(Contract::getContractId).toList()).stream()
                .collect(Collectors.groupingBy(ChargedFee::contractId,
                        Collectors.toMap(ChargedFee::feeType, ChargedFee::lastDay)));
        List<SubscriptionTerms> found = new ArrayList<>();
        for (Contract subscription : subscriptions) {
            ChargePlan plan = subscription.getChargePlan();
            if (plan == null) {
                continue;
            }
            Map<FeeType, LocalDate> before = charged.getOrDefault(subscription.getContractId(), Map.of());
            FeeCalculator.Terms terms = new FeeCalculator.Terms(account.getBillCycleDay(),
                    subscription.getContractStartDate(), subscription.getContractEndDate(), plan.getRecurringCharge(),
                    plan.getOneOffCharge(), before.get(FeeType.MONTHLY), before.containsKey(FeeType.ONE_OFF));
            if (!FeeCalculator.due(terms, day).isEmpty()) {
                requireBillable(plan, account);
            }
            found.add(new SubscriptionTerms(subscription, terms));
        }
        return found;
    }

    /** New plans are checked when the product is made; this is for plans from before slice 7. */
    private static void requireBillable(ChargePlan plan, FinanceProfile account) {
        if (plan.getRecurringCharge() != null && plan.getRecurringCharge().signum() > 0
                && plan.getBillingCycle() != BillingCycle.MONTHLY) {
            throw new IllegalStateException("Charge plan " + plan.getChargePlanId() + " has a fee per "
                    + plan.getBillingCycle() + " cycle; only MONTHLY can be billed");
        }
        if (!plan.getCurrency().equals(account.getCurrencyCode())) {
            throw new IllegalStateException("Charge plan " + plan.getChargePlanId() + " is in " + plan.getCurrency()
                    + ", the billing account in " + account.getCurrencyCode());
        }
    }

    /** Before slice 10 the invoice made fees revenue. EarnedFeeService did that already, so they would count twice. */
    private void requireRuleWithoutFees(String companyCode, LocalDate postingDate) {
        PostingRuleEntity rule = postingRules
                .findActiveRuleForCompany(AccountingEventType.INVOICE_GENERATED, companyCode, postingDate)
                .or(() -> postingRules.findActiveGlobalRule(AccountingEventType.INVOICE_GENERATED, postingDate))
                .orElseThrow(() -> new IllegalStateException("No posting rule for INVOICE_GENERATED"));
        if (rule.getLines().stream().anyMatch(line -> line.getAmountExpression().contains("_FEE_AMOUNT"))) {
            throw new IllegalStateException("Posting rule " + rule.getPostingRuleCode() + " books fees as revenue, so "
                    + "invoices with fees cannot be posted. Run docs/demo/slice10-upgrade.sql");
        }
    }
}
