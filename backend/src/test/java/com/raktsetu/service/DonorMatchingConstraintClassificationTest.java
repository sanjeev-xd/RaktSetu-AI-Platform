package com.raktsetu.service;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DonorMatchingConstraintClassificationTest {
    @Test
    void extractsExactInvitationAndSnapshotConstraintNamesSeparately() {
        assertEquals("uk_donor_contact_request_pair", DonorMatchingService.constraintName(
                integrityFailure("uk_donor_contact_request_pair")));
        assertEquals("uq_ai_donor_response_examples_contact", DonorMatchingService.constraintName(
                integrityFailure("uq_ai_donor_response_examples_contact")));
        assertEquals(true, DonorMatchingService.matchesConstraint(
                integrityFailure("PUBLIC.UK_DONOR_CONTACT_REQUEST_PAIR_INDEX_9"),
                "uk_donor_contact_request_pair"));
    }

    @Test
    void doesNotClassifyOtherIntegrityFailuresAsDuplicates() {
        assertEquals("ck_ai_donor_response_examples_units",
                DonorMatchingService.constraintName(integrityFailure("ck_ai_donor_response_examples_units")));
        assertNull(DonorMatchingService.constraintName(new DataIntegrityViolationException("unidentified failure")));
        assertEquals(false, DonorMatchingService.matchesConstraint(
                integrityFailure("ck_ai_donor_response_examples_units"), "uq_ai_donor_response_examples_contact"));
    }

    private DataIntegrityViolationException integrityFailure(String constraint) {
        var hibernateFailure = new ConstraintViolationException("constraint failure",
                new SQLException("constraint failure"), constraint);
        return new DataIntegrityViolationException("database integrity failure", hibernateFailure);
    }
}
