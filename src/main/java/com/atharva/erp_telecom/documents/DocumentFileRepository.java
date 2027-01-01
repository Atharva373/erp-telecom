package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface DocumentFileRepository extends JpaRepository<DocumentFileEntity, Long> {

    Optional<DocumentFileEntity> findByKindAndNumber(DocumentKind kind, String number);

    /** Does nothing when someone else kept a file for this document first. */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            INSERT INTO document_file (kind, number, content, made_on) VALUES (:kind, :number, :content, now())
            ON CONFLICT (kind, number) DO NOTHING""")
    void keepFirst(String kind, String number, byte[] content);
}
