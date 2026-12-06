package com.raktsetu.controller;

import com.raktsetu.exception.AiServiceException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AiServiceExceptionHandler {
    @ExceptionHandler(AiServiceException.class)
    public ResponseEntity<AiServiceErrorResponse> handle(AiServiceException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(new AiServiceErrorResponse(exception.getCode(), exception.getMessage()));
    }

    public record AiServiceErrorResponse(String code, String message) {}
}
