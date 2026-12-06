package com.raktsetu.repository;

import com.raktsetu.entity.AiBloodRequestDemandSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Narrow insert/read API for append-only request demand snapshots. */
public interface AiBloodRequestDemandSnapshotRepository {
    AiBloodRequestDemandSnapshot insert(AiBloodRequestDemandSnapshot snapshot);

    Optional<AiBloodRequestDemandSnapshot> findById(UUID requestId);

    List<SnapshotDemandFact> findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(
            Instant startInclusive, Instant endExclusive);

    long count();
}
