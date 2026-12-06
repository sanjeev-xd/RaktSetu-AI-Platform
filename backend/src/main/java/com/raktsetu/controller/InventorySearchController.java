package com.raktsetu.controller;

import com.raktsetu.dto.request.BloodBankMatchResponse;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.service.BloodBankInventoryService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/inventory")
public class InventorySearchController {
    private final BloodBankInventoryService inventoryService;

    public InventorySearchController(BloodBankInventoryService inventoryService) { this.inventoryService = inventoryService; }

    @GetMapping("/available")
    public List<BloodBankMatchResponse> available(@RequestParam BloodGroup group,
                                                 @RequestParam BloodRequestComponent component,
                                                 @RequestParam @Positive int units,
                                                 @RequestParam @NotBlank String city) {
        return inventoryService.searchAvailable(group, component, units, city.trim());
    }
}
