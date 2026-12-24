package com.atharva.erp_telecom.salesorder.persistence.repository;


import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ProductRepository extends JpaRepository<Product,Long> {
    /** With the plans, in one query. */
    @EntityGraph(attributePaths = "chargePlans")
    List<Product> findAllByOrderByProductId();

    @EntityGraph(attributePaths = "chargePlans")
    List<Product> findByProductIdIn(Collection<Long> productIds);
}
