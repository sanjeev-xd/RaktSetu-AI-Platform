package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodGroup;

import java.time.LocalDate;
import java.util.UUID;

public record DonorMatchResponse(UUID donorProfileId, String donorReference, BloodGroup bloodGroup,
                                 String city, int compatibilityScore, Double distanceKm,
                                 LocalDate nextEligibleDate,
                                 String clinicalAssessmentNotice) {}
