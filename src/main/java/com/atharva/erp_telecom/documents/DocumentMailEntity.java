package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** The mail of one invoice or credit note, and how far it has come. */
@Getter
@Setter
@Entity
@Table(
        name = "document_mail",
        uniqueConstraints = @UniqueConstraint(name = "uk_document_mail_number", columnNames = {"kind", "number"}),
        indexes = @Index(name = "ix_document_mail_due", columnList = "status, next_attempt_on")
)
public class DocumentMailEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private DocumentKind kind;

    @Column(nullable = false, updatable = false, length = 64)
    private String number;

    @Column(nullable = false, updatable = false)
    private Long financeProfileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MailStatus status;

    /** Goes up by one when someone sends the document again. An attempt that is repeated belongs to the same sending. */
    @Column(nullable = false)
    private int sending = 1;

    /** Attempts of this sending, counted before each one, so that a crash counts too. */
    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_on", nullable = false)
    private Instant nextAttemptOn;

    private String sentTo;

    private Instant sentOn;

    @Column(length = 500)
    private String lastError;

    @Column(nullable = false, updatable = false)
    private Instant createdOn;
}
