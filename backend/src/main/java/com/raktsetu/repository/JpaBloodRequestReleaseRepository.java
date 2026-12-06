package com.raktsetu.repository;

import com.raktsetu.entity.BloodRequestRelease;
import com.raktsetu.entity.BloodRequestReleaseLine;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
public class JpaBloodRequestReleaseRepository implements BloodRequestReleaseRepository {
    private final EntityManager entityManager;

    public JpaBloodRequestReleaseRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public BloodRequestRelease insert(BloodRequestRelease release) {
        entityManager.persist(release);
        entityManager.flush();
        return release;
    }

    @Override
    @Transactional
    public BloodRequestReleaseLine insertLine(BloodRequestReleaseLine line) {
        entityManager.persist(line);
        entityManager.flush();
        return line;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByBloodRequest_Id(UUID requestId) {
        return entityManager.createQuery("select count(r) from BloodRequestRelease r "
                        + "where r.assignment.bloodRequest.id = :requestId", Long.class)
                .setParameter("requestId", requestId).getSingleResult() > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public long countByBloodRequest_Id(UUID requestId) {
        return entityManager.createQuery("select count(r) from BloodRequestRelease r "
                        + "where r.assignment.bloodRequest.id = :requestId", Long.class)
                .setParameter("requestId", requestId).getSingleResult();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BloodRequestRelease> findAllByBloodRequest_IdOrderByReleasedAtAsc(UUID requestId) {
        return entityManager.createQuery("select r from BloodRequestRelease r "
                        + "join fetch r.assignment where r.assignment.bloodRequest.id = :requestId order by r.releasedAt, r.releaseId",
                BloodRequestRelease.class).setParameter("requestId", requestId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BloodRequestReleaseLine> findAllLinesByRelease_ReleaseIdOrderByReleaseLineId(UUID releaseId) {
        return entityManager.createQuery("select l from BloodRequestReleaseLine l "
                        + "join fetch l.inventory where l.release.releaseId = :releaseId order by l.releaseLineId",
                BloodRequestReleaseLine.class).setParameter("releaseId", releaseId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BloodRequestRelease> findAllByBloodBankProfile_IdOrderByReleasedAtDesc(UUID bankProfileId) {
        return entityManager.createQuery("select r from BloodRequestRelease r "
                        + "join fetch r.assignment a join fetch a.bloodRequest request "
                        + "join fetch request.hospitalProfile "
                        + "where a.bloodBankProfile.id = :bankProfileId "
                        + "order by r.releasedAt desc, r.releaseId",
                BloodRequestRelease.class).setParameter("bankProfileId", bankProfileId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BloodRequestReleaseLine> findAllLinesByBloodBankProfile_IdOrderByReleasedAtDescAndReleaseLineId(
            UUID bankProfileId) {
        return entityManager.createQuery("select line from BloodRequestReleaseLine line "
                        + "join fetch line.release release "
                        + "join fetch release.assignment assignment "
                        + "join fetch assignment.bloodBankProfile bank "
                        + "join fetch line.inventory inventory "
                        + "where bank.id = :bankProfileId "
                        + "order by release.releasedAt desc, release.releaseId, line.releaseLineId",
                BloodRequestReleaseLine.class).setParameter("bankProfileId", bankProfileId).getResultList();
    }
}
