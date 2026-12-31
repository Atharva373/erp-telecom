package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;

/**
 * Outcome of posting one accounting event.
 *
 * @param journal   the journal for this event: newly created, or the one that already existed
 * @param duplicate true when the event had already been posted and nothing new was written
 */
public record PostingResult(JournalEntryEntity journal, boolean duplicate) {

    public static PostingResult posted(JournalEntryEntity journal) {
        return new PostingResult(journal, false);
    }

    public static PostingResult duplicate(JournalEntryEntity journal) {
        return new PostingResult(journal, true);
    }
}
