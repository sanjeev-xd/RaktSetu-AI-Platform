package com.raktsetu.repository;

import com.raktsetu.entity.AiBloodRequestDemandSnapshot;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Uses persist rather than merge so an existing request ID cannot be silently reused. */
@Repository
public class JpaAiBloodRequestDemandSnapshotRepository implements AiBloodRequestDemandSnapshotRepository {
    private final EntityManager entityManager;

    public JpaAiBloodRequestDemandSnapshotRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public AiBloodRequestDemandSnapshot insert(AiBloodRequestDemandSnapshot snapshot) {
        entityManager.persist(snapshot);
        entityManager.flush();
        return snapshot;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AiBloodRequestDemandSnapshot> findById(UUID requestId) {
        return Optional.ofNullable(entityManager.find(AiBloodRequestDemandSnapshot.class, requestId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<SnapshotDemandFact> findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(
            Instant startInclusive, Instant endExclusive) {
        TypedQuery<Object[]> query = entityManager.createQuery(
                "select snapshot.originalCreatedAt, snapshot.originalBloodGroup, "
                        + "snapshot.originalComponent, snapshot.originalUnits, snapshot.originalCityKey, request.status "
                        + "from AiBloodRequestDemandSnapshot snapshot, BloodRequest request "
                        + "where request.id = snapshot.requestId "
                        + "and snapshot.originalCreatedAt >= :startInclusive "
                        + "and snapshot.originalCreatedAt < :endExclusive",
                Object[].class);
        query.setParameter("startInclusive", startInclusive);
        query.setParameter("endExclusive", endExclusive);
        return query.getResultList().stream()
                .map(row -> new SnapshotDemandFact(
                        (Instant) row[0],
                        (BloodGroup) row[1],
                        (BloodRequestComponent) row[2],
                        (Integer) row[3],
                        (String) row[4],
                        (BloodRequestStatus) row[5]))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long count() {
        return entityManager.createQuery(
                "select count(snapshot) from AiBloodRequestDemandSnapshot snapshot", Long.class)
                .getSingleResult();
    }
}
