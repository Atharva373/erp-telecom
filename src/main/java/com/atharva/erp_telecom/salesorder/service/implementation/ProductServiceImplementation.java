package com.atharva.erp_telecom.salesorder.service.implementation;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.invoicing.dto.ChargePlanRequest;
import com.atharva.erp_telecom.salesorder.enums.PlanType;
import com.atharva.erp_telecom.salesorder.dto.ProductRequest;
import com.atharva.erp_telecom.salesorder.dto.ProductResponse;
import com.atharva.erp_telecom.salesorder.dto.ProductUpdateRequest;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import com.atharva.erp_telecom.exception.custom_exceptions.ChargePlanNotFoundException;
import com.atharva.erp_telecom.exception.custom_exceptions.ProductNotFoundException;
import com.atharva.erp_telecom.salesorder.persistence.repository.ProductRepository;
import com.atharva.erp_telecom.salesorder.service.ProductService;
import com.atharva.erp_telecom.utils.CrudUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

@Service("web_implementation")
public class ProductServiceImplementation implements ProductService {

    private final ProductRepository productRepository;

    private final CompanyRepository companyRepository;

    @Autowired
    public ProductServiceImplementation(ProductRepository productRepository, CompanyRepository companyRepository){
        this.productRepository = productRepository;
        this.companyRepository = companyRepository;
    }

    @Override
    @Transactional
    public ProductResponse createProduct(ProductRequest request) {
        if (request.chargePlans().stream().filter(ChargePlanRequest::defaultPlan).count() != 1) {
            throw new InvalidRequestException("Exactly one charge plan must have defaultPlan = true");
        }
        Product product = new Product();
        product.setProductCode(request.productCode().strip());
        product.setProductName(request.productName().strip());
        product.setProductDescription(request.productDescription());
        product.setProductCategory(request.productCategory().strip());
        for (ChargePlanRequest plan : request.chargePlans()) {
            product.getChargePlans().add(newPlan(product, plan));
        }
        return save(product);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductResponse> getAllProducts() {
        return productRepository.findAllByOrderByProductId().stream().map(ProductResponse::of).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ProductResponse getProductById(Long id) {
        return ProductResponse.of(find(id));
    }

    @Override
    @Transactional
    public ProductResponse updateProduct(Long id, ProductUpdateRequest request) {
        Product product = find(id);
        CrudUtils.updateIfNotNull(product::setProductCode, strip(request.productCode()));
        CrudUtils.updateIfNotNull(product::setProductName, strip(request.productName()));
        CrudUtils.updateIfNotNull(product::setProductDescription, request.productDescription());
        CrudUtils.updateIfNotNull(product::setProductCategory, strip(request.productCategory()));
        CrudUtils.updateIfNotNull(product::setActive, request.active());
        return save(product);
    }

    // ------------------
    // Helper Methods
    // ------------------

    public BigDecimal getDisplayOnlyProductPrice(Product product) {
         ChargePlan defaultChargePlan = product.getChargePlans().stream()
                .filter(ChargePlan::isDefault)
                .findFirst()
                 .orElseThrow(() -> new ChargePlanNotFoundException("Default ChargePlan not found"));

        BigDecimal recurring = defaultChargePlan.getRecurringCharge() != null
                ? defaultChargePlan.getRecurringCharge()
                : BigDecimal.ZERO;

        BigDecimal oneOff = defaultChargePlan.getOneOffCharge() != null
                ? defaultChargePlan.getOneOffCharge()
                : BigDecimal.ZERO;

        return recurring.add(oneOff).setScale(2, RoundingMode.HALF_UP);
    }

    private Product find(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException("Product Not found for Id: " + id));
    }

    private ProductResponse save(Product product) {
        try {
            return ProductResponse.of(productRepository.saveAndFlush(product));
        } catch (DataIntegrityViolationException e) {
            // The product code is the only unique value; the request checks everything else.
            throw new ConflictException("Product code " + product.getProductCode() + " is already used");
        }
    }

    private ChargePlan newPlan(Product product, ChargePlanRequest request) {
        if (request.planType() == PlanType.PREPAID) {
            // Nothing keeps a prepaid balance yet, so the usage would be invoiced as if it were postpaid.
            throw new InvalidRequestException("PREPAID plans are not supported yet");
        }
        if (!companyRepository.existsByCurrencyCode(request.currency())) {
            throw new InvalidRequestException("No company bills in currency " + request.currency());
        }
        ChargePlan plan = new ChargePlan();
        plan.setProduct(product);
        plan.setPlanType(request.planType());
        plan.setRecurringCharge(Objects.requireNonNullElse(request.recurringCharge(), BigDecimal.ZERO));
        plan.setOneOffCharge(Objects.requireNonNullElse(request.oneOffCharge(), BigDecimal.ZERO));
        plan.setBillingCycle(request.billingCycle());
        plan.setValidityDays(request.validityDays());
        plan.setCurrency(request.currency());
        plan.setDefault(request.defaultPlan());
        return plan;
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }
}
