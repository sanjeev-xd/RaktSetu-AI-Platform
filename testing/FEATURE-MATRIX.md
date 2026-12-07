# Feature verification matrix

This matrix maps live routes and controls to their API and storage. A route check covers navigation and rendering. It does not establish that every mutation in that view passed browser verification. Historical acceptance records apply to the previous rehearsal build.

## Current verification

| Check | Result |
| --- | --- |
| Spring offline tests with disposable H2 databases | 270 passed. Historical PostgreSQL profiles and live AI test classes were excluded from this run. |
| Frontend tests and production-mode build | 61 passed. The Fresh launcher also built the frontend with live API mode enabled. |
| FastAPI and offline experimental pipeline | 141 passed. |
| Original demo isolation checks | Two targeted launcher tests passed. The existing rehearsal server was not used for these checks. |
| Fresh PostgreSQL API smoke | Passed bank ownership and role checks, empty analytics, inventory, expiry-window totals, assignments, releases, intake replay, hospital opt-in, and all three synthetic Spring-to-FastAPI assessments. |
| Edge with a newly created Fresh PostgreSQL database | Passed public search, assistance submission and tracking, all four role logins, 43 sidebar views, persisted bank analytics, intake submission, and cross-bank empty state. No browser API responses returned a server error during this smoke run. |
| Hospital, blood bank and donor onboarding in Edge | Passed real input entry and signup for all three roles. Hospital and bank checks covered prefill, required-field validation, creation, reload persistence, forbidden writes before approval, in-browser administrator approval, and editing and reapproval. The donor check covered the setup state, profile submission and administrator approval. |
| Persistent Mode in Edge and PostgreSQL | Passed clean v1/v2 bootstrap, one-time administrator setup, three browser registrations and approvals, inventory, donation intake and a hospital request. After a complete shutdown and restart, all four accounts could log in, approval states and record IDs persisted, credential hashes stayed unchanged, and the administrator count remained one. |
| Persistent Mode shutdown and recovery | Passed owned-service shutdown, stale-marker recovery, offline backup, restore into a separate directory, and database equality checks after restore. PostgreSQL, Spring Boot and FastAPI logged clean shutdown. |

## Feature inventory

