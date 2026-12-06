package com.raktsetu.ai;

import com.raktsetu.dto.ai.AiPredictionDtos;
import com.raktsetu.entity.AiModel;
import com.raktsetu.entity.AiPredictionLog;
import com.raktsetu.enums.AiPredictionType;
import com.raktsetu.repository.AiModelRepository;
import com.raktsetu.repository.AiPredictionLogRepository;
import com.raktsetu.service.AdminAuditService;
import com.raktsetu.service.AiPredictionLogService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiPredictionLogServiceTest {
    @Mock AiModelRepository models;
    @Mock AiPredictionLogRepository logs;
    @Mock AdminAuditService audit;
    @InjectMocks AiPredictionLogService service;

    @Test void rejectsPredictionPayloadContainingNonAllowlistedPersonalFields() {
        AiModel model = new AiModel("Donor", "DONOR_RESPONSE", null, "v1", "Java", null);
        when(models.findById(model.getId())).thenReturn(Optional.of(model));
        Map<String, Object> unsafe = Map.of("outcome", "ACCEPTED", "acceptanceProbability", 0.8,
                "email", "donor@example.org");
        var request = new AiPredictionDtos.CreateRequest(model.getId(), "v1", AiPredictionType.DONOR_RESPONSE, unsafe, null, null);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.record("admin@raktsetu.com", request));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(logs);
    }

    @Test void storesOnlyAllowedPredictionFieldsAndGeneratesOpaqueReference() {
        AiModel model = new AiModel("Forecast", "BLOOD_DEMAND", null, "v1", "Java", null);
        when(models.findById(model.getId())).thenReturn(Optional.of(model));
        when(logs.saveAndFlush(any(AiPredictionLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new AiPredictionDtos.CreateRequest(model.getId(), "v1", AiPredictionType.BLOOD_DEMAND_FORECAST,
                Map.of("forecastUnits", 12, "horizonDays", 7), BigDecimal.ONE, null);
        var response = service.record("admin@raktsetu.com", request);
        ArgumentCaptor<AiPredictionLog> saved = ArgumentCaptor.forClass(AiPredictionLog.class);
        verify(logs).saveAndFlush(saved.capture());
        assertEquals("BLOOD_DEMAND", saved.getValue().getPredictionType());
        assertNotNull(saved.getValue().getInputReference());
        assertEquals(Map.of("forecastUnits", new BigDecimal("12"), "horizonDays", new BigDecimal("7")), saved.getValue().getPredictionResult());
        assertNotNull(response.inputReference());
    }
}
