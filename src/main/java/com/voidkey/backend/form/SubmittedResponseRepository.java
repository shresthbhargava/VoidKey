package com.voidkey.backend.form;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SubmittedResponseRepository extends JpaRepository<SubmittedResponse, Long> {

    @Query("SELECT r FROM SubmittedResponse r LEFT JOIN FETCH r.answers WHERE r.form.id = :formId ORDER BY r.submittedAt DESC")
    List<SubmittedResponse> findByFormIdWithAnswers(@Param("formId") Long formId);

    @Query("SELECT COUNT(r) FROM SubmittedResponse r WHERE r.form.id = :formId")
    long countByFormId(@Param("formId") Long formId);

    /** One row per form that has responses: [formId, count]. Lets the dashboard list avoid one query per form. */
    @Query("SELECT r.form.id, COUNT(r) FROM SubmittedResponse r WHERE r.form.id IN :formIds GROUP BY r.form.id")
    List<Object[]> countByFormIds(@Param("formIds") Collection<Long> formIds);
}
