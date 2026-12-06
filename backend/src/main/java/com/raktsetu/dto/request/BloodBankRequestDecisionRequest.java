package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodBankRequestDecision;
import jakarta.validation.constraints.NotNull;

public record BloodBankRequestDecisionRequest(@NotNull BloodBankRequestDecision decision) {}
