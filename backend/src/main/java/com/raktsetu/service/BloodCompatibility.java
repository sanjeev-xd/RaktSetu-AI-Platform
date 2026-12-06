package com.raktsetu.service;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;

import java.util.EnumSet;
import java.util.Set;

/** Conservative ABO/Rh matching filters for inventory discovery; they do not replace clinical testing. */
public final class BloodCompatibility {
    private BloodCompatibility() {}

    public static boolean isCompatible(BloodGroup recipient, BloodGroup donor, BloodRequestComponent component) {
        String recipientAbo = abo(recipient);
        String donorAbo = abo(donor);
        return switch (component) {
            case RBC -> rbcDonors(recipient).contains(donor);
            // Plasma ABO compatibility is the reverse of red-cell compatibility; Rh is not used for plasma.
            case PLASMA -> plasmaDonorAbos(recipientAbo).contains(donorAbo);
            // Strict group identity is a conservative platelet search rule; the blood bank makes final selection.
            case PLATELETS -> recipient == donor;
        };
    }

    private static Set<BloodGroup> rbcDonors(BloodGroup recipient) {
        return switch (recipient) {
            case O_NEGATIVE -> EnumSet.of(BloodGroup.O_NEGATIVE);
            case O_POSITIVE -> EnumSet.of(BloodGroup.O_NEGATIVE, BloodGroup.O_POSITIVE);
            case A_NEGATIVE -> EnumSet.of(BloodGroup.O_NEGATIVE, BloodGroup.A_NEGATIVE);
            case A_POSITIVE -> EnumSet.of(BloodGroup.O_NEGATIVE, BloodGroup.O_POSITIVE, BloodGroup.A_NEGATIVE, BloodGroup.A_POSITIVE);
            case B_NEGATIVE -> EnumSet.of(BloodGroup.O_NEGATIVE, BloodGroup.B_NEGATIVE);
            case B_POSITIVE -> EnumSet.of(BloodGroup.O_NEGATIVE, BloodGroup.O_POSITIVE, BloodGroup.B_NEGATIVE, BloodGroup.B_POSITIVE);
            case AB_NEGATIVE -> EnumSet.of(BloodGroup.O_NEGATIVE, BloodGroup.A_NEGATIVE, BloodGroup.B_NEGATIVE, BloodGroup.AB_NEGATIVE);
            case AB_POSITIVE -> EnumSet.allOf(BloodGroup.class);
        };
    }

    private static Set<String> plasmaDonorAbos(String recipientAbo) {
        return switch (recipientAbo) {
            case "O" -> Set.of("O", "A", "B", "AB");
            case "A" -> Set.of("A", "AB");
            case "B" -> Set.of("B", "AB");
            case "AB" -> Set.of("AB");
            default -> Set.of();
        };
    }

    private static String abo(BloodGroup group) {
        return group.name().replace("_POSITIVE", "").replace("_NEGATIVE", "");
    }
}
