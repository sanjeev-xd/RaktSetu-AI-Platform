package com.raktsetu.repository;

import com.raktsetu.entity.BloodBankRequestAssignment;
import com.raktsetu.enums.BloodBankRequestAssignmentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JpaBloodBankRequestAssignmentRepository implements BloodBankRequestAssignmentRepository {
    private final EntityManager entityManager;

    public JpaBloodBankRequestAssignmentRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public BloodBankRequestAssignment insert(BloodBankRequestAssignment assignment) {
        entityManager.persist(assignment);
        entityManager.flush();
        return assignment;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BloodBankRequestAssignment> findAllByBloodBankProfile_IdOrderByCreatedAtDesc(UUID bankProfileId) {
        return entityManager.createQuery("select a from BloodBankRequestAssignment a "
                        + "join fetch a.bloodBankProfile join fetch a.bloodRequest "
                        + "where a.bloodBankProfile.id = :bankId order by a.createdAt desc, a.assignmentId",
                BloodBankRequestAssignment.class).setParameter("bankId", bankProfileId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BloodBankRequestAssignment> findAllByBloodRequest_IdOrderByCreatedAtAsc(UUID requestId) {
        return entityManager.createQuery("select a from BloodBankRequestAssignment a "
                        + "join fetch a.bloodBankProfile join fetch a.bloodRequest "
                        + "where a.bloodRequest.id = :requestId order by a.createdAt, a.assignmentId",
                BloodBankRequestAssignment.class).setParameter("requestId", requestId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findBankAccountIds(UUID requestId) {
        return entityManager.createQuery("select a.bloodBankProfile.user.id from BloodBankRequestAssignment a "
                        + "where a.bloodRequest.id = :requestId", UUID.class)
                .setParameter("requestId", requestId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BloodBankRequestAssignment> findByAssignmentIdAndBloodBankProfile_Id(UUID assignmentId,
                                                                                           UUID bankProfileId) {
        TypedQuery<BloodBankRequestAssignment> query = entityManager.createQuery(
                "select a from BloodBankRequestAssignment a join fetch a.bloodBankProfile "
                        + "join fetch a.bloodRequest where a.assignmentId = :assignmentId "
                        + "and a.bloodBankProfile.id = :bankId", BloodBankRequestAssignment.class);
        query.setParameter("assignmentId", assignmentId);
        query.setParameter("bankId", bankProfileId);
        return query.getResultList().stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AssignmentRequestReference> findReferenceForBank(UUID assignmentId, UUID bankProfileId) {
        List<Object[]> rows = entityManager.createQuery("select a.assignmentId, a.bloodRequest.id "
                        + "from BloodBankRequestAssignment a where a.assignmentId = :assignmentId "
                        + "and a.bloodBankProfile.id = :bankId", Object[].class)
                .setParameter("assignmentId", assignmentId).setParameter("bankId", bankProfileId).getResultList();
        return rows.stream().findFirst().map(row -> new AssignmentRequestReference((UUID) row[0], (UUID) row[1]));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByBloodRequest_IdAndBloodBankProfile_Id(UUID requestId, UUID bankProfileId) {
        return entityManager.createQuery("select count(a) from BloodBankRequestAssignment a "
                        + "where a.bloodRequest.id = :requestId and a.bloodBankProfile.id = :bankId", Long.class)
                .setParameter("requestId", requestId).setParameter("bankId", bankProfileId).getSingleResult() > 0;
    }

    @Override
    @Transactional
    public int transition(UUID assignmentId, UUID bankProfileId, BloodBankRequestAssignmentStatus fromStatus,
                          BloodBankRequestAssignmentStatus toStatus, Instant respondedAt, Instant closedAt,
                          Instant fulfilledAt, Instant updatedAt, long version) {
        return update(assignmentId, bankProfileId, fromStatus, toStatus, respondedAt, closedAt, fulfilledAt,
                updatedAt, version, true);
    }

    @Override
    @Transactional
    public int closeForCancellation(UUID assignmentId, BloodBankRequestAssignmentStatus fromStatus,
                                   BloodBankRequestAssignmentStatus toStatus, Instant respondedAt, Instant closedAt,
                                   Instant fulfilledAt, Instant updatedAt, long version) {
        return update(assignmentId, null, fromStatus, toStatus, respondedAt, closedAt, fulfilledAt,
                updatedAt, version, false);
    }

    private int update(UUID assignmentId, UUID bankProfileId, BloodBankRequestAssignmentStatus fromStatus,
                       BloodBankRequestAssignmentStatus toStatus, Instant respondedAt, Instant closedAt,
                       Instant fulfilledAt, Instant updatedAt, long version, boolean checkBank) {
        entityManager.flush();
        String jpql = "update BloodBankRequestAssignment a set a.status = :toStatus, "
                + "a.respondedAt = :respondedAt, a.closedAt = :closedAt, a.fulfilledAt = :fulfilledAt, "
                + "a.updatedAt = :updatedAt, a.version = a.version + 1 "
                + "where a.assignmentId = :assignmentId and a.status = :fromStatus and a.version = :version"
                + (checkBank ? " and a.bloodBankProfile.id = :bankId" : "");
        var query = entityManager.createQuery(jpql).setParameter("toStatus", toStatus)
                .setParameter("respondedAt", respondedAt).setParameter("closedAt", closedAt)
                .setParameter("fulfilledAt", fulfilledAt).setParameter("updatedAt", updatedAt)
                .setParameter("assignmentId", assignmentId).setParameter("fromStatus", fromStatus)
                .setParameter("version", version);
        if (checkBank) query.setParameter("bankId", bankProfileId);
        return query.executeUpdate();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByBloodRequest_Id(UUID requestId) {
        return entityManager.createQuery("select count(a) from BloodBankRequestAssignment a "
                + "where a.bloodRequest.id = :requestId", Long.class).setParameter("requestId", requestId).getSingleResult();
    }

    @Override
    @Transactional(readOnly = true)
    public long count() {
        return entityManager.createQuery("select count(a) from BloodBankRequestAssignment a", Long.class).getSingleResult();
    }
}
