package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A field that is left out keeps its value. active = false stops new sales; existing subscriptions go on.
 * Plans are not here: subscriptions use them, so changing one would change what existing customers pay.
 */
public record ProductUpdateRequest(
        @Size(max = 50) @Pattern(regexp = NOT_BLANK, message = BLANK) String productCode,
        @Size(max = 100) @Pattern(regexp = NOT_BLANK, message = BLANK) String productName,
        String productDescription,
        @Size(max = 50) @Pattern(regexp = NOT_BLANK, message = BLANK) String productCategory,
        @Pattern(regexp = Product.SERVICE_CODE, message = Product.SERVICE_CODE_MESSAGE) String serviceCode,
        Boolean active) {

    private static final String NOT_BLANK = "(?s).*\\S.*";
    private static final String BLANK = "must not be blank";
}
