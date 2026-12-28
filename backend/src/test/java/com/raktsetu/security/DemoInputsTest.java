package com.raktsetu.security;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.enums.UserRole;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class DemoInputsTest {
    @Test void rejectsUnmarkedOrUnexpectedDatabase() {
        var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
        org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(Boolean.class))).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> new DemoBoundary(jdbc));
    }

    @Test void keepsValidationErrorsDistinctFromAuthenticationWithoutEchoingInput() {
        var result = new DemoInputs().status(new ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST,"untrusted-input"));
        assertEquals(400, result.getStatusCode().value());
        assertNull(result.getBody().getDetail());
    }
    @Test void acceptsSampleRegistration() {
        DemoInputs.check("", new RegistrationRequest("Demo Donor","demo1234@example.invalid",
                "0000001234","unique-test-only",UserRole.DONOR));
    }

    @Test void rejectsContactAndLocationOutsideFixtures() {
        for (var entry : Map.of("name","Demo Arbitrary","email","a@example.invalid",
                "callbackNumber","1234567890","latitude","12","address","Private").entrySet())
            assertThrows(ResponseStatusException.class, () -> DemoInputs.check(entry.getKey(),entry.getValue()));
    }

    @Test void preservesBoundedOperationalChoices() {
        DemoInputs.check("decision","APPROVE");
        DemoInputs.check("decision","REJECT");
        DemoInputs.check("channel","IN_APP");
        DemoInputs.check("predictionResult",Map.of("outcome","ACCEPTED","acceptanceProbability",0.5));
        assertThrows(ResponseStatusException.class, () -> DemoInputs.check("evaluationSummary",Map.of("notes","free text")));
    }
}
