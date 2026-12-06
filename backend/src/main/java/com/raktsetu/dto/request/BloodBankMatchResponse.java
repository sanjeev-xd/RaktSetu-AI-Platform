package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;

import java.time.LocalDate;
import java.util.UUID;

public record BloodBankMatchResponse(UUID bloodBankProfileId, String name, String city,
                                    BloodGroup bloodGroup, BloodRequestComponent component,
                                    int availableUnits, int requestedUnits, boolean canFulfill,
                                    LocalDate nearestExpiryDate, double distanceKm) {}
