package com.atharva.erp_telecom.accounting.engine;

import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostingContextIdempotencyKeyTest {

    private static PostingContext.PostingContextBuilder invoice() {
        return PostingContext.builder()
                .companyCode("PHOTON_MH")
                .eventType(AccountingEventType.AR_INVOICE)
                .sourceTransactionId("INV-1001");
    }

    @Test
    void derivesKeyFromCompanyEventTypeAndSourceId() {
        assertThat(invoice().build().getIdempotencyKey())
                .isEqualTo("PHOTON_MH:AR_INVOICE:INV-1001");
    }

    @Test
    void sameSourceIdWithDifferentEventType_getsDifferentKey() {
        PostingContext issued = invoice().build();
        PostingContext cancelled = invoice().eventType(AccountingEventType.INVOICE_CANCELLED).build();

        assertThat(issued.getIdempotencyKey()).isNotEqualTo(cancelled.getIdempotencyKey());
    }

    @Test
    void sameSourceIdInDifferentCompany_getsDifferentKey() {
        PostingContext mh = invoice().build();
        PostingContext ka = invoice().companyCode("PHOTON_KA").build();

        assertThat(mh.getIdempotencyKey()).isNotEqualTo(ka.getIdempotencyKey());
    }

    @Test
    void explicitKeyWinsOverDerivedKey() {
        assertThat(invoice().idempotencyKey("billing-msg-42").build().getIdempotencyKey())
                .isEqualTo("billing-msg-42");
    }

    @Test
    void missingParts_giveNullKey() {
        assertThat(PostingContext.builder().build().getIdempotencyKey()).isNull();
    }

    @Test
    void validate_rejectsMissingCompanyCode() {
        PostingContext ctx = invoice().companyCode(null).build();

        assertThatThrownBy(ctx::validate)
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("companyCode");
    }
}
