package com.raktsetu.dto.admin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record VerificationDecisionRequest(@NotBlank @Size(max=20) String decision,
                                          @Size(max=500) String reason,
                                          Long expectedRevision) {
    public VerificationDecisionRequest(String decision, String reason) {
        this(decision, reason, null);
    }
}
