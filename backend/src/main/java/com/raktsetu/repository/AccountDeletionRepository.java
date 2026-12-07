package com.raktsetu.repository;

import com.raktsetu.entity.AccountDeletionRequest;
import com.raktsetu.entity.AccountDeletionRequest.State;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

public interface AccountDeletionRepository extends Repository<AccountDeletionRequest, UUID>,
        JpaSpecificationExecutor<AccountDeletionRequest> {
    Optional<AccountDeletionRequest> findById(UUID id);
    @org.springframework.data.jpa.repository.Query("select r.userId from AccountDeletionRequest r where r.id = :id")
    Optional<UUID> findUserId(@org.springframework.data.repository.query.Param("id") UUID id);
    Optional<AccountDeletionRequest> findFirstByUserIdOrderByRequestedAtDescIdDesc(UUID userId);
    Optional<AccountDeletionRequest> findByUserIdAndStateIn(UUID userId, Collection<State> states);
    boolean existsByUserIdAndState(UUID userId, State state);
    AccountDeletionRequest save(AccountDeletionRequest request);
}
