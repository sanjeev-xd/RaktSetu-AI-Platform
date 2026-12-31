# Persistent pilot signup codes

## Rollout

1. For a new pilot database, complete the base installation in database/pilot/plan.py first. For an existing pilot, leave the baseline and its recorded digest untouched.
2. Before deploying the API, run database/pilot/signup_codes.sql once on raktsetu_pilot. Use the existing migrator or an operator who can assume that role. If the migrator is closed and role switching is unavailable, the original Neon owner can run the same script when it owns both the database and pilot_meta. This path verifies the pilot marker, existing table ownership and identity trigger from the catalog and leaves the new table owned by neondb_owner. It does not change role memberships or enable logins. Keep both operator credentials out of the application. The script refuses another database and refuses to overwrite an existing table.
3. Check the results of the following query. Expected values are 250, true, true, false.

```sql
SELECT count(*) AS slots,
       has_table_privilege('raktsetu_pilot_app','pilot_meta.signup_codes','SELECT') AS can_read,
       has_column_privilege('raktsetu_pilot_app','pilot_meta.signup_codes','attempts','UPDATE') AS can_count,
       has_table_privilege('raktsetu_pilot_app','pilot_meta.signup_codes','INSERT,DELETE,TRUNCATE') AS excess
FROM pilot_meta.signup_codes;
```

4. Deploy the pilot API on the existing free service. During the initial cutover, previously issued in-memory codes need to be requested again. No historical counter is available to import. Check the provider's remaining free allowance before a large signup run.
5. To roll back, restore the prior API release and retain the table. Do not reset production data. The old release uses local counters. Avoid switching back and forth during active registration.

## Behaviour

The table holds 250 rolling 24-hour send reservations. Short transactions serialize reservations and attempts on slot 1. Email delivery occurs outside the transaction. A failed send consumes budget and invalidates only its own challenge. Successful verification consumes the code once, even if the subsequent account transaction fails. Account creation and its privacy receipt remain atomic.

Each email has a 60-second resend delay, a 10-minute expiry and five guesses per code. Verification tags are keyed with a domain-specific subkey derived from the existing signing secret. Rotating that secret invalidates outstanding codes. Expired tags are cleared during later OTP activity. No raw email address or code is written to the OTP table. The controller's additional process-local traffic limits remain in effect.

## Local verification

Run `python -B database/pilot/rehearse_pilot.py --workflows` on the development host with PostgreSQL 18. This uses a disposable database and synthetic records. Run `mvnw.cmd -o "-Dtest=SignupCodesTest,DirectSignupTest,PilotInvitationTest" test` in backend to cover state reuse, expiry, throttling, single-use verification and account creation.
