package com.voidkey.backend.search;

import java.util.List;

/** Published inside the submission transaction; handled only once that transaction commits. */
public record AnswersSavedEvent(Long formId, List<AnswerDocument> documents) {}
