package com.raktsetu.service;

import com.raktsetu.dto.admin.AdminAuditResponse;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.entity.AdminAuditLog;
import com.raktsetu.entity.User;
import com.raktsetu.repository.AdminAuditLogRepository;
import com.raktsetu.repository.UserRepository;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.UUID;

@Service
public class AdminAuditService {
    private final AdminAuditLogRepository auditRepository;
    private final UserRepository userRepository;
    public AdminAuditService(AdminAuditLogRepository auditRepository, UserRepository userRepository) {
        this.auditRepository=auditRepository; this.userRepository=userRepository;
    }
    @Transactional
    public void record(String email, String action, String type, String targetId, String result, String reason, String metadata) {
        User actor=userRepository.findByEmail(email.trim().toLowerCase()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Administrator account not found"));
        auditRepository.save(new AdminAuditLog(actor,action,type,targetId,result,reason,metadata));
    }
    @Transactional(readOnly=true)
    public AdminPageResponse<AdminAuditResponse> list(int page,int size,String action,String targetType,String result) {
        PageRequest pageable=PageRequest.of(Math.max(0,page),Math.min(Math.max(1,size),100),Sort.by(Sort.Direction.DESC,"actionTimestamp"));
        Specification<AdminAuditLog> spec=Specification.where(null);
        if(action!=null&&!action.isBlank()) spec=spec.and((r,q,b)->b.like(b.lower(r.get("action")),"%"+action.trim().toLowerCase()+"%"));
        if(targetType!=null&&!targetType.isBlank()) spec=spec.and((r,q,b)->b.equal(r.get("targetEntityType"),targetType.trim().toUpperCase()));
        if(result!=null&&!result.isBlank()) spec=spec.and((r,q,b)->b.equal(r.get("actionResult"),result.trim().toUpperCase()));
        Page<AdminAuditLog> found=auditRepository.findAll(spec,pageable);
        return new AdminPageResponse<>(found.map(x->new AdminAuditResponse(x.getId(),x.getAdmin().getId(),x.getAdmin().getEmail(),x.getAction(),x.getTargetEntityType(),x.getTargetEntityId(),x.getActionTimestamp(),x.getActionResult(),x.getReason(),x.getMetadata())).getContent(),found.getNumber(),found.getSize(),found.getTotalElements(),found.getTotalPages());
    }
}
