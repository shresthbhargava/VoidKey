package com.voidkey.backend.search;

/** Published when a form is deleted; handled only once that transaction commits. */
public record FormDeletedEvent(Long formId) {}
