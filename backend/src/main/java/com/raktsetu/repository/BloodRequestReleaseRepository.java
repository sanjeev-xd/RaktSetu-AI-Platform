package com.raktsetu.repository;

import com.raktsetu.entity.BloodRequestRelease;
import com.raktsetu.entity.BloodRequestReleaseLine;

import java.util.List;
import java.util.UUID;

/** Append-only persistence API for confirmed inventory releases. */
public interface BloodRequestReleaseRepository {
    BloodRequestRelease insert(BloodRequestRelease release);
    BloodRequestReleaseLine insertLine(BloodRequestReleaseLine line);
    boolean existsByBloodRequest_Id(UUID requestId);
    long countByBloodRequest_Id(UUID requestId);
    List<BloodRequestRelease> findAllByBloodRequest_IdOrderByReleasedAtAsc(UUID requestId);
    List<BloodRequestReleaseLine> findAllLinesByRelease_ReleaseIdOrderByReleaseLineId(UUID releaseId);
    List<BloodRequestRelease> findAllByBloodBankProfile_IdOrderByReleasedAtDesc(UUID bankProfileId);
    List<BloodRequestReleaseLine> findAllLinesByBloodBankProfile_IdOrderByReleasedAtDescAndReleaseLineId(
            UUID bankProfileId);
}
