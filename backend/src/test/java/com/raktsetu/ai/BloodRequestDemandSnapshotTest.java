package com.raktsetu.ai;

import com.raktsetu.dto.BloodRequest;
import com.raktsetu.entity.AiBloodRequestDemandSnapshot;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.SnapshotDemandFact;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.BloodRequestService;
import com.raktsetu.service.HospitalProfileService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@SpringBootTest
@ActiveProfiles("test")
class BloodRequestDemandSnapshotTest {
    @MockitoBean(name = "pythonAiRestClient") private RestClient pythonAiRestClient;
    @Autowired private BloodRequestService bloodRequestService;
    @Autowired private BloodRequestRepository bloodRequestRepository;
    @Autowired private AiBloodRequestDemandSnapshotRepository snapshotRepository;
    @Autowired private HospitalProfileRepository hospitalProfileRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalProfileService hospitalProfileService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearData() {
        jdbcTemplate.update("delete from blood_bank_request_assignment_events");
        jdbcTemplate.update("delete from blood_bank_request_assignments");
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                entityManager.createQuery("delete from AiBloodRequestDemandSnapshot").executeUpdate());
        bloodRequestRepository.deleteAll();
        hospitalProfileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void createsExactlyOneSnapshotWithOriginalDemandAndCanonicalCity() {
        HospitalProfile hospital = verifiedHospital("pUnE\t  City");
        String email = userRepository.findById(hospital.getUser().getId()).orElseThrow().getEmail();
        // Inner tabs/spaces exercise the approved canonicalization.
        BloodRequest request = new BloodRequest(BloodGroup.AB_POSITIVE, BloodRequestComponent.PLATELETS,
                7, BloodRequestUrgency.EMERGENCY, hospital.getHospitalName(), hospital.getCity());

        var response = bloodRequestService.create(email, request);
        var savedRequest = bloodRequestRepository.findByRequestCode(response.id()).orElseThrow();
        AiBloodRequestDemandSnapshot snapshot = snapshotRepository.findById(savedRequest.getId()).orElseThrow();

        assertEquals(1, snapshotRepository.count());
        assertEquals(savedRequest.getId(), snapshot.getRequestId());
        assertEquals(savedRequest.getCreatedAt(), snapshot.getOriginalCreatedAt());
        assertEquals(BloodGroup.AB_POSITIVE, snapshot.getOriginalBloodGroup());
        assertEquals(BloodRequestComponent.PLATELETS, snapshot.getOriginalComponent());
        assertEquals(7, snapshot.getOriginalUnits());
        assertEquals("PUNE CITY", snapshot.getOriginalCityKey());
        assertNotNull(snapshot.getSnapshotCreatedAt());
    }

    @Test
    void cancellationLeavesSnapshotUnchanged() {
        HospitalProfile hospital = verifiedHospital("Pune");
        String email = userRepository.findById(hospital.getUser().getId()).orElseThrow().getEmail();
        var response = bloodRequestService.create(email, request(hospital));
        AiBloodRequestDemandSnapshot before = snapshotRepository.findById(
                bloodRequestRepository.findByRequestCode(response.id()).orElseThrow().getId()).orElseThrow();

        bloodRequestService.cancel(email, response.id());

        com.raktsetu.entity.BloodRequest cancelled = bloodRequestRepository.findByRequestCode(response.id()).orElseThrow();
        AiBloodRequestDemandSnapshot after = snapshotRepository.findById(cancelled.getId()).orElseThrow();
        assertEquals(BloodRequestStatus.CANCELLED, cancelled.getStatus());
        assertEquals(1, snapshotRepository.count());
        assertEquals(before.getRequestId(), after.getRequestId());
        assertEquals(before.getOriginalCreatedAt(), after.getOriginalCreatedAt());
        assertEquals(before.getOriginalBloodGroup(), after.getOriginalBloodGroup());
        assertEquals(before.getOriginalComponent(), after.getOriginalComponent());
        assertEquals(before.getOriginalUnits(), after.getOriginalUnits());
        assertEquals(before.getOriginalCityKey(), after.getOriginalCityKey());
    }

    @Test
    void existingRequestIsNotAutomaticallyBackfilled() {
        HospitalProfile hospital = verifiedHospital("Pune");
        com.raktsetu.entity.BloodRequest legacy = bloodRequestRepository.saveAndFlush(new com.raktsetu.entity.BloodRequest(
                "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), hospital,
                BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 2,
                BloodRequestUrgency.URGENT));

        assertTrue(snapshotRepository.findById(legacy.getId()).isEmpty());
        assertEquals(0, snapshotRepository.count());
    }

