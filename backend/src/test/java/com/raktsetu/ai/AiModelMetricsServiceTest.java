package com.raktsetu.ai;

import com.raktsetu.dto.ai.AiMetricDtos;
import com.raktsetu.entity.AiModel;
import com.raktsetu.entity.AiModelMetric;
import com.raktsetu.repository.AiModelMetricRepository;
import com.raktsetu.repository.AiModelRepository;
import com.raktsetu.service.AdminAuditService;
import com.raktsetu.service.AiModelMetricsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiModelMetricsServiceTest {
    @Mock AiModelRepository models;
    @Mock AiModelMetricRepository metrics;
    @Mock AdminAuditService audit;
    @InjectMocks AiModelMetricsService service;

    @Test void rejectsModelVersionMismatch() {
        AiModel model = new AiModel("Model", "DONOR_RESPONSE", null, "v2", "Java", null);
        when(models.findById(model.getId())).thenReturn(Optional.of(model));
        var request = new AiMetricDtos.CreateRequest("v1", BigDecimal.ONE, null, null, null, null, null, 4, null);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.create(model.getId(), "admin@raktsetu.com", request));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verifyNoInteractions(metrics);
    }

    @Test void requiresAtLeastOneMetricAndPositiveDatasetSize() {
        AiModel model = new AiModel("Model", "DONOR_RESPONSE", null, "v1", "Java", null);
        when(models.findById(model.getId())).thenReturn(Optional.of(model));
        var noMetrics = new AiMetricDtos.CreateRequest("v1", null, null, null, null, null, null, 4, null);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.create(model.getId(), "admin@raktsetu.com", noMetrics)).getStatusCode());
        var zeroDataset = new AiMetricDtos.CreateRequest("v1", BigDecimal.ONE, null, null, null, null, null, 0, null);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.create(model.getId(), "admin@raktsetu.com", zeroDataset)).getStatusCode());
        verifyNoInteractions(metrics);
    }
}
