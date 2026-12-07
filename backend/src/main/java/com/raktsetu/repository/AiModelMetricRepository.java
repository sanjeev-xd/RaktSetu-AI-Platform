package com.raktsetu.repository;
import com.raktsetu.entity.AiModelMetric;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface AiModelMetricRepository extends JpaRepository<AiModelMetric, UUID> {
    Page<AiModelMetric> findAllByAiModelIdOrderByEvaluationTimestampDesc(UUID aiModelId, Pageable pageable);
}
