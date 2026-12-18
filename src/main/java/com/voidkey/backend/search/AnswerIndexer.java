package com.voidkey.backend.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Copies committed answers into Elasticsearch.
 *
 * AFTER_COMMIT gives both guarantees the old in-transaction write broke:
 *  - an Elasticsearch failure can no longer roll back the Postgres save (the commit
 *    has already happened), and
 *  - a rolled-back submission is never indexed, so search has no orphan documents.
 *
 * What it does NOT guarantee: if indexing fails here (or the process dies between
 * commit and this call), that answer is missing from search until it's reindexed.
 * Closing that gap durably needs a transactional outbox table plus a retrying worker.
 */
@Component
// Only needed when search reads from Elasticsearch; the postgres engine queries answers directly.
@ConditionalOnProperty(name = "voidkey.search.engine", havingValue = "elasticsearch", matchIfMissing = true)
public class AnswerIndexer {

    private static final Logger log = LoggerFactory.getLogger(AnswerIndexer.class);

    private final AnswerSearchRepository answerSearchRepository;

    public AnswerIndexer(AnswerSearchRepository answerSearchRepository) {
        this.answerSearchRepository = answerSearchRepository;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAnswersSaved(AnswersSavedEvent event) {
        if (event.documents().isEmpty()) {
            return;
        }
        try {
            answerSearchRepository.saveAll(event.documents());
        } catch (RuntimeException e) {
            // Swallowed on purpose: the submission is committed and the respondent must
            // get a success response. Exceptions thrown from an after-commit listener
            // would otherwise propagate to the caller and turn a saved submission into a 500.
            log.error("Search indexing failed for {} answer(s) of form {}; they are saved in Postgres but not searchable",
                    event.documents().size(), event.formId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFormDeleted(FormDeletedEvent event) {
        try {
            answerSearchRepository.deleteByFormId(event.formId());
        } catch (RuntimeException e) {
            // The form is already gone from Postgres. Leftover documents can't be reached:
            // search goes through the form, which now returns 404, and form ids are never reused.
            log.warn("Could not remove search documents of deleted form {}", event.formId(), e);
        }
    }
}
