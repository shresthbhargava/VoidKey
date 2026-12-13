package com.voidkey.backend.it;

import com.voidkey.backend.search.AnswerSearchRepository;
import org.springframework.boot.test.mock.mockito.MockBean;

/**
 * Same as AbstractIntegrationTest, but Elasticsearch is replaced by a Mockito mock.
 * Lets tests make indexing fail on demand and check exactly when it is called, without
 * paying for an Elasticsearch container. Every subclass declares the same mock, so they
 * all share one cached Spring context.
 */
public abstract class MockedSearchIntegrationTest extends AbstractIntegrationTest {

    @MockBean
    protected AnswerSearchRepository answerSearchRepository;
}
