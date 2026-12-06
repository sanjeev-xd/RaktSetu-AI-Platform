package com.raktsetu.service;

import com.raktsetu.dto.BloodRequest;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.*;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BloodRequestFanOutTest {
    private final User hospitalAccount = new User("Hospital", "hospital@example.invalid", "0000000000", "unused", UserRole.HOSPITAL);
    private final User bankAccount = new User("Bank", "bank@example.invalid", "0000000001", "unused", UserRole.BLOOD_BANK);
    private final HospitalProfile hospital = new HospitalProfile(hospitalAccount, "Hospital", "FIXTURE-H", "Address", "Pune", 18.5, 73.8);
    private final BloodBankProfile bank = new BloodBankProfile(bankAccount, "Bank", "FIXTURE-B", "Address", "Pune", 18.5, 73.8);
    private final BloodRequest input = new BloodRequest(BloodGroup.O_POSITIVE, BloodRequestComponent.RBC, 1,
            BloodRequestUrgency.URGENT, "Hospital", "Pune");
    private final BloodRequestRepository requests = mock(BloodRequestRepository.class);
    private final AiBloodRequestDemandSnapshotRepository snapshots = mock(AiBloodRequestDemandSnapshotRepository.class);
    private final BloodBankRequestAssignmentService assignments = mock(BloodBankRequestAssignmentService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final BloodRequestService service;

    BloodRequestFanOutTest() {
        var profiles = mock(HospitalProfileService.class);
        var users = mock(UserRepository.class);
        var sessions = mock(AccountSessionService.class);
        when(profiles.requireVerifiedHospitalProfileForRequest(hospitalAccount.getEmail())).thenReturn(hospital);
        when(users.findByIdForNotificationUpdate(hospitalAccount.getId())).thenReturn(Optional.of(hospitalAccount));
        when(users.findByIdForNotificationUpdate(bankAccount.getId())).thenReturn(Optional.of(bankAccount));
        when(sessions.operational(hospitalAccount)).thenReturn(true);
        when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus(true));
        when(requests.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        service = new BloodRequestService(requests, profiles, null, snapshots, assignments, users,
                transactions, mock(EntityManager.class), sessions);
    }

    @Test
    void changedRecipientsRollBackTheAttemptAndOnlyTheStablePlanWrites() {
        when(assignments.eligibleBanks(any())).thenReturn(List.of(), List.of(bank), List.of(bank), List.of(bank));

        service.create(hospitalAccount.getEmail(), input);

        verify(transactions).rollback(any());
        verify(requests).saveAndFlush(any());
        verify(snapshots).insert(any());
        verify(assignments).createForNewRequest(any(), eq(List.of(bank)));
    }

    @Test
    void repeatedMembershipChangesExhaustTheBoundWithoutWriting() {
        when(assignments.eligibleBanks(any())).thenReturn(List.of(), List.of(bank), List.of(),
                List.of(bank), List.of(), List.of(bank));

        var failure = assertThrows(ResponseStatusException.class, () -> service.create(hospitalAccount.getEmail(), input));

        assertEquals(409, failure.getStatusCode().value());
        verify(transactions, times(3)).rollback(any());
        verifyNoInteractions(requests, snapshots);
        verify(assignments, never()).createForNewRequest(any(), anyList());
    }
}
