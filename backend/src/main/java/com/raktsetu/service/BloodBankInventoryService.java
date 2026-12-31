package com.raktsetu.service;

import com.raktsetu.dto.bloodbank.InventoryCreateRequest;
import com.raktsetu.dto.bloodbank.InventoryResponse;
import com.raktsetu.dto.bloodbank.InventoryUpdateRequest;
import com.raktsetu.dto.request.BloodBankMatchResponse;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.BloodRequestService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class BloodBankInventoryService {
    private final BloodBankInventoryRepository inventoryRepository;
    private final BloodBankProfileRepository profileRepository;
    private final BloodRequestRepository requestRepository;
    private final UserRepository users;
    private final AccountSessionService sessions;

    public BloodBankInventoryService(BloodBankInventoryRepository inventoryRepository,
                                     BloodBankProfileRepository profileRepository,
                                     BloodRequestRepository requestRepository, UserRepository users, AccountSessionService sessions) {
        this.inventoryRepository = inventoryRepository;
        this.profileRepository = profileRepository;
        this.requestRepository = requestRepository;
        this.users = users;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public List<InventoryResponse> listOwn(String email) {
        BloodBankProfile profile = requireVerifiedProfile(email);
        return inventoryRepository.findAllByBloodBankProfile_IdOrderByExpiryDateAscCreatedAtAsc(profile.getId())
                .stream().map(this::toResponse).toList();
    }

    @Transactional
    public InventoryResponse add(String email, InventoryCreateRequest request) {
        requireActiveBankForWrite(email);
        BloodBankProfile profile = requireVerifiedProfile(email);
        return toResponse(inventoryRepository.saveAndFlush(new BloodBankInventory(profile, request.bloodGroup(),
                request.component(), request.availableUnits(), request.expiryDate())));
    }

    @Transactional
    public InventoryResponse update(String email, UUID inventoryId, InventoryUpdateRequest request) {
        requireActiveBankForWrite(email);
        BloodBankProfile profile = requireVerifiedProfile(email);
        BloodBankInventory item = inventoryRepository.findByIdAndBloodBankProfile_Id(inventoryId, profile.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory record not found"));
        item.updateAvailableUnits(request.availableUnits());
        return toResponse(inventoryRepository.saveAndFlush(item));
    }

    @Transactional(readOnly = true)
    public List<BloodBankMatchResponse> matchRequest(String email, String requestCode) {
        BloodRequest request = requestRepository.findByRequestCodeAndHospitalProfile_User_Email(
                        requestCode, normalize(email))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
        if (request.getStatus() != BloodRequestStatus.CREATED) {
            return List.of();
        }
        return matches(request.getBloodGroup(), request.getComponent(), request.getRemainingUnits(), request.getCity(),
                request.getLatitude(), request.getLongitude());
    }

    @Transactional(readOnly = true)
    public List<BloodBankMatchResponse> searchAvailable(com.raktsetu.enums.BloodGroup group,
                                                        com.raktsetu.enums.BloodRequestComponent component,
                                                        int units, String city) {
        return matches(group, component, units, city, null, null);
    }

    private List<BloodBankMatchResponse> matches(com.raktsetu.enums.BloodGroup group,
                                                 com.raktsetu.enums.BloodRequestComponent component,
                                                 int units, String city, Double latitude, Double longitude) {
        List<BloodBankInventory> eligible = inventoryRepository
                .findAllByBloodBankProfile_VerifiedTrueAndBloodBankProfile_User_EnabledTrueAndComponentAndAvailableUnitsGreaterThanAndExpiryDateGreaterThanEqual(
                        component, 0, LocalDate.now())
                .stream().filter(item -> item.getAvailableUnits() > 0)
                .filter(item -> sessions.operational(item.getBloodBankProfile().getUser()))
                .filter(item -> BloodCompatibility.isCompatible(group, item.getBloodGroup(), component))
                .filter(item -> item.getBloodBankProfile().getCity().equalsIgnoreCase(city))
                .toList();

        Map<String, List<BloodBankInventory>> byBankAndGroup = new LinkedHashMap<>();
        eligible.stream().sorted(Comparator.comparing(BloodBankInventory::getExpiryDate))
                .forEach(item -> byBankAndGroup.computeIfAbsent(item.getBloodBankProfile().getId() + ":" + item.getBloodGroup(),
                        ignored -> new ArrayList<>()).add(item));

        return byBankAndGroup.values().stream().map(items -> {
            BloodBankProfile bank = items.getFirst().getBloodBankProfile();
            int total = items.stream().mapToInt(BloodBankInventory::getAvailableUnits).sum();
            LocalDate nearestExpiry = items.getFirst().getExpiryDate();
            double distance = latitude == null || longitude == null ? 0.0
                    : distanceKm(latitude, longitude, bank.getLatitude(), bank.getLongitude());
            return new BloodBankMatchResponse(bank.getId(), bank.getName(), bank.getCity(), items.getFirst().getBloodGroup(),
                    component, total, units, total >= units, nearestExpiry, distance);
        }).sorted(Comparator.comparing(BloodBankMatchResponse::canFulfill).reversed()
                .thenComparingDouble(BloodBankMatchResponse::distanceKm)).toList();
    }

    private BloodBankProfile requireVerifiedProfile(String email) {
        return profileRepository.findByUser_Email(normalize(email)).filter(BloodBankProfile::isVerified)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "A verified blood bank profile is required to manage inventory"));
    }

    private void requireActiveBankForWrite(String email) {
        users.findByEmailForUpdate(normalize(email))
                .filter(user -> user.getRole() == com.raktsetu.enums.UserRole.BLOOD_BANK && sessions.operational(user))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "An enabled blood bank account is required"));
    }

    private InventoryResponse toResponse(BloodBankInventory item) {
        return new InventoryResponse(item.getId(), item.getBloodGroup(), item.getComponent(), item.getAvailableUnits(),
                item.getExpiryDate(), item.getCreatedAt(), item.getUpdatedAt());
    }

    private String normalize(String email) { return email.trim().toLowerCase(Locale.ROOT); }

    private double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double earthKm = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return Math.round(earthKm * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)) * 10.0) / 10.0;
    }
}
