package com.atharva.erp_telecom.accounting.engine.context;

import com.atharva.erp_telecom.accounting.enums.PostingStatus;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.math.BigDecimal;

/**
*   PostingContext is the runtime container that holds all information relevant to posting a specific accounting event.

    Think of it as:

    ✔ A context object
    ✔ A data carrier
    ✔ A snapshot of the business event
    ✔ A map of all variables needed by the Posting Rule Engine

    It is passed through:

    Rule resolver

    Expression evaluator

    Condition evaluator

    Journal entry builder
*/

@Getter
@ToString
@Builder
public class PostingContext {

    private final String sourceTransactionId;
    private final String sourceSystem;
    // Optional explicit key. When null, getIdempotencyKey() derives one from the source event.
    private final String idempotencyKey;
    private final String companyCode;
    private final AccountingEventType eventType;

    @Builder.Default
    private final LocalDateTime postingDate = LocalDateTime.now();
    private final String currencyCode;
    private final String financeProfileId;
    private final FinanceProfileType financeProfileType;
    private PostingStatus status;

    @Builder.Default
    private final Map<PostingVariableKey,Object> variables = new HashMap<>();

    public <T> T getVar(PostingVariableKey key,Class<T> clazz) {
        Object value = variables.get(key);
        if (value == null)
            return null;

        if (!clazz.isInstance(value)) {
            throw new IllegalStateException("Invalid type for key: " + key);
        }
        return clazz.cast(value);
    }

    public void putVar(PostingVariableKey key,Object value) {
        variables.put(key, value);
    }

    /**
     * The key that makes posting idempotent: one source event produces at most one journal.
     * Format: companyCode:eventType:sourceTransactionId, e.g. PHOTON_MH:AR_INVOICE:INV-1001.
     * An explicitly supplied key wins. Returns null when the parts are missing, which means
     * "not idempotency-protected" (e.g. the legacy revenue-recognition path).
     * Lombok does not generate a getter for this field because this method already exists.
     */
    public String getIdempotencyKey() {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            return idempotencyKey;
        }
        if (companyCode == null || eventType == null || sourceTransactionId == null) {
            return null;
        }
        return companyCode + ":" + eventType.name() + ":" + sourceTransactionId;
    }

    public void validate() {
        Objects.requireNonNull(sourceTransactionId,"sourceTransactionId cannot be null");
        Objects.requireNonNull(eventType,"eventType cannot be null");
        Objects.requireNonNull(companyCode,"companyCode cannot be null");
    }
}
