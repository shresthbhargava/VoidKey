package com.voidkey.backend.search;

import java.util.List;

/**
 * Finds a form's answers that contain some text.
 *
 * Two implementations, picked by voidkey.search.engine:
 *  - elasticsearch (default): the indexed copy in Elasticsearch, kept in sync by AnswerIndexer.
 *  - postgres: a direct query on the answers table, for hosting without an Elasticsearch
 *    cluster. Same results for the "contains this text" search the Responses tab uses.
 */
public interface AnswerSearch {

    List<AnswerDocument> search(Long formId, String query);
}
