package com.raktsetu.repository;
import com.raktsetu.entity.AiModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.UUID;
public interface AiModelRepository extends JpaRepository<AiModel, UUID>, JpaSpecificationExecutor<AiModel> {
    boolean existsByIdAndModelVersion(UUID id, String modelVersion);
}