| Feature | Role | Frontend status | Backend status | Database integration | AI integration | Functional test result | Remaining limitations |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Landing, navigation, search shortcut, registration links | Public | Connected | Search routes through inventory API | Indirect via search | Donor ranking described as compatibility-based | Source mapped | Demo-only marketing counters remain isolated behind mock mode |
| Availability search, group/component/city/units | Public | Connected | Public inventory availability API | Verified, unexpired compatible stock | None | Frontend and inventory tests | Results are indicative and do not reserve stock |
| Register, sign in and account recovery | Public | Connected | Auth and recovery APIs | Users and account security state | None | Auth and recovery suites | Recovery during configured recovery period |
| Assistance hospital lookup and submission | Public | Connected | Public assistance APIs | Participation, requests and events | None | Assistance backend suites | Requires a verified participating hospital |
| Assistance tracking | Public | Connected | Token-scoped tracking API | Request and state events | None | Assistance backend suites | Tracking credentials required |
| Dashboard and sidebar | Donor | Connected | Profile and donor inbox APIs | Profile and invitations | Rule-based matching | Source mapped | Dashboard availability depends on profile and verification |
| Emergency invitations and accept/decline | Donor | Connected | Donor workflow API | Donor contact requests | Rules determine eligibility | Donor workflow frontend tests | Donation cooldown and eligibility apply |
| Profile and availability | Donor | Connected | Self-service profile APIs | Donor profile and review state | Matching input | Donor integration tests | Sensitive edits can require review |
| Donation history | Donor | Connected | Donor history API | Attributed donor outcomes | None | Source mapped | Historical records are donor-specific |
| Rewards and printable certificate | Donor | Connected | Rewards and certificate APIs | Donor reward events and completion | None | Backend rewards suite | Certificate is prototype recognition |
| Dashboard and request refresh | Hospital | Connected | Owned requests and matching APIs | Requests and eligible bank inventory | Rules | Source mapped | Average matching time and unscoped donor-count cards removed |
| New request and bank matching | Hospital | Connected | Request creation and fan-out | Requests, inventory and assignments | Rules | Bank assignment tests | Fan-out depends on compatible unexpired stock |
| Donor match and invitation | Hospital | Connected | Matching and donor workflow APIs | Donor profiles and contact requests | Rule-based assessment | Matching and workflow suites | Availability and access controls apply |
| Accepted donors and donation completion | Hospital | Connected | Donor workflow API | Outcomes, history and recognition | None | Backend workflow suites | Hospital outcomes are separate from bank intake |
| Request history, active requests and cancellation | Hospital | Connected | Request list and cancellation | Requests and assignment state | None | Request and assignment tests | Only owner can change a request |
| Request status and bank responses | Hospital | Connected | Request and bank-response APIs | Assignment and release history | None | Backend assignment tests | Response and release represent different steps |
| Profile create/edit | Hospital | Connected, including account prefill and setup state | Hospital profile API and authenticated account details | Hospital record and verification status | None | Edge create, save, reload, admin approval and reapproval passed | Coordinates entered manually; material edits require another review |
| Analytics and refresh | Hospital | Connected to owned requests | Reuses owned request API | Request status and history | Forecast disabled | Build and request integration tests | Status counts reflect the returned history |
| Assistance participation, intake and updates | Hospital | Connected | Hospital assistance APIs | Participation, tracking requests, events | None | Assistance backend suites | Only participating hospitals can receive requests |
| Dashboard | Blood bank | Connected | Own inventory API and links to request analytics | Inventory by owner | None | Inventory tests | Low stock uses a fixed threshold |
| Profile create/edit | Blood bank | Connected, including account prefill and setup state | Blood bank profile API and authenticated account details | Bank record and verification status | None | Edge create, save, reload, admin approval and reapproval passed | Approval required for operational actions |
| Inventory create/edit | Blood bank | Connected | Own inventory APIs | Batches, unit counts, expiry dates | None | Inventory tests | Counts represent current stock |
| Stock alerts | Blood bank | Connected | Uses inventory API | Current units and expiry dates | None | Inventory tests | Thresholds are rules |
| Hospital assignments and decisions | Blood bank | Connected | Own assignments and decisions | Assignments and status events | Rules for routing | Assignment and frontend tests | Accepting signals willingness to fulfil |
| Release confirmation and history | Blood bank | Connected | Release API and history API | Release headers, lines and batch updates | None | Assignment and frontend tests | Only the selected bank can record its release |
| Persisted inventory, expiry, assigned requests and releases | Blood bank | Connected with chart and empty states | Own analytics API | Scoped inventory, assignments and releases | Forecast disabled | H2 analytics scope and arithmetic passed | 30-day activity, current stock snapshot |
| Donation intake form and analytics | Blood bank | Connected after migration | Idempotent bank-local intake API | Phase 16 ledger | None | PostgreSQL replay and bank isolation passed. Edge form submission updated analytics. | Aggregate units from new records. Legacy bank attribution, stock adjustment, and corrections remain outside this workflow. |
| Direct public requests | Blood bank | Removed from live menu | No direct bank intake API | No direct bank queue | None | Mock gating unit test | The implemented public assistance route goes to hospitals |
| Dashboard, users/search and organization lists | Admin | Connected | Admin overview and listing APIs | User and organization data | None | Frontend and backend admin suites | The dashboard displays unavailable values on request failure |
| Verification and approve/reject | Admin | Connected | Admin verification API | Profiles and audit records | None | Verification tests | Donor decisions enforce revision checks |
| Inventory monitoring | Admin | Connected | Paginated admin inventory API | Verified bank inventory | None | Admin inventory tests | Read-only monitoring |
| Platform requests and analytics | Admin | Connected | Monitoring and analytics APIs | Requests and completion counts | None | Admin frontend/backend tests | Aggregates reflect stored state |
| Donations and recognition policy | Admin | Connected | Donation monitoring and rewards APIs | Donor outcomes and reward events | None | Rewards tests | Reward issuance follows approved policy |
| Audit logs | Admin | Connected | Admin audit API | Audit records | None | Admin tests | Only recorded administrative actions appear |
| Account deletion review | Admin | Connected | Lifecycle API | Lifecycle and audit events | None | Lifecycle backend suites | State-dependent review actions |
| AI models, metrics, training runs and prediction logs | Admin | Connected | Admin AI registry APIs | Model and experiment metadata | No trained activation | AI Admin tests | Registry metadata can be empty |
| Experimental capabilities and assessments | Admin | Connected | Spring internal client and FastAPI fixture routes | Fixtures run separately from operational data | Synthetic rules only | FastAPI suite | Advisory and experimental |
| Demand snapshot and coverage assessment APIs | Admin/internal | No standalone operational forecasting page | Coverage endpoints and recording services | Forecast provenance tables | Offline experiment only | Source mapped and AI tests | No validated operational forecasting workflow |
| Notifications inbox/read/read-all and preferences | All authenticated | Connected | Shared notifications and preference APIs | Notifications, preferences and receipts | None | Notification tests | Delivery channels are implementation-dependent |
| Settings and account deletion/recovery | Donor, hospital, blood bank | Connected | Account lifecycle APIs | Recovery restriction, state and history | None | Lifecycle tests | Admin deletion uses review policy instead of self-service |
| Sidebar, mobile menu, page search and logout | All authenticated | Connected | Authentication and session checks | Account state | None | Frontend auth tests | Mobile navigation exposes a role-specific subset |
| FastAPI health and protected model metadata/prediction | Internal | No public UI | Available with service-token checks | None | Model prediction returns `MODEL_NOT_READY` | FastAPI suite | No model activation |
| Fresh Mode dependency check and startup | Developer | PowerShell launcher | Starts scoped Spring/FastAPI instances | Local PostgreSQL 18 cluster | Synthetic only | Dependency check and full-stack smoke passed | ORM-generated prototype schema differs from reviewed historical migrations |
| Persistent Mode lifecycle and migrations | Local operator | Dedicated start and stop commands, browser on loopback | Owned-service supervisor and one-time administrator setup | Durable PostgreSQL 18 cluster, checksummed migrations, protected keys, offline backup and restore | Synthetic assessments disabled, model activation disabled | Edge restart, stale marker recovery and restored database verification passed | Windows only. Physical backup recovery requires compatible PostgreSQL and the same DPAPI profile. |
