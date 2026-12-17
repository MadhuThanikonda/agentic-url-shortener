# Assessment coverage and demonstration checklist

| Engineering objective | Implementation and evidence |
|---|---|
| Requirements understanding | Requirements agent normalizes acceptance criteria. Ambiguous expiration intent blocks for human clarification. Optional typed Spring AI advice records risks, questions and recommendations. |
| Decomposition | Planning agent records dependency graph and target capability; architecture agent identifies affected source, schema assumptions and acceptance tests. |
| Codebase reasoning | Brownfield stages a v1 Java baseline, hashes all files, changes only the expiry policy, and verifies behavior with real Maven tests. |
| Stateful workflow | Persisted revision, node status, outputs and audit events; explicit DAG, parallel verification and synchronized release gate. |
| Controlled autonomy | Local reviewer approval before implementation and release; validated, revision-bound decisions; model never executes arbitrary code. |
| Testing and validation | Java unit and MockMvc tests, PostgreSQL integration, Maven candidate tests, HTTP and OpenAPI smoke checks in CI. |
| Failure handling | Transient retry, bounded retries, safe stop on persistent failure, atomic pointer switch and rollback; both failure paths included in the demo. |
| Replanning | Clarification increments the requirement revision and invalidates downstream outputs and stale approvals. |
| Traceability | SHA-256 event chain, file manifest, output hashes, review document, logs, local release metadata and recovery metrics. |
| Engineering outputs | Java application, PostgreSQL-compatible schema, Swagger, UI, Docker Compose, CLI, README and engineering review. |

## Reviewer walkthrough

1. Run the Java quick start and create a short link with the local API key.
2. Open the redirect, then inspect click analytics.
3. Run the manual ambiguous workflow. Read the requirements and change scope, provide clarification, approve the change, inspect candidate and logs, then approve release.
4. Run the five-scenario automated demo and examine report.json plus each state.json.
5. Observe that the two intentional failure cases do not promote a candidate; confirm rollback and audit flags.
6. Review the [engineering design and production limitations](ENGINEERING.md).
7. See [actual scenario verification](VERIFICATION.json) and [GitHub Actions](https://github.com/MadhuThanikonda/agentic-url-shortener/actions).

## Scope statement

This is a controlled engineering prototype. AI-assisted development and an optional Spring AI model adviser are part of the design. The repeatable offline agent workflow uses reviewed source capabilities; it does not grant an LLM authority to run arbitrary patches. Live provider execution needs a credential supplied by the reviewer. Demo approval identities are simulated, and production deployment, security hardening and incident SLOs are outside the demonstrated scope.
