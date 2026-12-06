package com.raktsetu.controller;

import com.raktsetu.dto.bloodbank.InventoryCreateRequest;
import com.raktsetu.dto.bloodbank.InventoryResponse;
import com.raktsetu.dto.bloodbank.InventoryUpdateRequest;
import com.raktsetu.service.BloodBankInventoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/blood-banks/me/inventory")
public class BloodBankInventoryController {
    private final BloodBankInventoryService inventoryService;

    public BloodBankInventoryController(BloodBankInventoryService inventoryService) { this.inventoryService = inventoryService; }

    @GetMapping
    public List<InventoryResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return inventoryService.listOwn(jwt.getSubject());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryResponse add(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody InventoryCreateRequest request) {
        return inventoryService.add(jwt.getSubject(), request);
    }

    @PatchMapping("/{inventoryId}")
    public InventoryResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID inventoryId,
                                    @Valid @RequestBody InventoryUpdateRequest request) {
        return inventoryService.update(jwt.getSubject(), inventoryId, request);
    }
}
