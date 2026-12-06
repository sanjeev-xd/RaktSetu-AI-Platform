package com.raktsetu.controller;

import com.raktsetu.exception.CoverageAssessmentConflictException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class CoverageAssessmentConflictHandler {
    @ExceptionHandler(CoverageAssessmentConflictException.class)
    public ResponseEntity<ConflictResponse> handle(CoverageAssessmentConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ConflictResponse(CoverageAssessmentConflictException.CODE, exception.getMessage()));
    }

    public record ConflictResponse(String code, String message) {}
}
