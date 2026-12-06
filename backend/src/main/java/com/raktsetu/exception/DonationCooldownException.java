package com.raktsetu.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class DonationCooldownException extends ResponseStatusException {
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);
    private final LocalDate nextEligibleDate;

    public DonationCooldownException(LocalDate nextEligibleDate) {
        super(HttpStatus.CONFLICT, "You cannot mark yourself available until " + nextEligibleDate.format(DISPLAY_DATE) + ".");
        this.nextEligibleDate = nextEligibleDate;
    }

    public LocalDate getNextEligibleDate() {
        return nextEligibleDate;
    }
}
