package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import com.atharva.erp_telecom.crm.enums.IndianState;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.crm.persistence.repository.BusinessEntityRepository;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceParty;
import com.atharva.erp_telecom.utils.Gstin;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The seller and the customer as GST law wants them on an invoice (CGST rule 46). */
@Component
@RequiredArgsConstructor
public class InvoiceParties {

    /** From this value on, an invoice to a consumer needs an address too. */
    private static final BigDecimal ADDRESS_NEEDED_FROM = new BigDecimal("50000");

    private final CompanyRepository companies;
    private final BusinessEntityRepository customers;

    /** As the company is today. Refuses one that is not ready to send tax invoices. */
    public InvoiceParty seller(String companyCode) {
        CompanyEntity company = company(companyCode);
        List<String> missing = new ArrayList<>();
        if (isBlank(company.getDocumentPrefix())) {
            missing.add("documentPrefix");
        }
        if (isBlank(company.getAddressLine1()) || isBlank(company.getCity()) || isBlank(company.getPinCode())) {
            missing.add("addressLine1, city and pinCode");
        }
        String gstin = company.getGstNumber();
        if (isBlank(gstin) || !Gstin.isValid(gstin) || !Gstin.stateCode(gstin).equals(company.getStateCode())) {
            missing.add("a valid gstNumber of its own state");
        }
        if (!missing.isEmpty()) {
            throw new BillingRefusedException("Company " + companyCode + " cannot bill yet. It needs " + String.join("; ", missing));
        }
        String city = company.getCity() + " " + company.getPinCode();
        return new InvoiceParty(company.getCompanyName(), lines(company.getAddressLine1(), company.getAddressLine2(), city), gstin,
                company.getStateCode());
    }

    /** Refuses a customer whose address the law wants on this invoice and who has none. */
    InvoiceParty customerToBill(FinanceProfile account, BigDecimal taxableValue) {
        InvoiceParty customer = customer(account);
        boolean registered = customer.gstin() != null;
        if ((registered || taxableValue.compareTo(ADDRESS_NEEDED_FROM) >= 0)
                && (customer.address() == null || customer.stateCode() == null)) {
            throw new BillingRefusedException("Customer " + account.getBusinessEntity().getBusinessEntityId()
                    + " needs an address and a stateCode, because the invoice is "
                    + (registered ? "to a registered business" : "for 50,000 or more"));
        }
        return customer;
    }

    /** As the customer is today. */
    public InvoiceParty customer(FinanceProfile account) {
        // The account often comes from a transaction that has ended, so its customer is only a reference.
        BusinessEntity customer = customers.findById(account.getBusinessEntity().getBusinessEntityId()).orElseThrow();
        String name = customer.getEntityType() == BusinessEntityType.ENTERPRISE ? customer.getLegalName()
                : Stream.of(customer.getFirstName(), customer.getLastName()).filter(Objects::nonNull)
                .collect(Collectors.joining(" "));
        // Customers from before slice 6 can hold any text here.
        boolean known = IndianState.fromCode(customer.getRegion()) != null;
        return new InvoiceParty(name, lines(customer.getAddressLine1(), customer.getAddressLine2()), account.getGstin(),
                known ? customer.getRegion() : null);
    }

    private CompanyEntity company(String companyCode) {
        return companies.findByCompanyCode(companyCode)
                .orElseThrow(() -> new IllegalStateException("Company " + companyCode + " does not exist"));
    }

    private static String lines(String... lines) {
        String address = Stream.of(lines).filter(s -> !isBlank(s)).map(String::strip).collect(Collectors.joining("\n"));
        return address.isEmpty() ? null : address;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
