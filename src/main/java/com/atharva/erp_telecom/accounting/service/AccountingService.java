package com.atharva.erp_telecom.accounting.service;


import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.atharva.erp_telecom.accounting.domain.event.AccountingEvent;
import com.atharva.erp_telecom.accounting.engine.PostingEngine;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.factory.PostingContextFactory;
import com.atharva.erp_telecom.accounting.engine.factory.PostingContextFactoryResolver;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;


@Slf4j
@Service
@RequiredArgsConstructor
@ToString
public class AccountingService {

    private final PostingContextFactoryResolver factoryResolver;
    private final PostingEngine postingEngine;
    private final JournalEntryRepository journalEntryRepository;

    /**
     * Posts an accounting event exactly once per idempotency key.
     *
     * Deliberately NOT @Transactional. PostingEngine.post() owns the transaction. If two
     * deliveries of the same event race, the loser's insert fails on the unique constraint,
     * its transaction rolls back, and only then do we catch the error here and read the
     * winner's journal in a fresh read. If a caller wraps this method in its own transaction,
     * that outer transaction is marked rollback-only by the failed insert, so the duplicate
     * path cannot recover. Callers must invoke this outside a transaction.
     */
    public PostingResult process(AccountingEvent event) {
        log.info(
                "Received accounting event type={}, sourceTxId={}",
                event.getEventType(),
                event.getSourceTransactionId()
        );
        PostingContext context = buildContext(event);
        String key = context.getIdempotencyKey();

        // Fast path: the normal replay case (retry, redelivery, double click).
        Optional<JournalEntryEntity> existing = journalEntryRepository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            log.info("Duplicate accounting event ignored, key={}, journalId={}", key, existing.get().getId());
            return duplicate(existing.get());
        }

        try {
            return PostingResult.posted(postingEngine.post(context));
        } catch (DataIntegrityViolationException e) {
            // Race: another delivery committed the same key between our check and our insert.
            // If a row with our key exists now, that was the cause. Otherwise the violation is
            // about something else (e.g. a NOT NULL column) and must not be swallowed.
            JournalEntryEntity winner = journalEntryRepository.findByIdempotencyKey(key)
                    .orElseThrow(() -> e);
            log.info("Concurrent duplicate accounting event, key={}, journalId={}", key, winner.getId());
            return duplicate(winner);
        }
    }


    /**
     * Posts inside the caller's transaction, for a journal that must be saved together with other changes or
     * not at all. Unlike process() it cannot recover from a duplicate: the failed insert rolls everything
     * back. So the caller has to make sure, with a lock, that it posts each event once.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryEntity postInTransaction(AccountingEvent event) {
        return postingEngine.post(buildContext(event));
    }

    /**
     * A reversed journal has no effect any more, so calling the event posted would leave it uncharged without
     * anyone noticing. Whoever charges again after a reversal has to use a new key.
     */
    private static PostingResult duplicate(JournalEntryEntity journal) {
        if (journal.isReversed()) {
            throw new IllegalStateException("Journal " + journal.getId() + " for key " + journal.getIdempotencyKey()
                    + " was reversed; posting again needs a new key");
        }
        return PostingResult.duplicate(journal);
    }

    public JournalEntryEntity simulate(AccountingEvent event) {
        return postingEngine.simulate(buildContext(event));
    }

    private PostingContext buildContext(AccountingEvent event) {
        PostingContextFactory factory = factoryResolver.resolve(event);
        PostingContext context = factory.createContext(event);
        context.validate();
        return context;
    }
}
