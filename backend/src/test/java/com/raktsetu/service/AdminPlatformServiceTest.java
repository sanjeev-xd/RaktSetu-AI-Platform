package com.raktsetu.service;

import com.raktsetu.dto.admin.AccountStatusRequest;
import com.raktsetu.entity.User;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.enums.UserRole;
import com.raktsetu.enums.VerificationStatus;
import com.raktsetu.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminPlatformServiceTest {
    @Mock UserRepository users; @Mock DonorProfileRepository donors; @Mock HospitalProfileRepository hospitals;
    @Mock BloodBankProfileRepository banks; @Mock BloodRequestRepository requests;
    @Mock DonorContactRequestRepository contacts; @Mock HospitalProfileService hospitalService;
    @Mock BloodBankProfileService bankService; @Mock AdminAuditService audit; @Mock NotificationService notificationService;
    @Mock AccountSessionService sessions;
    AdminPlatformService service;
    @BeforeEach void setup(){service=new AdminPlatformService(users,donors,hospitals,banks,requests,contacts,hospitalService,bankService,audit,notificationService,sessions);}

    @Test void deactivatesAccountAndRecordsAdminAudit() {
        User account=new User("Donor","donor@example.org","+919999999999","$2a$hash",UserRole.DONOR);
        when(users.findRoleById(account.getId())).thenReturn(Optional.of(UserRole.DONOR));
        when(users.findByIdForNotificationUpdate(account.getId())).thenReturn(Optional.of(account));
        when(users.saveAndFlush(account)).thenReturn(account);
        var result=service.setEnabled(account.getId(),"admin@example.org",new AccountStatusRequest(false,"policy"));
        assertFalse(result.enabled());
        verify(sessions).invalidate(account.getId());
        verify(audit).record("admin@example.org","USER_DEACTIVATED","USER",account.getId().toString(),"SUCCESS","policy","role=DONOR");
    }

    @Test void refusesToDisableTheOwnAdministratorAccount() {
        User admin=new User("Admin","admin@example.org","+918888888888","$2a$hash",UserRole.ADMIN);
        when(users.findRoleById(admin.getId())).thenReturn(Optional.of(UserRole.ADMIN));
        when(users.findAllByRoleForUpdate(UserRole.ADMIN)).thenReturn(java.util.List.of(admin));
        when(users.existsByEmailAndRoleAndEnabledTrue(admin.getEmail(), UserRole.ADMIN)).thenReturn(true);
        ResponseStatusException error=assertThrows(ResponseStatusException.class,()->service.setEnabled(admin.getId(),"admin@example.org",new AccountStatusRequest(false,"")));
        assertEquals(409,error.getStatusCode().value());
        verify(users,never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test void donorDecisionRequiresPendingStateAndAuditsNotifiesWithoutChangingAccountVerification() {
        User account=new User("Donor","donor@example.org","+919999999999","$2a$hash",UserRole.DONOR);
        DonorProfile profile=new DonorProfile(account,com.raktsetu.enums.BloodGroup.O_POSITIVE,
                java.time.LocalDate.of(1990,1,1),"Pune",null,null,com.raktsetu.enums.DonorAvailability.UNAVAILABLE);
        when(donors.findAccountId(profile.getId())).thenReturn(Optional.of(account.getId()));
        when(users.findByIdForNotificationUpdate(account.getId())).thenReturn(Optional.of(account));
        when(donors.findByIdForUpdate(profile.getId())).thenReturn(Optional.of(profile));
        when(donors.saveAndFlush(profile)).thenReturn(profile);
        var result=service.decideVerification("admin@example.org","DONOR",profile.getId(),
                new com.raktsetu.dto.admin.VerificationDecisionRequest("APPROVE",null,profile.getReviewRevision()));
        assertEquals(VerificationStatus.APPROVED,result.status());
        assertFalse(account.isVerified());
        verify(audit).record("admin@example.org","VERIFICATION_APPROVE","DONOR_PROFILE",profile.getId().toString(),"SUCCESS",null,null);
        verify(notificationService).publish(eq(account),eq("Donor verification updated"),anyString(),
                eq(com.raktsetu.enums.NotificationType.DONOR_VERIFICATION_STATUS_CHANGED),isNull(),anyString());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.decideVerification("admin@example.org","DONOR",profile.getId(),
                new com.raktsetu.dto.admin.VerificationDecisionRequest("REJECT","reason",profile.getReviewRevision())));
    }

    @Test void donorRejectionRequiresReason() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.decideVerification("admin@example.org","DONOR",UUID.randomUUID(),
                new com.raktsetu.dto.admin.VerificationDecisionRequest("REJECT","  ")));
    }
}