    @Test
    void duplicateSnapshotInsertFailsAndDoesNotOverwriteExistingSnapshot() {
        HospitalProfile hospital = verifiedHospital("Pune");
        String email = userRepository.findById(hospital.getUser().getId()).orElseThrow().getEmail();
        var response = bloodRequestService.create(email, request(hospital));
        com.raktsetu.entity.BloodRequest savedRequest = bloodRequestRepository
                .findByRequestCode(response.id()).orElseThrow();
        AiBloodRequestDemandSnapshot original = snapshotRepository.findById(savedRequest.getId()).orElseThrow();

        assertThrows(RuntimeException.class, () -> snapshotRepository.insert(
                new AiBloodRequestDemandSnapshot(savedRequest, "OVERWRITTEN CITY")));

        AiBloodRequestDemandSnapshot after = snapshotRepository.findById(savedRequest.getId()).orElseThrow();
        assertEquals(1, snapshotRepository.count());
        assertEquals(original.getOriginalCityKey(), after.getOriginalCityKey());
        assertEquals(original.getOriginalCreatedAt(), after.getOriginalCreatedAt());
        assertEquals(original.getOriginalBloodGroup(), after.getOriginalBloodGroup());
        assertEquals(original.getOriginalComponent(), after.getOriginalComponent());
        assertEquals(original.getOriginalUnits(), after.getOriginalUnits());
    }

    @Test
    void blankCityIsRejectedBeforeRequestPersistence() {
        assertCityRejected("", "");
    }

    @Test
    void normalizedCityLengthOverflowIsRejectedBeforeRequestPersistence() {
        // Uppercasing each character expands the canonical key beyond VARCHAR(100).
        String expandingCity = "ß".repeat(60);
        assertCityRejected(expandingCity, expandingCity);
    }

    @Test
    void controlCharactersAreRejectedBeforeRequestPersistence() {
        String invalidCity = "Pune\u0007City";
        assertCityRejected(invalidCity, invalidCity);
    }

    @Test
    void snapshotDemandQueryUsesOriginalCreatedAtHalfOpenRangeAndJoinsCurrentStatus() {
        HospitalProfile hospital = verifiedHospital("Pune");
        Instant fromInclusive = Instant.parse("2026-11-15T18:30:00Z");
        Instant toExclusive = Instant.parse("2026-11-22T18:30:00Z");

        com.raktsetu.entity.BloodRequest included = savedRequest(hospital, fromInclusive);
        included.cancel();
        bloodRequestRepository.saveAndFlush(included);
        snapshotRepository.insert(newSnapshot(included, fromInclusive, "PUNE"));

        com.raktsetu.entity.BloodRequest atExclusiveBoundary = savedRequest(hospital, toExclusive);
        snapshotRepository.insert(newSnapshot(atExclusiveBoundary, toExclusive, "MUMBAI"));

        List<SnapshotDemandFact> facts = snapshotRepository
                .findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(fromInclusive, toExclusive);

        assertEquals(1, facts.size());
        assertEquals(fromInclusive, facts.getFirst().originalCreatedAt());
        assertEquals(BloodRequestStatus.CANCELLED, facts.getFirst().status());
        assertEquals("PUNE", facts.getFirst().originalCityKey());
        assertEquals(2, facts.getFirst().originalUnits());
    }

    private com.raktsetu.entity.BloodRequest savedRequest(HospitalProfile hospital, Instant snapshotTime) {
        var saved = bloodRequestRepository.saveAndFlush(new com.raktsetu.entity.BloodRequest(
                "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), hospital,
                BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 2, BloodRequestUrgency.URGENT));
        ReflectionTestUtils.setField(saved, "createdAt", snapshotTime);
        return saved;
    }

    private AiBloodRequestDemandSnapshot newSnapshot(com.raktsetu.entity.BloodRequest request,
            Instant originalCreatedAt, String cityKey) {
        AiBloodRequestDemandSnapshot snapshot = new AiBloodRequestDemandSnapshot(request, cityKey);
        ReflectionTestUtils.setField(snapshot, "originalCreatedAt", originalCreatedAt);
        return snapshot;
    }

    private void assertCityRejected(String profileCity, String requestedCity) {
        HospitalProfile hospital = verifiedHospital(profileCity);
        String email = userRepository.findById(hospital.getUser().getId()).orElseThrow().getEmail();
        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> bloodRequestService.create(email, new BloodRequest(BloodGroup.O_NEGATIVE,
                        BloodRequestComponent.RBC, 2, BloodRequestUrgency.URGENT,
                        hospital.getHospitalName(), requestedCity)));

        assertEquals(BAD_REQUEST, error.getStatusCode());
        assertEquals(0, bloodRequestRepository.count());
        assertEquals(0, snapshotRepository.count());
    }

    private HospitalProfile verifiedHospital(String city) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.saveAndFlush(new User("Snapshot Hospital", "snapshot-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("snapshot-test-password"), UserRole.HOSPITAL));
        HospitalProfile profile = hospitalProfileRepository.saveAndFlush(new HospitalProfile(user,
                "Snapshot Hospital", "SNAP-" + suffix, "Test Address", city, 18.5, 73.8));
        hospitalProfileService.verify(profile.getId());
        return hospitalProfileRepository.findById(profile.getId()).orElseThrow();
    }

    private BloodRequest request(HospitalProfile hospital) {
        return new BloodRequest(BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 2,
                BloodRequestUrgency.URGENT, hospital.getHospitalName(), hospital.getCity());
    }
}
