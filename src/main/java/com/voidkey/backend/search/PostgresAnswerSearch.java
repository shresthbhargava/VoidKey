package com.voidkey.backend.search;

import com.voidkey.backend.form.Answer;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Case-insensitive "contains" search straight on the answers table. Used when the app is
 * hosted without Elasticsearch (voidkey.search.engine=postgres).
 */
@Component
@ConditionalOnProperty(name = "voidkey.search.engine", havingValue = "postgres")
public class PostgresAnswerSearch implements AnswerSearch {

    private static final int MAX_RESULTS = 200;

    private final EntityManager entityManager;

    public PostgresAnswerSearch(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnswerDocument> search(Long formId, String query) {
        String text = query == null ? "" : query.trim();
        if (text.isEmpty()) {
            return List.of();
        }
        // Escape LIKE wildcards so a search for "50%" means the text "50%", not "50 then anything".
        String pattern = "%" + text.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_") + "%";

        List<Answer> answers = entityManager.createQuery("""
                        SELECT a FROM Answer a
                        JOIN FETCH a.question q
                        JOIN a.response r
                        WHERE r.form.id = :formId
                          AND LOWER(a.value) LIKE :pattern ESCAPE '\\'
                        ORDER BY a.id DESC
                        """, Answer.class)
                .setParameter("formId", formId)
                .setParameter("pattern", pattern)
                .setMaxResults(MAX_RESULTS)
                .getResultList();

        return answers.stream()
                .map(a -> new AnswerDocument(
                        String.valueOf(a.getId()),
                        formId,
                        a.getQuestion().getId(),
                        a.getQuestion().getLabel(),
                        a.getValue()))
                .toList();
    }
}
