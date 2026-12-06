package com.raktsetu.controller;

import com.raktsetu.service.DonorRewardsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;

@RestController
public class DonorRewardsController {
    private final DonorRewardsService rewards;

    public DonorRewardsController(DonorRewardsService rewards) { this.rewards = rewards; }

    @GetMapping("/api/donors/me/rewards")
    public DonorRewardsService.Summary summary(@AuthenticationPrincipal Jwt jwt) {
        return rewards.summary(jwt.getSubject());
    }

    @GetMapping("/api/donors/me/rewards/events")
    public DonorRewardsService.EventPage ownEvents(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String kind, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return rewards.ownEvents(jwt.getSubject(), kind, page, size);
    }

    @GetMapping("/api/donors/me/rewards/certificates/{id}/pdf")
    public ResponseEntity<byte[]> certificate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) throws IOException {
        byte[] pdf = DonationCertificatePdf.render(rewards.certificate(jwt.getSubject(), id));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "attachment; filename=\"raktsetu-certificate-" + id + ".pdf\"")
                .body(pdf);
    }

    @GetMapping("/api/admin/rewards")
    public DonorRewardsService.EventPage adminEvents(@RequestParam(required = false) UUID donor,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate through,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return rewards.adminEvents(donor, kind, from, through, page, size);
    }

    @GetMapping("/api/admin/rewards/policy")
    public Object policy() { return rewards.policy(); }

    @GetMapping("/api/admin/rewards/statistics")
    public Object statistics() { return rewards.adminStatistics(); }
}
