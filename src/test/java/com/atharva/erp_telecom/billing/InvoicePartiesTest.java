package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.crm.persistence.repository.BusinessEntityRepository;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceParty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvoicePartiesTest {

    private static final BigDecimal SMALL = new BigDecimal("49999.99");
    private static final BigDecimal LARGE = new BigDecimal("50000.00");

    private final CompanyRepository companies = mock(CompanyRepository.class);
    private final BusinessEntityRepository customers = mock(BusinessEntityRepository.class);
    private final InvoiceParties parties = new InvoiceParties(companies, customers);
    private final CompanyEntity company = new CompanyEntity();
    private final BusinessEntity customer = new BusinessEntity();
    private final FinanceProfile account = new FinanceProfile();

    @BeforeEach
    void setUp() {
        company.setCompanyName("Photon");
        company.setDocumentPrefix("MH");
        company.setAddressLine1("1 Example Road");
        company.setCity("Mumbai");
        company.setPinCode("400001");
        company.setStateCode("27");
        company.setGstNumber("27AAAAA0000A1Z2");
        when(companies.findByCompanyCode("PHOTON_MH")).thenReturn(Optional.of(company));
        customer.setBusinessEntityId(7L);
        customer.setEntityType(BusinessEntityType.INDIVIDUAL);
        customer.setFirstName("Asha");
        customer.setLastName("Rao");
        when(customers.findById(7L)).thenReturn(Optional.of(customer));
        account.setBusinessEntity(customer);
    }

    @Test
    void theSellerWithItsWholeAddress() {
        assertThat(parties.seller("PHOTON_MH"))
                .isEqualTo(new InvoiceParty("Photon", "1 Example Road\nMumbai 400001", "27AAAAA0000A1Z2", "27"));
    }

    @Test
    void aCompanyThatIsNotReadySaysEverythingThatIsMissing() {
        company.setDocumentPrefix(null);
        company.setPinCode(" ");
        company.setGstNumber("29AAAAA0000A1ZY");   // right, but of another state
        assertThatThrownBy(() -> parties.seller("PHOTON_MH")).isInstanceOf(BillingRefusedException.class)
                .hasMessageContainingAll("PHOTON_MH", "documentPrefix", "pinCode", "gstNumber of its own state");
    }

    @Test
    void aConsumerNeedsAnAddressOnlyOnALargeInvoice() {
        assertThat(parties.customerToBill(account, SMALL)).isEqualTo(new InvoiceParty("Asha Rao", null, null, null));
        assertThatThrownBy(() -> parties.customerToBill(account, LARGE)).isInstanceOf(BillingRefusedException.class)
                .hasMessageContaining("Customer 7 needs an address");

        customer.setAddressLine1("12 Lake Road");
        customer.setAddressLine2("Pune");
        customer.setRegion("somewhere");   // from before slice 6
        assertThatThrownBy(() -> parties.customerToBill(account, LARGE)).isInstanceOf(BillingRefusedException.class);
        customer.setRegion("27");
        assertThat(parties.customerToBill(account, LARGE).address()).isEqualTo("12 Lake Road\nPune");
    }

    @Test
    void aRegisteredBusinessAlwaysNeedsOne() {
        account.setGstin("27AAAAA0000A1Z2");
        assertThatThrownBy(() -> parties.customerToBill(account, SMALL)).hasMessageContaining("registered business");
    }
}
