package com.raktsetu.repository;

import com.raktsetu.entity.AiDonorResponseExample;
import com.raktsetu.enums.DonorResponseOutcome;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface AiDonorResponseExampleRepository extends JpaRepository<AiDonorResponseExample, UUID> {
    long countByDonorContactRequest_DonorProfile_IdAndResponseOutcome(UUID donorProfileId,
                                                                      DonorResponseOutcome responseOutcome);

    @Modifying
    @Query("update AiDonorResponseExample e set e.responseOutcome = :outcome " +
            "where e.donorContactRequest.id = :contactId and e.responseOutcome is null")
    int setOutcomeIfUnlabeled(@Param("contactId") UUID contactId,
                              @Param("outcome") DonorResponseOutcome outcome);
}
