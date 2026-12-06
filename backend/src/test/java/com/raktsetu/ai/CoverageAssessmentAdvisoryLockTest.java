package com.raktsetu.ai;

import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.service.CoverageAssessmentAdvisoryLock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.hibernate.jdbc.Work;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CoverageAssessmentAdvisoryLockTest {
    @Mock EntityManager entityManager;
    @Mock EntityManagerFactory entityManagerFactory;
    @Mock Session session;
    @Mock Connection connection;
    @Mock PreparedStatement statement;

    private CoverageAssessmentAdvisoryLock lock;

    @BeforeEach
    void bindJpaTransactionResourceForUnitTest() {
        lock = new CoverageAssessmentAdvisoryLock(entityManager, entityManagerFactory);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(entityManager));
    }

    @AfterEach
    void clearThreadTransactionState() {
        if (TransactionSynchronizationManager.hasResource(entityManagerFactory))
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void acquiresMultipleKeysInStableSortedDatabaseKeyOrder() throws Exception {
        when(entityManager.unwrap(Session.class)).thenReturn(session);
        when(connection.prepareStatement("SELECT pg_advisory_xact_lock(?, ?)")).thenReturn(statement);
        doAnswer(invocation -> {
            Work work = invocation.getArgument(0);
            work.execute(connection);
            return null;
        }).when(session).doWork(any(Work.class));
        var later = new CoverageAssessmentAdvisoryLock.LockKey(
                LocalDate.of(2026, 11, 23), ForecastCoverageScope.CITY, "PUNE");
        var earlier = new CoverageAssessmentAdvisoryLock.LockKey(
                LocalDate.of(2026, 11, 16), ForecastCoverageScope.PLATFORM, "");

        lock.lockAll(List.of(later, earlier));
        List<Integer> firstOrder = capturedLockKeys();
        clearInvocations(statement);

        lock.lockAll(List.of(earlier, later));
        List<Integer> secondOrder = capturedLockKeys();

        assertEquals(firstOrder, secondOrder);
        assertEquals(firstOrder.stream().sorted().toList(), firstOrder);
        verify(connection, times(2)).prepareStatement("SELECT pg_advisory_xact_lock(?, ?)");
        verify(statement, times(2)).setInt(1, 90209);
        verify(statement, times(2)).execute();
    }

    @Test
    void refusesToAcquireLockWithoutAnActiveJpaTransaction() {
        TransactionSynchronizationManager.unbindResource(entityManagerFactory);
        TransactionSynchronizationManager.setActualTransactionActive(false);

        assertThrows(IllegalStateException.class, () -> lock.lockAll(List.of(
                new CoverageAssessmentAdvisoryLock.LockKey(
                        LocalDate.of(2026, 11, 16), ForecastCoverageScope.PLATFORM, ""))));
        verifyNoInteractions(entityManager, session, connection, statement);
    }

    @Test
    void sourceIsPartOfLockIdentityAndLegacyConstructorMeansLegacySource() throws Exception {
        when(entityManager.unwrap(Session.class)).thenReturn(session);
        when(connection.prepareStatement("SELECT pg_advisory_xact_lock(?, ?)")).thenReturn(statement);
        doAnswer(invocation -> {
            Work work = invocation.getArgument(0);
            work.execute(connection);
            return null;
        }).when(session).doWork(any(Work.class));

        var legacyKey = new CoverageAssessmentAdvisoryLock.LockKey(
                LocalDate.of(2026, 11, 16), ForecastCoverageScope.PLATFORM, "");
        var explicitLegacyKey = new CoverageAssessmentAdvisoryLock.LockKey(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1,
                LocalDate.of(2026, 11, 16), ForecastCoverageScope.PLATFORM, "");
        var snapshotKey = new CoverageAssessmentAdvisoryLock.LockKey(
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1,
                LocalDate.of(2026, 11, 16), ForecastCoverageScope.PLATFORM, "");

        lock.lockAll(List.of(legacyKey));
        int oldWriterKey = capturedSingleLockKey();
        clearInvocations(statement);
        lock.lockAll(List.of(explicitLegacyKey));
        int explicitLegacyLockKey = capturedSingleLockKey();
        clearInvocations(statement);
        lock.lockAll(List.of(snapshotKey));
        int snapshotLockKey = capturedSingleLockKey();

        assertEquals(oldWriterKey, explicitLegacyLockKey,
                "The compatibility constructor must resolve to the explicit legacy source");
        org.junit.jupiter.api.Assertions.assertNotEquals(oldWriterKey, snapshotLockKey,
                "Snapshot source must use a source-qualified lock identity");
    }

    private List<Integer> capturedLockKeys() throws Exception {
        ArgumentCaptor<Integer> keyCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(statement, times(2)).setInt(eq(2), keyCaptor.capture());
        return keyCaptor.getAllValues();
    }

    private int capturedSingleLockKey() throws Exception {
        ArgumentCaptor<Integer> keyCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(statement).setInt(eq(2), keyCaptor.capture());
        return keyCaptor.getValue();
    }
}
