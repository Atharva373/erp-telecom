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

/** Finds the plan fees that belong on the next invoice of a billing account. */
@Service
@RequiredArgsConstructor
public class FeeService {

    private final ContractRepository contracts;
    private final InvoiceItemRepository invoiceLines;
    private final PostingRuleRepository postingRules;

    /**
     * The fees that are due at the end of this cycle and not on any invoice yet, by subscription. Runs in the
     * transaction that saves the invoice: it locks the subscriptions, so that none can end in between.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<InvoiceFee> due(FinanceProfile account, LocalDate cycleEnd) {
        List<Contract> subscriptions = contracts.findStartedForShare(account.getFinanceProfileId(), cycleEnd);
        if (subscriptions.isEmpty()) {
            return List.of();
        }
        Map<Long, Map<FeeType, LocalDate>> charged = invoiceLines
                .findChargedFees(subscriptions.stream().map(Contract::getContractId).toList()).stream()
                .collect(Collectors.groupingBy(ChargedFee::contractId,
                        Collectors.toMap(ChargedFee::feeType, ChargedFee::lastDay)));

        List<InvoiceFee> due = new ArrayList<>();
        for (Contract subscription : subscriptions) {
            ChargePlan plan = subscription.getChargePlan();
            if (plan == null) {
                continue;
            }
            Map<FeeType, LocalDate> before = charged.getOrDefault(subscription.getContractId(), Map.of());
            List<Fee> fees = FeeCalculator.due(new FeeCalculator.Terms(account.getBillCycleDay(),
                    subscription.getContractStartDate(), subscription.getContractEndDate(), plan.getRecurringCharge(),
                    plan.getOneOffCharge(), before.get(FeeType.MONTHLY), before.containsKey(FeeType.ONE_OFF)), cycleEnd);
            if (!fees.isEmpty()) {
                requireBillable(plan, account);
            }
            fees.forEach(fee -> due.add(new InvoiceFee(subscription, fee)));
        }
        if (!due.isEmpty()) {
            requireRuleWithFees(account.getCompanyCode(), cycleEnd);
        }
        return due;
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

    /** The rule from before slice 7 would post without an error, but with the fees on 1150 Unbilled Receivables. */
    private void requireRuleWithFees(String companyCode, LocalDate postingDate) {
        PostingRuleEntity rule = postingRules
                .findActiveRuleForCompany(AccountingEventType.INVOICE_GENERATED, companyCode, postingDate)
                .or(() -> postingRules.findActiveGlobalRule(AccountingEventType.INVOICE_GENERATED, postingDate))
                .orElseThrow(() -> new IllegalStateException("No posting rule for INVOICE_GENERATED"));
        for (String part : List.of("#USAGE_AMOUNT", "#MONTHLY_FEE_AMOUNT", "#ONE_OFF_FEE_AMOUNT")) {
            if (rule.getLines().stream().noneMatch(line -> line.getAmountExpression().contains(part))) {
                throw new IllegalStateException("Posting rule " + rule.getPostingRuleCode() + " has no line for " + part
                        + ", so invoices with fees cannot be posted. Run docs/demo/slice7-upgrade.sql");
            }
        }
    }
}
