# Architecture and API

React sends requests to Spring Boot. Spring Security applies JWT authentication, role checks and resource ownership or organization scope. Spring Data JPA persists application state in PostgreSQL. The internal FastAPI service processes synthetic fixtures and has no PostgreSQL connection.

| Actor | API area and access |
| --- | --- |
| Visitor | `/api/auth` for registration and authentication, `GET /api/inventory/available` for availability, and `/api/public/blood-assistance` for assistance intake and protected status lookup. |
| Donor | `/api/donors/me` for self-service profile data, with donor invitation and recognition routes governed by donor ownership. |
| Hospital | `/api/hospitals/me`, `/api/requests` and `/api/hospitals/me/blood-assistance` for organization-scoped requests, donor coordination and public intake. |
| Blood bank | `/api/blood-banks/me` with `/inventory`, `/requests` and `/releases` for its own stock, assignments and release history. |
| Administrator | `/api/admin` for verification, inventory oversight, monitoring and AI metadata or assessments. |
| Internal service | FastAPI `/healthz` for liveness. `X-Service-Token` protects model metadata, prediction and synthetic assessment endpoints. |

Spring controllers in [backend source](../backend/src/main/java/com/raktsetu/controller/) define methods and request bodies. Shared account and notification APIs enforce the signed-in user's scope.

## Data relationships

- Users own role profiles, notifications, account-security state and account lifecycle records.
- Hospitals own blood requests and donor contact requests. Blood bank assignments connect requests to banks and carry status history. Release lines record the stock contribution to fulfilment.
- Blood bank inventory is scoped to a bank and categorized by blood group and component.
- Donor profiles hold donation dates. Reward events support recognition and certificates.
- Public assistance participation, requests and events capture hospital routing and status history. Public lookup is scoped to the issued credentials.
- AI model, metric, prediction and training-run tables provide administrative records. Demand snapshots and weekly coverage assessments support experimental forecast data provenance.

## Security and privacy

Use an isolated database and distinguish the application login, schema owner and migration login. Supply DB, JWT and service credentials through the process environment. Limit CORS to the intended frontend origin. Use synthetic records for demonstrations and keep operational logs, evidence, exports and checkpoints local. Review the SQL grants and controller authorization before granting any additional privileges.
