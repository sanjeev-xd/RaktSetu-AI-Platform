package com.raktsetu.ai;

import com.raktsetu.dto.BloodRequest;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.BloodRequestService;
import com.raktsetu.service.HospitalProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class BloodRequestDemandSnapshotRollbackTest {
    @MockitoBean(name = "pythonAiRestClient") private RestClient pythonAiRestClient;
    @Autowired private BloodRequestService bloodRequestService;
    @Autowired private BloodRequestRepository bloodRequestRepository;
    @Autowired private HospitalProfileRepository hospitalProfileRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired private HospitalProfileService hospitalProfileService;
    @Autowired private PasswordEncoder passwordEncoder;
    @MockitoBean private AiBloodRequestDemandSnapshotRepository snapshotRepository;

    @BeforeEach
    void clearData() {
        jdbcTemplate.update("delete from blood_bank_request_assignment_events");
        jdbcTemplate.update("delete from blood_bank_request_assignments");
        bloodRequestRepository.deleteAll();
        hospitalProfileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void snapshotPersistenceFailureRollsBackRequestCreation() {
        HospitalProfile hospital = verifiedHospital();
        String email = userRepository.findById(hospital.getUser().getId()).orElseThrow().getEmail();
        when(snapshotRepository.insert(any())).thenThrow(
                new DataIntegrityViolationException("simulated isolated repository failure"));

        assertThrows(ResponseStatusException.class, () -> bloodRequestService.create(email,
                new BloodRequest(BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 2,
                        BloodRequestUrgency.URGENT, hospital.getHospitalName(), hospital.getCity())));

        assertEquals(0, bloodRequestRepository.count(), "request row must roll back with failed snapshot persistence");
    }

    private HospitalProfile verifiedHospital() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.saveAndFlush(new User("Rollback Hospital", "rollback-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("snapshot-test-password"), UserRole.HOSPITAL));
        HospitalProfile profile = hospitalProfileRepository.saveAndFlush(new HospitalProfile(user,
                "Rollback Hospital", "ROLL-" + suffix, "Test Address", "Pune", 18.5, 73.8));
        hospitalProfileService.verify(profile.getId());
        return hospitalProfileRepository.findById(profile.getId()).orElseThrow();
    }
}
