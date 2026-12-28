package com.raktsetu.security;

import java.lang.reflect.Type;
import java.time.LocalDate;
import java.time.temporal.TemporalAccessor;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/** Check typed DTOs after conversion, including nested records. Never echo a rejected value. */
@ControllerAdvice
@ConditionalOnProperty(name="app.synthetic-demo", havingValue="true")
public class DemoInputs extends RequestBodyAdviceAdapter {
    // Return the selected status directly. A second, anonymous /error dispatch
    // can replace public validation failures with a misleading authentication error.
    @org.springframework.web.bind.annotation.ExceptionHandler(ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<org.springframework.http.ProblemDetail> status(
            ResponseStatusException error) {
        var body = org.springframework.http.ProblemDetail.forStatus(error.getStatusCode());
        if (error.getReason() != null && (error.getReason().startsWith("Synthetic demo only.")
                || error.getReason().equals("Use a demo registration address")))
            body.setDetail(error.getReason());
        return org.springframework.http.ResponseEntity.status(error.getStatusCode())
                .cacheControl(org.springframework.http.CacheControl.noStore()).body(body);
    }

    @Override public boolean supports(MethodParameter p, Type t, Class<? extends HttpMessageConverter<?>> c) {
        return true;
    }

    @Override public Object afterBodyRead(Object body, HttpInputMessage input, MethodParameter p,
            Type t, Class<? extends HttpMessageConverter<?>> c) {
        if (body instanceof com.raktsetu.dto.auth.RegistrationRequest registration &&
                !String.valueOf(registration.email()).matches("demo[0-9]{4,6}@example[.]invalid"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a demo registration address");
        check("", body);
        return body;
    }

    public static void check(String field, Object value) {
        if (value == null) return;
        if (value instanceof Iterable<?> items) {
            for (Object item : items) check(field, item);
            return;
        }
        if (value.getClass().isRecord()) {
            try {
                for (var component : value.getClass().getRecordComponents())
                    check(component.getName(), component.getAccessor().invoke(value));
                return;
            } catch (ReflectiveOperationException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported demonstration input");
            }
        }
        boolean valid = switch (field) {
            case "email" -> value.toString().matches("(?:admin|donor|hospital|blood_bank|demo[0-9]{4,6})@example[.]invalid");
            case "phone", "callbackNumber" -> value.toString().matches("0000[0-9]{6}");
            case "dateOfBirth" -> LocalDate.of(1990,1,1).equals(value);
            case "latitude", "longitude" -> value instanceof Number n && n.doubleValue() == 0;
            case "registrationNumber" -> value.toString().matches("DEMO[HB][0-9]{2,6}");
            case "password" -> value instanceof String;
            case "channel" -> "IN_APP".equals(value);
            case "decision" -> "APPROVE".equals(value) || "REJECT".equals(value);
            // The corresponding services enforce exact field names, types and numeric bounds.
            case "predictionResult", "evaluationSummary" -> value instanceof java.util.Map<?,?> values
                    && values.values().stream().allMatch(item -> item instanceof Number ||
                        "ACCEPTED".equals(item) || "REJECTED".equals(item));
            default -> value instanceof Number || value instanceof Boolean || value instanceof Enum<?>
                    || value instanceof UUID || value instanceof TemporalAccessor
                    || value instanceof String s && (s.isEmpty() ||
                    s.matches("Demo(?: (?:Hospital|Bank|Donor|City|Site|Request|Test|Model|Reason|Contact|Review))?(?: [0-9]{1,6})?"));
        };
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Synthetic demo only. Use the sample values shown on the site.");
    }
}
