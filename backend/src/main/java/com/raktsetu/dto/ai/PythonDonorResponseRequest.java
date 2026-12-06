package com.raktsetu.dto.ai;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorResponseCompatibility;

public record PythonDonorResponseRequest(
        @JsonProperty("feature_schema_version") int featureSchemaVersion,
        @JsonProperty("blood_component") BloodRequestComponent bloodComponent,
        @JsonProperty("request_urgency") BloodRequestUrgency requestUrgency,
        @JsonProperty("requested_units") int requestedUnits,
        @JsonProperty("compatibility_category") DonorResponseCompatibility compatibilityCategory,
        @JsonProperty("same_city") boolean sameCity,
        @JsonProperty("distance_band") String distanceBand,
        @JsonProperty("invitation_hour_utc") short invitationHourUtc,
        @JsonProperty("invitation_day_of_week_iso") short invitationDayOfWeekIso,
        @JsonProperty("prior_accepted_count") int priorAcceptedCount,
        @JsonProperty("prior_rejected_count") int priorRejectedCount
) {}
