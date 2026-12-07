# Database assets

[Persistent Mode](../docs/development.md#persistent-mode) applies the standalone [versioned migrations](migrations/) on a dedicated local cluster. Never apply those files on top of the historical rehearsal schema.

Reviewed schema and historical migration SQL are in [backend/scripts](../backend/scripts/). Spring's development profile validates the schema during startup. Use PostgreSQL 18 on a dedicated loopback instance (port 5435 for the existing rehearsal). Use a separate database, a least-privilege application login, a migration login and a schema owner. The accepted rehearsal uses an external migrated baseline. [Fresh Mode](../docs/development.md#fresh-mode) provides a separate prototype bootstrap. The historical initializer is retained locally and excluded because it embeds a fixed development credential.

## Migration dependencies

This order describes schema dependencies. Historical files are target-specific and may assume an existing database, grants, schema or roles. Select the applicable variant after inspecting the isolated target. In particular, `*-restore-*` scripts and verification or inspection files are tied to specific checkpoints.

1. Phase 2 users, then Phase 4 role profiles and registration constraints.
2. Phase 5 requests and inventory, then Phase 6 donor contact and Phase 4 invitation snapshots that extend that workflow.
3. Phase 7 notifications and Phase 8 audit, followed by Phase 9 AI registry. The Phase 9.3 coverage base must precede the source-version migration. Demand snapshots reference the request schema and have separate grants.
4. Phase 10 bank assignments, then Phase 10.1 release and fulfilment. Review the temporary reference grants and cleanup scripts applicable to the same target. The two historical Phase 10.1 scripts contain a local path marker in the data-directory guard. For an authorized, matching rehearsal, substitute the independently verified isolated PostgreSQL data directory in a local copy before reviewing or running the script. Keep the equality check and the other guard conditions in place.
5. Phase 11 donor ownership and verification, Phase 12 rewards, Phase 13 notification preferences, then Phase 14 account lifecycle and account security state.
6. Phase 15 public assistance requires the earlier tables and dedicated roles. The guarded rehearsal entry point includes its table and verification scripts. Keep its database and port guards intact.
7. [Phase 16](../backend/scripts/phase16-bank-donation-intake.sql) adds the bank-owned donation intake ledger. Apply it once as the schema owner on an authorized, isolated database with `psql -X -h 127.0.0.1 -p <isolated-port> -d <isolated-db> -U <schema-owner> -v app_role=<runtime-role> -f backend/scripts/phase16-bank-donation-intake.sql`. Fresh Mode applies it automatically to its own cluster. Existing environments retain inventory, request and release analytics until the ledger migration is applied. Historical hospital donor outcomes cannot be backfilled as bank collections.

Use `./Start-RaktSetu.ps1` on the original demonstration host to clone the already migrated rehearsal source. See [local development](../docs/development.md) for configuration.
