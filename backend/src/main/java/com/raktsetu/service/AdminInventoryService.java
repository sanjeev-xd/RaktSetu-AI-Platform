package com.raktsetu.service;

import com.raktsetu.dto.admin.AdminInventoryResponse;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.repository.BloodBankInventoryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminInventoryService {
    private static final int MAX_PAGE_SIZE = 100;

    private final BloodBankInventoryRepository inventoryRepository;

    public AdminInventoryService(BloodBankInventoryRepository inventoryRepository) {
        this.inventoryRepository = inventoryRepository;
    }

    @Transactional(readOnly = true)
    public AdminPageResponse<AdminInventoryResponse> list(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Sort sort = Sort.by(Sort.Order.asc("expiryDate"), Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
        Page<BloodBankInventory> inventory = inventoryRepository
                .findAllByBloodBankProfile_VerifiedTrue(PageRequest.of(safePage, safeSize, sort));

        return new AdminPageResponse<>(
                inventory.getContent().stream().map(this::toResponse).toList(),
                inventory.getNumber(),
                inventory.getSize(),
                inventory.getTotalElements(),
                inventory.getTotalPages());
    }

    private AdminInventoryResponse toResponse(BloodBankInventory item) {
        return new AdminInventoryResponse(
                item.getId(),
                item.getBloodBankProfile().getName(),
                item.getBloodBankProfile().getCity(),
                item.getBloodGroup(),
                item.getComponent(),
                item.getAvailableUnits(),
                item.getExpiryDate(),
                item.getCreatedAt(),
                item.getUpdatedAt());
    }
}
