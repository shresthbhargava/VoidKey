package com.voidkey.backend.form;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface FormRepository extends JpaRepository<Form, Long> {

    List<Form> findByOwnerId(Long ownerId);

    @Query("SELECT f FROM Form f LEFT JOIN FETCH f.questions q WHERE f.id = :id ORDER BY q.orderIndex ASC")
    Optional<Form> findByIdWithQuestions(@Param("id") Long id);

    /**
     * Deletes the form row only. The database's ON DELETE CASCADE foreign keys then remove
     * its questions, responses, answers, agent decisions and agent weights in the same
     * statement, which is one round trip instead of loading every child into JPA first.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM Form f WHERE f.id = :id")
    int deleteFormById(@Param("id") Long id);
}