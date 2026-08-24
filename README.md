# Ryokai Backend 🚀

Welcome to the **Ryokai Backend** modular monolith system. This repository contains the core services, security configurations, database migrations, and monitoring configurations that power the Ryokai platform.

---

## 📖 Navigation Portal

The technical documentation for the Ryokai Backend is fully modularized. Use the links below to explore the specifications:

*   🏗️ **[Architecture Overview](docs/architecture.md)** — Core layers, package dependencies, and architectural constraints.
*   🧭 **[Architecture Principles](docs/architecture-principles.md)** — The 9 core principles guiding all architectural decisions.
*   📜 **[Architecture Decision Records (ADRs)](docs/adr/README.md)** — History of architectural decisions and their justifications.
*   🧬 **[Domain Model & Entity Catalogue](docs/domain.md)** — Tri-modal workspace rules, ERDs, and entities.
*   🛡️ **[Security Architecture](docs/security.md)** — Spring Security 6 filter chain, RBAC role-priority, rate limiting, and audits.
*   🔌 **[API Reference Catalogue](docs/api.md)** — Complete endpoint inventory, HTTP verbs, permissions, and DTO schemas.
*   🔄 **[Workflows & Sequence Diagrams](docs/workflows.md)** — Flowcharts, state machines, and sequence diagrams.
*   🛠️ **[Operations Runbooks](docs/operations.md)** — Configuration reference, logging lifecycles, and runbooks.
*   👁️ **[Observability & Monitoring](docs/observability.md)** — OpenTelemetry, Prometheus, Grafana, Loki, and Tempo stack setup.
*   🧪 **[Developer Guide & Onboarding](docs/developer-guide.md)** — Environment setup, local testing guidelines, and exceptions catalog.
*   🚀 **[Architecture Evolution Roadmap](docs/future-architecture.md)** — Completed, current, and strategically planned milestones.

---

## 🛠️ Technology Stack

| Component | Technology | Version | Scope / Notes |
| :--- | :--- | :--- | :--- |
| **Language** | Java | 21 LTS | Core Runtime |
| **Framework** | Spring Boot | 4.0.1 | Application Framework |
| **Security** | Spring Security | 6.x | Authentication & Authorization |
| **ORM / JPA** | Hibernate / Spring Data | 6.x | Relational Persistence |
| **Database** | PostgreSQL | 15+ | Production Data Store (JSONB for audits) |
| **Migration** | Flyway | 10.x | 55 versioned migration scripts |
| **WebSocket** | Spring STOMP | 3.2.x | Real-time task updates & notifications |
| **Rate Limiting** | Bucket4j + Caffeine | 8.x | Multi-layer token bucket rate limiter |
| **Async** | Spring @Async | 3.2.x | Async thread pools with MDC propagation |
| **JWT** | JJWT | 0.12.6 | HS256 dual-key (access + refresh) |
| **Build Tool** | Maven | 3.9+ | Google Java Format (Spotless) + ArchUnit |

---

## 🚀 Quick Start (Local Setup)

To spin up the application locally, follow these steps:

1.  **Clone the Repository**:
    ```bash
    git clone https://github.com/lokeshh67/Ryokai_backend.git
    cd Ryokai_backend
    ```
2.  **Environment Variables**:
    Create a `.env` file in the `ryokai` directory (see [ryokai/.gitignore](ryokai/.gitignore)) with the following keys:
    ```env
    # Database
    SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/ryokai
    SPRING_DATASOURCE_USERNAME=postgres
    SPRING_DATASOURCE_PASSWORD=yourpassword
    
    # GitHub App Integration
    GITHUB_APP_ID=your_app_id
    GITHUB_APP_PRIVATE_KEY=base64_pem_key
    GITHUB_WEBHOOK_SECRET=your_webhook_secret
    ```
3.  **Run with Maven**:
    ```bash
    cd ryokai
    ./mvnw spring-boot:run
    ```

---

## 🤝 Contribution & Revision Guidelines

We adhere strictly to our **Working Agreement on Baseline Lock (v1.5.0)**:
1.  **Implementation First**: Documentation updates must accompany code changes in the same Pull Request.
2.  **No Speculative Docs**: Do not write documentation-only architectural changes.
3.  **Code Priority**: The code is the source of truth; if there is a discrepancy, code overrides docs until docs are updated.
