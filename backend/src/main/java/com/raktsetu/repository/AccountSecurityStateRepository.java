package com.raktsetu.repository;

import com.raktsetu.entity.AccountSecurityState;
import org.springframework.data.repository.Repository;
import java.util.Optional;
import java.util.UUID;

public interface AccountSecurityStateRepository extends Repository<AccountSecurityState, UUID> {
    Optional<AccountSecurityState> findById(UUID userId);
    AccountSecurityState save(AccountSecurityState state);
}
