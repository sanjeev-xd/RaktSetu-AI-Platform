package com.raktsetu.dto.donor;

import com.raktsetu.enums.DonorContactStatus;
import jakarta.validation.constraints.NotNull;

public record DonorDecisionRequest(@NotNull DonorContactStatus status, Boolean shareContact) {}
