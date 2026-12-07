package com.raktsetu.dto.ai;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.time.LocalDate;
import java.util.List;

public final class AiIntelligenceDtos {
    private AiIntelligenceDtos() {}

    public enum Risk { LOW, MEDIUM, HIGH, CRITICAL }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record DemoRequest(String fixture, boolean isSynthetic, boolean realTrainingEligible,
                              boolean productionReady) {
        public static DemoRequest synthetic() {
            return new DemoRequest("synthetic-v1", true, false, false);
        }
    }

    public record Capabilities(List<String> endpoints, boolean modelActivated) {}
    public record Assessments<T>(List<T> assessments) {}

    public record Response<T>(String apiVersion, String fixture, boolean synthetic,
                              boolean productionReady, boolean clinicalReviewRequired, T data) {
        public static <T> Response<T> experimental(T data) {
            return new Response<>("v1", "synthetic-v1", true, false, true, data);
        }
    }

    public interface Demand {
        int priorityRank();
        double forecastUnits();
        int usableUnits();
        double shortageUnits();
    }

    public record Shortage(String cityKey, String bloodGroup, String component, LocalDate weekStart,
            Risk risk, int priorityRank, double forecastUnits, int usableUnits,
            double shortageUnits, List<String> reasons) implements Demand {}

    public record Inventory(String cityKey, String bloodGroup, String component, LocalDate weekStart,
            Risk risk, int priorityRank, double forecastUnits, int usableUnits,
            double shortageUnits, List<String> reasons,
            int expiredUnits, int expiringUnits, int unavailableUnits, int safetyStockUnits,
            int potentialWastageUnits, int replenishmentReviewUnits, List<FefoLot> fefoReviewQueue,
            List<String> recommendationReasons) implements Demand {}

    public record FefoLot(String lotId, int units, LocalDate expiryDate, String status) {}

    public record Donors(String cityKey, String bloodGroup, String component, LocalDate weekStart,
            Risk risk, int priorityRank, double forecastUnits, int usableUnits,
            double shortageUnits, List<String> reasons,
            List<Candidate> simulatedOutreach) implements Demand {}

    public record Candidate(String donorId, int rank, List<String> reasons,
                            String clinicalEligibility) {}
}
