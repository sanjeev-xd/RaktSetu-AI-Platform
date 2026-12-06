package com.raktsetu.repository;

import com.raktsetu.entity.BloodBankRequestAssignmentEvent;

import java.util.UUID;

/** Append-only event persistence API. */
public interface BloodBankRequestAssignmentEventRepository {
    BloodBankRequestAssignmentEvent insert(BloodBankRequestAssignmentEvent event);
    long countByAssignment_AssignmentId(UUID assignmentId);
    long count();
}
