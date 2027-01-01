package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.invoicing.dto.ChargePlanResponse;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;

import java.util.Comparator;
import java.util.List;

public record ProductResponse(Long productId, String productCode, String productName, String productDescription,
                              String productCategory, String serviceCode, boolean active, List<ChargePlanResponse> chargePlans) {

    public static ProductResponse of(Product p) {
        return new ProductResponse(p.getProductId(), p.getProductCode(), p.getProductName(), p.getProductDescription(),
                p.getProductCategory(), p.getServiceCode(), p.isActive(), p.getChargePlans().stream()
                .sorted(Comparator.comparing(ChargePlan::getChargePlanId)).map(ChargePlanResponse::of).toList());
    }
}
