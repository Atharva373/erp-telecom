package com.atharva.erp_telecom.crm.persistence.repository;

import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface BusinessEntityRepository extends JpaRepository<BusinessEntity,Long> {

    /** LOCATE instead of LIKE, so % and _ in the search text are ordinary characters. */
    @Query("""
        SELECT b FROM BusinessEntity b
        WHERE LOCATE(LOWER(:text), LOWER(CONCAT(COALESCE(b.firstName, ''), ' ', COALESCE(b.lastName, ''), ' ',
                                                COALESCE(b.legalName, ''), ' ', COALESCE(b.email, '')))) > 0
    """)
    Page<BusinessEntity> search(String text, Pageable page);
}
