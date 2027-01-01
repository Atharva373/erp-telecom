package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.persistence.config.ChartOfAccountEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.ChartOfAccountRepository;
import com.atharva.erp_telecom.crm.enums.IndianState;
import com.atharva.erp_telecom.crm.service.CustomerService;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import com.atharva.erp_telecom.utils.Gstin;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** A billing account is an AR finance profile (KDD-07). It says who pays, how often, and which GST applies. */
@Service
@RequiredArgsConstructor
public class BillingAccountService {

    public static final String RECEIVABLES_ACCOUNT = "1100";

    private final BillingAccountRepository accounts;
    private final CustomerService customers;
    private final CompanyRepository companies;
    private final ChartOfAccountRepository chartOfAccounts;
    private final AccountNumberGenerator numbers;

    @Transactional
    public FinanceProfile create(Long customerId, BillingAccountRequest request) {
        FinanceProfile account = new FinanceProfile();
        account.setBusinessEntity(customers.get(customerId));
        CompanyEntity company = companies.findByCompanyCode(request.companyCode())
                .orElseThrow(() -> new InvalidRequestException("Company " + request.companyCode() + " does not exist"));
        if (IndianState.fromCode(company.getStateCode()) == null) {
            // The bill run compares this code with the account's, so any other value would always give IGST.
            throw new InvalidRequestException("Company " + company.getCompanyCode() + " has no GST state code, so it cannot bill");
        }
        if (!company.getCurrencyCode().equals(request.currencyCode())) {
            throw new InvalidRequestException("currencyCode must be " + company.getCurrencyCode()
                    + ", the currency of company " + company.getCompanyCode());
        }
        account.setProfileType(FinanceProfileType.AR);
        account.setCompanyCode(company.getCompanyCode());
        account.setCurrencyCode(company.getCurrencyCode());
        account.setBillCycleDay(request.billCycleDay());
        account.setPaymentTermDays(request.paymentTermDays());
        setGst(account, request.stateCode(), request.gstin());
        account.setControlAccountId(chartOfAccounts.findByAccountCode(RECEIVABLES_ACCOUNT)
                .map(ChartOfAccountEntity::getId)
                .orElseThrow(() -> new IllegalStateException("Account " + RECEIVABLES_ACCOUNT + " is not in the chart of accounts")));
        account.setProfileCode(numbers.nextBillingAccount(company.getCompanyCode()));
        return accounts.save(account);
    }

    @Transactional
    public FinanceProfile update(Long id, BillingAccountUpdateRequest request) {
        FinanceProfile account = get(id);
        refuseChange("companyCode", account.getCompanyCode(), request.companyCode());
        refuseChange("currencyCode", account.getCurrencyCode(), request.currencyCode());
        refuseChange("billCycleDay", account.getBillCycleDay(), request.billCycleDay());
        if (request.paymentTermDays() != null) {
            account.setPaymentTermDays(request.paymentTermDays());
        }
        if (request.stateCode() != null || request.gstin() != null) {
            setGst(account, request.stateCode() == null ? account.getPlaceOfSupplyStateCode() : request.stateCode(),
                    request.gstin() == null ? account.getGstin() : request.gstin());
        }
        return accounts.saveAndFlush(account);   // flushed so the answer carries the new modifiedOn
    }

    public FinanceProfile get(Long id) {
        return accounts.findById(id)
                .filter(account -> account.getProfileType() == FinanceProfileType.AR)
                .orElseThrow(() -> new ResourceNotFoundException("Billing account " + id + " not found"));
    }

    public List<FinanceProfile> ofCustomer(Long customerId) {
        return accounts.findByBusinessEntityBusinessEntityIdAndProfileTypeOrderByFinanceProfileId(
                customers.get(customerId).getBusinessEntityId(), FinanceProfileType.AR);
    }

    /** The two are checked together: a GSTIN is registered in one state, and that state is the place of supply. */
    private static void setGst(FinanceProfile account, String stateCode, String gstin) {
        if (IndianState.fromCode(stateCode) == null) {
            throw new InvalidRequestException("stateCode " + stateCode + " is not a GST state code such as 27 for Maharashtra");
        }
        String number = gstin == null || gstin.isBlank() ? null : gstin.strip().toUpperCase(Locale.ROOT);
        if (number != null && !Gstin.isValid(number)) {
            throw new InvalidRequestException("gstin " + number + " is not valid: check its 15 characters");
        }
        if (number != null && !Gstin.stateCode(number).equals(stateCode)) {
            throw new InvalidRequestException("gstin " + number + " belongs to state " + Gstin.stateCode(number)
                    + ", but stateCode is " + stateCode);
        }
        account.setPlaceOfSupplyStateCode(stateCode);
        account.setGstin(number);
    }

    private static void refuseChange(String field, Object current, Object requested) {
        if (requested != null && !Objects.equals(current, requested)) {
            throw new InvalidRequestException(field + " cannot change. Open another billing account instead");
        }
    }
}
