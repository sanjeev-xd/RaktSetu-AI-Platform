package com.raktsetu.repository;
import com.raktsetu.entity.AiPredictionLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.UUID;
public interface AiPredictionLogRepository extends JpaRepository<AiPredictionLog, UUID>, JpaSpecificationExecutor<AiPredictionLog> {}
