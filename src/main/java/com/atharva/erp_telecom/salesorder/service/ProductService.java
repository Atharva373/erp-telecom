package com.atharva.erp_telecom.salesorder.service;

import com.atharva.erp_telecom.salesorder.dto.ProductRequest;
import com.atharva.erp_telecom.salesorder.dto.ProductResponse;
import com.atharva.erp_telecom.salesorder.dto.ProductUpdateRequest;

import java.util.List;

// Using an interface instead of a class for loose coupling and having multiple implementations of the same service.
public interface ProductService {
    ProductResponse createProduct(ProductRequest product);
    List<ProductResponse> getAllProducts();
    ProductResponse getProductById(Long id);
    ProductResponse updateProduct(Long id, ProductUpdateRequest product);
}
