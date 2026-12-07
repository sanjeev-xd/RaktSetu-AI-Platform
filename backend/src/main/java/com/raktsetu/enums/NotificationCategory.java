package com.raktsetu.enums;

public enum NotificationCategory {
    EMERGENCY_REQUESTS(UserRole.DONOR, "Emergency blood requests", "New emergency requests and emergency invitations."),
    DONATION_INVITATIONS(UserRole.DONOR, "Regular donation invitations", "New invitations from hospitals."),
    ELIGIBILITY_REMINDERS(UserRole.DONOR, "Donation eligibility reminders", "Reminders about the end of your donation cooldown."),
    REWARD_REMINDERS(UserRole.DONOR, "Rewards and benefit reminders", "Optional reminders about existing rewards and benefits."),
    ANNOUNCEMENTS(null, "General announcements", "General news and platform announcements."),
    INVENTORY_REMINDERS(UserRole.BLOOD_BANK, "Optional inventory reminders", "Nonessential reminders about inventory."),
    ESSENTIAL(null, "Essential notifications", "Account security, verification, active requests, commitments, assignment and release updates, and transaction receipts.");

    private final UserRole role;
    private final String label;
    private final String description;

    NotificationCategory(UserRole role, String label, String description) {
        this.role = role;
        this.label = label;
        this.description = description;
    }

    public boolean appliesTo(UserRole recipient) { return role == null || role == recipient; }
    public boolean mandatory() { return this == ESSENTIAL; }
    public String label() { return label; }
    public String description() { return description; }

    public static NotificationCategory forType(NotificationType type) {
        return switch (type) {
            case EMERGENCY_BLOOD_REQUEST, EMERGENCY_DONOR_INVITATION -> EMERGENCY_REQUESTS;
            case DONOR_CONSENT_REQUEST -> DONATION_INVITATIONS;
            case DONOR_ELIGIBILITY_REMINDER -> ELIGIBILITY_REMINDERS;
            case DONOR_BENEFIT_EXPIRY_REMINDER -> REWARD_REMINDERS;
            case GENERAL_ANNOUNCEMENT -> ANNOUNCEMENTS;
            case OPTIONAL_INVENTORY_REMINDER -> INVENTORY_REMINDERS;
            default -> ESSENTIAL;
        };
    }
}
