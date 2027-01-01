package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** The PDF of an invoice or credit note. Written once and never changed. */
@Getter
@Setter
@Entity
@Table(
        name = "document_file",
        uniqueConstraints = @UniqueConstraint(name = "uk_document_file_number", columnNames = {"kind", "number"})
)
public class DocumentFileEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private DocumentKind kind;

    @Column(nullable = false, updatable = false, length = 64)
    private String number;

    @Column(nullable = false, updatable = false)
    private byte[] content;

    @Column(nullable = false, updatable = false)
    private Instant madeOn;
}
