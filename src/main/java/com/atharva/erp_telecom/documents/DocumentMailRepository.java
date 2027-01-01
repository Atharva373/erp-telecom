package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface DocumentMailRepository extends JpaRepository<DocumentMailEntity, Long> {

    Optional<DocumentMailEntity> findByKindAndNumber(DocumentKind kind, String number);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from DocumentMailEntity m where m.kind = :kind and m.number = :number")
    Optional<DocumentMailEntity> findForUpdate(DocumentKind kind, String number);

    /** Does nothing when the document has a row already: a bill run may post an invoice again after a crash. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO document_mail (kind, number, finance_profile_id, status, sending, attempts, next_attempt_on, created_on)
            VALUES (:kind, :number, :financeProfileId, :status, 1, 0, :now, :now)
            ON CONFLICT (kind, number) DO NOTHING""")
    void addOnce(String kind, String number, Long financeProfileId, String status, Instant now);

    /** The next row that is due. SKIP LOCKED: two apps at once take different rows and do not wait for each other. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM document_mail WHERE status = 'WAITING' AND next_attempt_on <= :now AND attempts < :maxAttempts
            ORDER BY next_attempt_on, id LIMIT 1 FOR UPDATE SKIP LOCKED""")
    Optional<DocumentMailEntity> findDue(Instant now, int maxAttempts);

    @Modifying
    @Query("""
            update DocumentMailEntity m set m.status = 'FAILED', m.lastError = 'The last attempt did not finish'
            where m.status = 'WAITING' and m.nextAttemptOn <= :now and m.attempts >= :maxAttempts""")
    int giveUpUnfinished(Instant now, int maxAttempts);

    /** Only for this sending: someone may have asked for a new one in the meantime. */
    @Modifying
    @Query("""
            update DocumentMailEntity m set m.status = 'SENT', m.sentTo = :to, m.sentOn = :now, m.lastError = null
            where m.id = :id and m.sending = :sending""")
    void sent(Long id, int sending, String to, Instant now);

    /** Only for this attempt: when it took too long, another one may be on its way. */
    @Modifying
    @Query("""
            update DocumentMailEntity m set m.status = :status, m.lastError = :error, m.nextAttemptOn = :next
            where m.id = :id and m.sending = :sending and m.attempts = :attempt and m.status = 'WAITING'""")
    void notSent(Long id, int sending, int attempt, MailStatus status, String error, Instant next);
}
