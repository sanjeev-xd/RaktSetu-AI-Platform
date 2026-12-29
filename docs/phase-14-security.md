# Phase 14 pilot security and storage

The pilot remains closed. The new scripts are for an independent PostgreSQL 18 project.
No pilot credentials belong in a frontend build, shared terminal history or source tree.

## Rehearsal

Run `python -B database/pilot/rehearse_pilot.py` on a Windows workstation with
PostgreSQL 18 installed. This accepts no external target. It starts a fresh loopback
cluster, verifies its data directory and uses random credentials. The custom-format
dump contains synthetic rows only. The temporary cluster and archive are removed
after the rehearsal. The rehearsal checks rollback, grants, one-time admin setup,
blocked writes, a consent receipt and a restore into a second disposable database.
It does not establish Neon privileges, backup encryption or real-world recovery time.

## Operator sequence for a separately approved deployment

1. Identify the new pilot project independently in the provider dashboard. Confirm
   its plan, region, endpoint and database owner. Use a direct connection with
   hostname and CA verification. Do not clone demo data or use a local operational
   database. The SQL checks database-level markers and visible role collisions.
   It cannot verify provider project identity by itself.
2. On the empty raktsetu_pilot database run database/pilot/provision.sql as owner
   with psql -X and ON_ERROR_STOP enabled. Both new roles start with NOLOGIN.
   Provision unique credentials privately. Grant login to the migrator for setup.
   Never grant the application ownership, role membership or a migration password.
3. Generate the initial SQL using python -B database/pilot/plan.py. Check generator
   success before passing the UTF-8 output to psql as raktsetu_pilot_migrator.
   This is a one-time installation. The generated transaction includes both numbered
   pilot scripts, the baseline and adapted runtime grants. Never run the numbered
   files separately. Run the generator with --verify for read-only checks.
   A recorded digest checks installation history. It cannot detect every schema drift.
4. Confirm the administrator's identity independently. Supply PILOT_ADMIN_EMAIL,
   PILOT_ADMIN_PHONE in international format and PILOT_ADMIN_BCRYPT (cost 12)
   through a transient, private psql process environment. Run bootstrap.sql as
   migrator once. Keep statement logging and command echo off for personal data.
   Close the migrator login after verification. Keep runtime login disabled until
   release approval and a separate review of the application startup locks.
5. Before real data, require access-controlled encrypted backups with separate keys,
   a defined retention schedule and a successful independent restore. A restored
   copy needs database-level grants and markers reviewed separately. Revoke access
   on incidents, rotate affected credentials and retain prior encryption keys
   securely until dependent records and backups expire. Never restore over live data.

## Data boundaries

- Pilot browser tokens are memory-only. Reload signs the browser out. JWT lifetime
  is capped at 15 minutes. A copied JWT may remain valid until expiry or revocation.
- Inventory availability and assistance routes require login in pilot. Existing
  public demo behavior is separate. Check role-specific data visibility before release.
- The pilot requires a separate positive acknowledgement of pilot-privacy-v1.
  A receipt is written in the same transaction as the account. It covers account
  use only. Donor contact sharing and clinical or AI training use are separate.
- Monitor failed issuance and redemption without logging payloads. Purge expired
  unused invitations only under an approved retention policy. Account closure
  does not erase foreign-key references automatically. Define deletion, retention
  and operator contact processes before inviting participants.
- Names and contact fields remain readable to authorized database roles. These
  controls do not provide field-level encryption for every record. Do not collect
  patient information. No third-party compliance or production approval is implied.
- A pilot application role cannot create administrators or rewrite user roles,
  email or phone. Any future identity update needs a separately verified workflow.
  Activation and training tables have restricted write privileges. Keep the
  independent AI review and activation lock in place.

## Rollback

Leave existing sites and databases unchanged. Failed initial migrations roll back
as a unit. If verification fails, isolate the new project and leave logins closed.
Do not reset active databases, delete records or use demo credentials for recovery.
