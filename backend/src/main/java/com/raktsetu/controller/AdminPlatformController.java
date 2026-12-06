package com.raktsetu.controller;

import com.raktsetu.dto.admin.*;
import com.raktsetu.service.AdminAuditService;
import com.raktsetu.service.AdminPlatformService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminPlatformController {
    private final AdminPlatformService platform; private final AdminAuditService audit;
    public AdminPlatformController(AdminPlatformService platform,AdminAuditService audit){this.platform=platform;this.audit=audit;}
    @GetMapping("/dashboard") public Map<String,Object> dashboard(){return platform.dashboard();}
    @GetMapping("/users") public AdminPageResponse<AdminUserResponse> users(@RequestParam(required=false) String search,@RequestParam(required=false) String role,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return platform.users(search,role,status,page,size);}
    @PatchMapping("/users/{userId}/status") public AdminUserResponse status(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID userId,@Valid @RequestBody AccountStatusRequest body){return platform.setEnabled(userId,email(jwt),body);}
    @GetMapping("/verifications") public AdminPageResponse<AdminVerificationRecord> verifications(@RequestParam(required=false) String type,@RequestParam(required=false) String status,@RequestParam(required=false) String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return platform.verifications(type,status,search,page,size);}
    @GetMapping("/requests") public AdminPageResponse<AdminRequestRecord> requests(@RequestParam(required=false) String search,@RequestParam(required=false) String group,@RequestParam(required=false) String component,@RequestParam(required=false) String urgency,@RequestParam(required=false) String status,@RequestParam(required=false) String hospital,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return platform.requests(search,group,component,urgency,status,hospital,page,size);}
    @GetMapping("/donations") public AdminPageResponse<AdminDonationRecord> donations(@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return platform.donations(status,page,size);}
    @GetMapping("/requests/{requestCode}/donor-contacts") public java.util.List<AdminDonorContactRecord> contacts(@PathVariable String requestCode){return platform.donorContacts(requestCode);}
    @GetMapping("/analytics") public Map<String,Object> analytics(){return platform.analytics();}
    @GetMapping("/audit-logs") public AdminPageResponse<AdminAuditResponse> audit(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String action,@RequestParam(required=false) String targetType,@RequestParam(required=false) String result){return audit.list(page,size,action,targetType,result);}
    private String email(Jwt jwt){return jwt.getSubject();}
}
