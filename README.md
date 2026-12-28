# RaktSetu AI

**Blood donation and supply coordination · College prototype**

> **Academic final-year project prototype.** AI training and evaluation used synthetic data. AI predictions are experimental. RaktSetu AI has not been clinically validated and must not be used for clinical or emergency decisions. Production use requires further validation and approval.

![React](https://img.shields.io/badge/React-TypeScript-087ea4)
![Spring Boot](https://img.shields.io/badge/Java-Spring%20Boot-6db33f)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-336791)
![FastAPI](https://img.shields.io/badge/Python-FastAPI-009688)

Hospitals, blood banks and donors need a shared way to coordinate requests, check availability and track fulfilment. RaktSetu AI brings these workflows into one role-based portal. Its objectives are to make availability easier to discover, make handoffs traceable and evaluate advisory planning methods on synthetic data.

## Features

| Area | What the prototype supports |
| --- | --- |
| Donor | Manage a donor profile and availability, respond to hospital invitations and view donation history. |
| Hospital | Manage profiles, submit blood requests, coordinate donor contact, review bank fulfilment and handle public assistance intake. |
| Blood bank | Manage inventory by blood group and component, process assignments and releases, record aggregate donation intake, and view bank-scoped stock, expiry and activity analytics. |
| Administration | Review account and organization verification, monitor platform activity and inventory, and inspect AI registry and assessment records. |
| Public Blood Search | Search published blood availability by location, blood group and component. Confirm availability with the provider. |
| Public Blood Assistance | Submit an assistance request to a participating hospital and use the issued tracking credentials to check its status. |
| Donor recognition | Review earned rewards and open printable donation certificates. |
| Account management | In-app notifications and delivery preferences, account recovery and account deletion requests. |
| Experimental AI | Synthetic shortage and inventory assessments, donor prioritization demonstrations and offline demand forecast experiments. Trained model activation is disabled. |

## Architecture

```mermaid
flowchart LR
    U["Public visitors, donors, hospitals, blood banks, admins"] --> F["React and TypeScript portal"]
    F -->|"HTTP /api"| B["Spring Boot and Spring Security"]
    B -->|"JPA"| DB[("PostgreSQL")]
    B -->|"Internal HTTP and service token"| AI["FastAPI synthetic assessments"]
    S["Offline synthetic experiments"] --> R["Local reports and artifacts"]
```

```mermaid
flowchart LR
    H["Hospital submits blood request"] --> BB["Blood bank reviews assignment"]
    BB --> L["Bank records release and updates inventory"]
    L --> T["Hospital reviews fulfilment"]
    H --> I["Hospital sends donor invitation"]
    I --> D["Donor responds"]
    D --> O["Hospital records donation outcome"]
```

```mermaid
flowchart LR
    P["Visitor submits public assistance request"] --> H["Participating hospital reviews intake"]
    H --> U["Hospital updates request status"]
    U --> V["Visitor checks status with tracking credentials"]
```

## Repository

| Path | Contents |
| --- | --- |
| [frontend](frontend/) | React, TypeScript, Vite, Tailwind CSS, Axios and UI tests |
| [backend](backend/) | Java 21, Spring Boot, Spring Security, Maven, JPA, SQL and service tests |
| [ai-service](ai-service/) | Python, FastAPI, uv, scikit-learn, synthetic fixtures and offline experiment scripts |
| [database](database/) | Schema dependencies and PostgreSQL migration guidance |
| [scripts](scripts/) | Windows dependency setup |
| [testing](testing/) | Test commands and accepted verification scope |

## Run locally

Use Java 21, Node.js 24 with npm, Python 3.14.4 with uv, PostgreSQL 18 and network access for dependencies on first install. Use **Persistent Mode** for normal local use on Windows.

```powershell
.\scripts\Install-RaktSetuDependencies.ps1
.\Start-RaktSetu.ps1 -Persistent
.\Stop-RaktSetu.ps1 -Persistent
```

On first launch, enter the administrator email, phone and password. The database and Windows-protected application secrets live under `%LOCALAPPDATA%\RaktSetu\Persistent`. Later launches reuse the database and credentials. See the [developer guide](docs/development.md#persistent-mode) for backup and restore.

[Fresh Mode](docs/development.md#fresh-mode) starts a new disposable prototype instance with a synthetic administrator. Run `.\Start-RaktSetu.ps1 -Fresh` when you need a clean test instance.

On the original Windows rehearsal machine, the existing demo launcher checks and clones its accepted baseline.

```powershell
./Start-RaktSetu.ps1 -Check
./Start-RaktSetu.ps1
```

The demo uses the existing synthetic baseline on `127.0.0.1:5435`. Enter credentials at the private prompts. Keep the startup terminal open and run `./Stop-RaktSetu.ps1` in a second terminal to shut down. The restricted demo clone is retained after shutdown.

## Verification and scope

The local handover records acceptance of the five development priorities within the isolated college-prototype scope. See [testing](testing/README.md) for the accepted scenarios and component test commands. See [architecture and API](docs/architecture.md) for roles, data relationships and safeguards.

The prototype uses role and ownership checks, password hashing, restricted database access and token-protected internal AI routes. The admin Experimental Intelligence panel in Persistent, Fresh and Demonstration modes evaluates only the embedded synthetic-v1 fixture. It never uses operational records. Persistent Mode starts with empty operational tables and keeps Python API documentation disabled. Trained inference remains unavailable. Real-world clinical validation, deployment hardening and operational monitoring remain future work. See [AI methodology](docs/ai-methodology.md).

## Developer

**Sanjeev Kumar Pandey**

Computer Science and Engineering — Artificial Intelligence and Machine Learning

Technocrats Institute of Technology Excellence, Bhopal

## License

Project license pending owner approval. Third-party dependencies retain their respective licenses.
