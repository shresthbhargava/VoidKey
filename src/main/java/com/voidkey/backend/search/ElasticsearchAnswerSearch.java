package com.voidkey.backend.search;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(name = "voidkey.search.engine", havingValue = "elasticsearch", matchIfMissing = true)
public class ElasticsearchAnswerSearch implements AnswerSearch {

    private final AnswerSearchRepository answerSearchRepository;

    public ElasticsearchAnswerSearch(AnswerSearchRepository answerSearchRepository) {
        this.answerSearchRepository = answerSearchRepository;
    }

    @Override
    public List<AnswerDocument> search(Long formId, String query) {
        return answerSearchRepository.findByFormIdAndValueContaining(formId, query);
    }
}
