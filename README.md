# Relay — Java Agentic URL Shortener

A Java 21 / Spring Boot application and governed agentic engineering workflow. This is an AI-assisted take-home prototype; the focus is traceable software delivery, not an unrestricted coding bot.

## Architecture and technology

- Java 21, Spring Boot REST, Spring JDBC, PostgreSQL (H2 for zero-setup local tests).
- Spring AI ChatClient for optional, typed LLM reviews at requirements, planning and design stages. Offline mode uses deterministic reviewed capabilities and never needs an API key.
- Stateful Java dependency graph, file-scoped candidate creation, parallel testing/security/documentation, reviewer approval, revision invalidation, manifest validation and release rollback.
- JUnit 5, Mockito, Spring Boot MockMvc and PostgreSQL integration CI; OpenAPI/Swagger; Docker Compose.

```mermaid
flowchart TD
  R[Requirements + Spring AI] --> Q{Clarification needed?}
  Q -->|Human clarification / revised inputs| R
  Q -->|Normalized| P[Decomposition + Spring AI]
  P --> D[Design / impact + Spring AI]
  D --> A{Change approval}
  A --> I[Isolated Java candidate / scoped patch]
  I --> T[JUnit / Mockito / API tests]
  I --> S[Security and manifest gate]
  I --> W[Engineering documentation]
  T --> G{Release approval}
  S --> G
  W --> G
  G --> V[Verified local promotion]
  V -->|Failure| B[Rollback and safe stop]
  V -->|Success| O[Versioned release]
```

## Quick start

Prerequisites: JDK 21, Maven 3.9+, Linux/macOS/WSL for the workflow demo. In-memory H2 is the default to keep setup simple; production-like PostgreSQL is supported with Compose.

```bash
cd java-service
mvn -B clean package
export RELAY_API_KEY=local-demo-key
java -jar target/relay-2.0.0.jar
```

Open http://127.0.0.1:8080 for the UI, http://127.0.0.1:8080/swagger-ui.html for Swagger, or /v3/api-docs for generated OpenAPI. The demo API key is only for local use; configure a strong secret for real deployments.

```bash
curl -X POST http://127.0.0.1:8080/api/links \
 -H 'X-API-Key: local-demo-key' -H 'Content-Type: application/json' \
 -d '{"destination":"https://example.com","alias":"example01","ttlSeconds":3600}'
curl -i http://127.0.0.1:8080/r/example01
curl -H 'X-API-Key: local-demo-key' http://127.0.0.1:8080/api/links/example01
```

| API | Behavior |
|---|---|
| POST /api/links | Create a random or custom code; optional explicit expiration; authenticated |
| GET /r/{code} | Redirect and transactionally increment click counter; missing/expired link returns 404 |
| GET /api/links/{code} | Authenticated aggregate analytics |
| GET /health | Liveness |
| GET /v3/api-docs | OpenAPI contract |

For PostgreSQL, run in `java-service/` with Docker:
```bash
export RELAY_DB_PASSWORD='<choose a local database password>'
export RELAY_API_KEY='<choose a local API key>'
docker compose up --build
```

Direct database configuration: RELAY_DB_URL, RELAY_DB_USER, RELAY_DB_PASSWORD. H2 is ephemeral by default; PostgreSQL Compose uses a named persistent volume.

## Run all five workflow scenarios

From `java-service/`:
```bash
mvn -B package
java -jar target/relay-2.0.0.jar --spring.main.web-application-type=none --relay.command=demo --relay.run=runs/demo
```

Use a fresh run directory per demo. This runs actual Maven tests for the generated candidates and produces state JSON, audit events, test logs, review documents, release folders and report.json. Demo reviewer identities are explicitly simulated.

| Scenario | Execution |
|---|---|
| Greenfield | Build v1 Java candidate from reviewed sources, with URL creation and analytics; expiry disabled. |
| Brownfield | Stage v1 baseline, record impacted source and hashes, apply v2 expiry-policy Java patch, rerun API and unit tests; inject a transient retry. |
| Ambiguous | Ask human to define expiration behavior, preserve decision lineage, invalidate prior downstream work, replan and test v2. |
| Persistent verification failure | Exhaust bounded retries and block release. |
| Promotion failure | Restore prior release pointer or remove the new pointer; retain candidate artifacts. |

### Manual human approval

Use `java -jar target/relay-2.0.0.jar --spring.main.web-application-type=none` as the command prefix for each line below:
```text
--relay.command=start --relay.run=runs/manual --relay.scenario=ambiguous
--relay.command=advance --relay.run=runs/manual
--relay.command=clarify --relay.run=runs/manual --relay.choice=explicit-ttl-404 --relay.actor=reviewer
--relay.command=advance --relay.run=runs/manual
--relay.command=approve --relay.run=runs/manual --relay.gate=change_approval --relay.actor=reviewer
--relay.command=advance --relay.run=runs/manual
--relay.command=approve --relay.run=runs/manual --relay.gate=release_approval --relay.actor=reviewer
--relay.command=advance --relay.run=runs/manual
--relay.command=status --relay.run=runs/manual
```

Inspect the state and candidate/test logs before approving. The CLI trusts the local reviewer identity string; it is not an authentication mechanism. The stop command records a safe stop. If necessary, use `--relay.maven=/path/to/mvn` or RELAY_MAVEN to locate Maven. The source workspace defaults to the current directory (run from java-service).

## Enable live Spring AI integration (optional)

```bash
export OPENAI_API_KEY='<your own API key, never commit it>'
export RELAY_AI_MODEL_PROVIDER=openai
export RELAY_AI_MODEL=gpt-4o-mini
```

Run the workflow as usual. The requirements, plan and architecture agents invoke Spring AI ChatClient with a typed advice record (risks, questions, recommendations). Invalid, slow or unavailable model responses fall back safely. Model text remains advisory, never executes as a command or overrides human approval; implementation uses a constrained Java source capability rather than arbitrary model-written patches. Only synthetic requirement context is passed to the provider.

Live paid-provider requests require credentials and are not part of the offline test suite. Read [Java engineering review](java-service/ENGINEERING.md) for decisions, test approach, limits and production trade-offs.

## What to review

- `java-service/src/main/java/com/relay/link/`: REST controller, service, repository, policy.
- `java-service/src/main/java/com/relay/workflow/`: DAG, audit, model adviser, candidate runner, approval and rollback.
- `java-service/src/test/`: JUnit, Mockito and API integration tests.
- `java-service/templates/v1/`: reviewed baseline source capability.
- `.github/workflows/ci.yaml`: Java CI, including candidate demo, HTTP smoke checks and PostgreSQL integration.
- [Assessment coverage](java-service/REVIEW_CHECKLIST.md): requirement-to-implementation mapping.
- [Verification report](java-service/VERIFICATION.json): recorded scenario outcomes from the passing Java CI run.
- [GitHub Actions](https://github.com/MadhuThanikonda/agentic-url-shortener/actions): latest build and validation evidence.

The prototype was developed with AI assistance. It is a runnable engineering demonstration, not a production deployment. The engineering review records the implementation assumptions, failure controls and remaining production-hardening work.
