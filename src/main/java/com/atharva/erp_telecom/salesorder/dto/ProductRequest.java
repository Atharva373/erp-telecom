package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.invoicing.dto.ChargePlanRequest;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** A new product with its plans. Exactly one plan is the default; ProductServiceImplementation checks that. */
public record ProductRequest(
        @NotBlank @Size(max = 50) String productCode,
        @NotBlank @Size(max = 100) String productName,
        String productDescription,
        @NotBlank @Size(max = 50) String productCategory,
        @Pattern(regexp = Product.SERVICE_CODE, message = Product.SERVICE_CODE_MESSAGE) String serviceCode,
        @NotEmpty List<@NotNull @Valid ChargePlanRequest> chargePlans) {
}
