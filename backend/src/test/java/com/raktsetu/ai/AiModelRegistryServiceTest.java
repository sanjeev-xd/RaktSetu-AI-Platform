package com.raktsetu.ai;

import com.raktsetu.dto.ai.AiModelDtos;
import com.raktsetu.entity.AiModel;
import com.raktsetu.enums.AiModelStatus;
import com.raktsetu.enums.AiModelType;
import com.raktsetu.repository.AiModelRepository;
import com.raktsetu.service.AdminAuditService;
import com.raktsetu.service.AiModelRegistryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiModelRegistryServiceTest {
    @Mock AiModelRepository repository;
    @Mock AdminAuditService audit;
    @InjectMocks AiModelRegistryService service;

    @Test void registrationMapsApiValuesToExistingDatabaseConstraints() {
        when(repository.saveAndFlush(any(AiModel.class))).thenAnswer(invocation -> invocation.getArgument(0));
        AiModelDtos.Response response = service.register("admin@raktsetu.com",
                new AiModelDtos.CreateRequest("Forecast", AiModelType.BLOOD_DEMAND_FORECAST, null,
                        "v1", "Spring", null));
        ArgumentCaptor<AiModel> saved = ArgumentCaptor.forClass(AiModel.class);
        verify(repository).saveAndFlush(saved.capture());
        assertEquals("BLOOD_DEMAND", saved.getValue().getModelType());
        assertEquals("DEVELOPMENT", saved.getValue().getModelStatus());
        assertEquals(AiModelType.BLOOD_DEMAND_FORECAST, response.modelType());
        assertEquals(AiModelStatus.REGISTERED, response.modelStatus());
    }

    @Test void activationAndDeactivationFollowAllowedStates() {
        AiModel model = new AiModel("Donor", "DONOR_RESPONSE", null, "v1", "Java", null);
        when(repository.findById(model.getId())).thenReturn(Optional.of(model));
        when(repository.saveAndFlush(any(AiModel.class))).thenAnswer(invocation -> invocation.getArgument(0));
        assertEquals(AiModelStatus.ACTIVE, service.activate(model.getId(), "admin@raktsetu.com").modelStatus());
        assertEquals(AiModelStatus.INACTIVE, service.deactivate(model.getId(), "admin@raktsetu.com").modelStatus());
        verify(audit, times(2)).record(anyString(), anyString(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test void concurrentActivationConflictMapsDatabaseUniqueIndexTo409() {
        AiModel model = new AiModel("Donor", "DONOR_RESPONSE", null, "v1", "Java", null);
        when(repository.findById(model.getId())).thenReturn(Optional.of(model));
        when(repository.saveAndFlush(any(AiModel.class))).thenThrow(new DataIntegrityViolationException("partial unique index"));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.activate(model.getId(), "admin@raktsetu.com"));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verifyNoInteractions(audit);
    }
}
