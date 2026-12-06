package com.raktsetu.service;

import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.TreeSet;

/**
 * Acquires transaction-scoped PostgreSQL locks on the Hibernate session's own
 * connection. SHA-256 is truncated to PostgreSQL's two-int advisory-lock key;
 * collisions can only serialize unrelated keys and cannot merge their data.
 */
@Component
public class CoverageAssessmentAdvisoryLock {
    static final int NAMESPACE = 90209;
    private static final String LOCK_SQL = "SELECT pg_advisory_xact_lock(?, ?)";

    private final EntityManager entityManager;
    private final EntityManagerFactory entityManagerFactory;

    public CoverageAssessmentAdvisoryLock(EntityManager entityManager,
            EntityManagerFactory entityManagerFactory) {
        this.entityManager = entityManager;
        this.entityManagerFactory = entityManagerFactory;
    }

    public void lockAll(Collection<LockKey> keys) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.hasResource(entityManagerFactory)) {
            throw new IllegalStateException("Coverage locks require an active JPA transaction");
        }

        // Sorting and de-duplication by the actual database key provides the
        // same acquisition order in every process and avoids multi-key deadlocks.
        TreeSet<Integer> orderedKeys = new TreeSet<>();
        for (LockKey key : keys) orderedKeys.add(toLockKey(key));

        Session session = entityManager.unwrap(Session.class);
        session.doWork(connection -> {
            try (var statement = connection.prepareStatement(LOCK_SQL)) {
                for (int key : orderedKeys) {
                    statement.setInt(1, NAMESPACE);
                    statement.setInt(2, key);
                    statement.execute();
                }
            }
        });
    }

    static int toLockKey(LockKey key) {
        try {
            byte[] date = key.weekStart().toString().getBytes(StandardCharsets.UTF_8);
            byte[] scope = key.coverageScope().name().getBytes(StandardCharsets.UTF_8);
            byte[] city = key.cityKey().getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                // Source is always part of the key. This intentionally changes
                // the legacy key layout; old assessment writers must be drained
                // before deploying this version (see deployment notes).
                writePart(output, key.aggregationSourceVersion().name().getBytes(StandardCharsets.UTF_8));
                writePart(output, date);
                writePart(output, scope);
                writePart(output, city);
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
            return ByteBuffer.wrap(digest).getInt();
        } catch (IOException | NoSuchAlgorithmException exception) {
            // Both operations use in-memory streams and a required JDK algorithm.
            throw new IllegalStateException("Unable to derive coverage lock key", exception);
        }
    }

    private static void writePart(DataOutputStream output, byte[] part) throws IOException {
        output.writeInt(part.length);
        output.write(part);
    }

    public record LockKey(CoverageAggregationSourceVersion aggregationSourceVersion,
            LocalDate weekStart, ForecastCoverageScope coverageScope, String cityKey) {
        public LockKey {
            if (aggregationSourceVersion == null || weekStart == null || coverageScope == null || cityKey == null)
                throw new IllegalArgumentException("All coverage lock key fields are required");
        }

        /** Compatibility constructor uses the exact historical lock identity. */
        public LockKey(LocalDate weekStart, ForecastCoverageScope coverageScope, String cityKey) {
            this(CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, weekStart, coverageScope, cityKey);
        }
    }
}
