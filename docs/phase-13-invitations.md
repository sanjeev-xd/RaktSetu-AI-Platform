# Phase 13 private onboarding

The pilot remains locked. Spring tests use the pilot profile in an isolated test context.
The normal Java entry point blocks that profile. Vite emits only a closed page in pilot
mode. Never enable the legacy registration controller alongside the invitation controller.

## Operator workflow after release approval

1. A verified, enabled admin independently checks the participant's email and phone.
   For hospitals and blood banks, confirm the organization and representative through
   a trusted channel before approval. The checkboxes record an operator assertion.
   No email or SMS provider verifies these claims automatically.
2. Under Users, enter the approved role, email and international phone number including
   the plus sign and country code. Confirm the checks and issue the invitation.
3. Send the single-use code privately to the verified email. Keep its ID for revocation.
   Do not include codes in URLs, screenshots, logs or support tickets. The code is shown
   once and expires in 24 hours. Revoke any previous unused invitation separately.
4. The participant supplies the code, matching identity and role, name, a unique
   password (12 characters minimum, 72 UTF-8 bytes maximum) and acknowledgement.
   They then log in normally. Account verification does not verify a hospital or bank
   profile, certify a donor or determine clinical eligibility.

## API and storage

| Method and path | Outcome |
|---|---|
| POST /api/admin/invitations | 201 with ID, code and expiry, no-store |
| DELETE /api/admin/invitations/{id} | 204 for successful revocation |
| POST /api/auth/register | Pilot accepts code, accepted and nested account only. Returns 201 without a token |

The binding digest covers a random 32-byte code, normalized email, phone and role.
Only the digest and audit metadata persist in the invitation table. Redemption and
account creation share a transaction. The server rechecks the issuer's account state.
Administrator self-registration is excluded. Protect administrator provisioning separately.

## Before activation

Phase 14 must provision an independent pilot database, restricted runtime and migrator.
Apply database/pilot/001_invitations.sql only after the users table, database marker
and roles exist. Verify PostgreSQL grants, rollback, expiry, concurrent attempts,
deletion and retention of user references. H2 exercises only the table definition.
Review consent and privacy notices separately from the pilot acknowledgement.
Confirm trusted proxy rate limits, account recovery and session storage before release.
Test the complete UI with isolated fixtures before accepting participants.
Keep the Phase 12 startup and frontend locks until a separate release review.
