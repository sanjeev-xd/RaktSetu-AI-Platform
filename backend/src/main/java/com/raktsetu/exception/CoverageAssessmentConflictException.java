package com.raktsetu.exception;

public class CoverageAssessmentConflictException extends RuntimeException {
    public static final String CODE = "AI_FORECAST_COVERAGE_CONFLICT";

    public CoverageAssessmentConflictException() {
        super("Coverage assessment changed. Reload the current assessment and retry.");
    }
}
