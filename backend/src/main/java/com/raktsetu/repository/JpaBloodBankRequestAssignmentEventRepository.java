package com.raktsetu.repository;

import com.raktsetu.entity.BloodBankRequestAssignmentEvent;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Repository
public class JpaBloodBankRequestAssignmentEventRepository implements BloodBankRequestAssignmentEventRepository {
    private final EntityManager entityManager;

    public JpaBloodBankRequestAssignmentEventRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public BloodBankRequestAssignmentEvent insert(BloodBankRequestAssignmentEvent event) {
        entityManager.persist(event);
        entityManager.flush();
        return event;
    }

    @Override
    @Transactional(readOnly = true)
    public long countByAssignment_AssignmentId(UUID assignmentId) {
        return entityManager.createQuery("select count(e) from BloodBankRequestAssignmentEvent e "
                + "where e.assignment.assignmentId = :assignmentId", Long.class)
                .setParameter("assignmentId", assignmentId).getSingleResult();
    }

    @Override
    @Transactional(readOnly = true)
    public long count() {
        return entityManager.createQuery("select count(e) from BloodBankRequestAssignmentEvent e", Long.class)
                .getSingleResult();
    }
}
