package com.raktsetu.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public record DonorRewardPolicy(boolean certificates, int points, int milestone,
                                boolean assistance, int reminderDays) {
    public DonorRewardPolicy(
            @Value("${app.rewards.certificates:false}") boolean certificates,
            @Value("${app.rewards.points:0}") int points,
            @Value("${app.rewards.milestone:0}") int milestone,
            @Value("${app.rewards.assistance:false}") boolean assistance,
            @Value("${app.rewards.reminder-days:-1}") int reminderDays) {
        if (points < 0 || milestone < 0 || reminderDays < -1) {
            throw new IllegalArgumentException("Invalid donor rewards policy");
        }
        this.certificates = certificates;
        this.points = points;
        this.milestone = milestone;
        this.assistance = assistance;
        this.reminderDays = reminderDays;
    }
}
