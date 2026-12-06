package com.raktsetu.ai;

import com.raktsetu.dto.ai.AiTrainingRunDtos;
import com.raktsetu.entity.AiModel;
import com.raktsetu.entity.AiTrainingRun;
import com.raktsetu.enums.AiTrainingStatus;
import com.raktsetu.repository.AiModelRepository;
import com.raktsetu.repository.AiTrainingRunRepository;
import com.raktsetu.service.AdminAuditService;
import com.raktsetu.service.AiTrainingRunService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiTrainingRunServiceTest {
    @Mock AiModelRepository models;
    @Mock AiTrainingRunRepository runs;
    @Mock AdminAuditService audit;
    @InjectMocks AiTrainingRunService service;

    @Test void createsAndCompletesRunOnlyFromTrainingState() {
        AiModel model = new AiModel("Donor", "DONOR_RESPONSE", null, "v1", "Java", null);
        when(models.findById(model.getId())).thenReturn(Optional.of(model));
        when(runs.saveAndFlush(any(AiTrainingRun.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var created = service.create("admin@raktsetu.com", new AiTrainingRunDtos.CreateRequest(model.getId(), "v1"));
        assertEquals(AiTrainingStatus.TRAINING, created.trainingStatus());
        AiTrainingRun stored = new AiTrainingRun(model.getId(), "v1", 3, null);
        when(runs.findById(created.id())).thenReturn(Optional.of(stored));
        var complete = service.complete(created.id(), "admin@raktsetu.com",
                new AiTrainingRunDtos.CompleteRequest(AiTrainingStatus.SUCCEEDED, 3, null, null));
        assertEquals(AiTrainingStatus.SUCCEEDED, complete.trainingStatus());
        assertNotNull(complete.trainingCompletionTime());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.complete(created.id(), "admin@raktsetu.com",
                        new AiTrainingRunDtos.CompleteRequest(AiTrainingStatus.FAILED, 3, null, "failure"))).getStatusCode());
    }

    @Test void enforcesDatabaseRequiredCompletionValues() {
        UUID id = UUID.randomUUID();
        AiTrainingRun run = new AiTrainingRun(UUID.randomUUID(), "v1", 0, null);
        when(runs.findById(id)).thenReturn(Optional.of(run));
        var request = new AiTrainingRunDtos.CompleteRequest(AiTrainingStatus.SUCCEEDED, 0, null, null);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.complete(id, "admin@raktsetu.com", request)).getStatusCode());
    }
}
