package com.raktsetu.exception;

import org.springframework.http.HttpStatus;

public final class AiServiceException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public AiServiceException(HttpStatus status, String code, String safeMessage) {
        super(safeMessage);
        this.status = status;
        this.code = code;
    }

    public AiServiceException(HttpStatus status, String code, String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
