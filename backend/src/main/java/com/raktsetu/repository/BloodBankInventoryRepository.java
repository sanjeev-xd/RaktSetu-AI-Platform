package com.raktsetu.repository;

import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.enums.BloodRequestComponent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BloodBankInventoryRepository extends JpaRepository<BloodBankInventory, UUID> {
    @EntityGraph(attributePaths = "bloodBankProfile")
    Page<BloodBankInventory> findAllByBloodBankProfile_VerifiedTrue(Pageable pageable);

    List<BloodBankInventory> findAllByBloodBankProfile_IdOrderByExpiryDateAscCreatedAtAsc(UUID profileId);

    Optional<BloodBankInventory> findByIdAndBloodBankProfile_Id(UUID id, UUID profileId);

    @EntityGraph(attributePaths = "bloodBankProfile")
    List<BloodBankInventory> findAllByBloodBankProfile_VerifiedTrueAndBloodBankProfile_User_EnabledTrueAndComponentAndAvailableUnitsGreaterThanAndExpiryDateGreaterThanEqual(
            BloodRequestComponent component, int minimumUnits, LocalDate expiryDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from BloodBankInventory i where i.bloodBankProfile.id = :bankId "
            + "and i.component = :component and i.bloodGroup in :compatibleGroups "
            + "and i.availableUnits > 0 and i.expiryDate >= :validOn "
            + "order by i.expiryDate asc, i.createdAt asc, i.id asc")
    List<BloodBankInventory> findEligibleBatchesForReleaseForUpdate(
            @Param("bankId") UUID bankId,
            @Param("component") BloodRequestComponent component,
            @Param("compatibleGroups") List<com.raktsetu.enums.BloodGroup> compatibleGroups,
            @Param("validOn") LocalDate validOn);
}
