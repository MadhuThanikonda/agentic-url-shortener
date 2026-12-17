# Java engineering review

## Design decisions
- Controller, service and repository layers separate transport, business rules and persistence. PostgreSQL is the durable target; H2 enables zero-infrastructure tests.
- Unique database keys enforce alias collision detection. The redirect transaction updates a click counter only if the record is unexpired, then reads its destination. No remote destination fetching or personal visitor tracking occurs.
- Directed dependency graph: requirements → plan → design → change gate → implementation → parallel tests, security and docs → release gate → verified promotion. Agent outputs and decision hashes are persisted. The actor label records local reviewer intent, not authenticated identity.
- Spring AI ChatClient returns a validated typed record for requirement, planning and architecture advice. The model cannot invoke tools or change files. The offline mode is deterministic to keep tests reproducible; no claim is made that the offline engine synthesizes arbitrary code.
- Candidate source creation copies a controlled project tree; the brownfield action updates only ExpiryPolicy.java after checking its baseline manifest. The v1 schema reserves the nullable expiry field, avoiding a destructive database migration.
- Candidate JVM builds run actual Maven/JUnit tests with a timeout, separate directory and removed application/model secrets. This is a bounded subprocess, **not** a hardened security sandbox.
- All release approvals bind to predecessor output hashes and revision. Promotion verifies manifests and evidence hashes, then atomically switches a local release pointer with recovery intent persisted first.
- SHA-256 event chaining provides basic tamper evidence, not signed/externally anchored audit logging.

## Verification plan
JUnit/Mockito tests cover URL validation, collision bounds, authenticated API creation, redirect, analytics, atomic concurrent increments, expiry, missing records, DAG approvals, replanning, retry, rollback, evidence drift and safe stop. Workflow unit tests stub the candidate process; the separate CI workflow demo builds and tests actual candidates via Maven. CI also exercises the Java API on a PostgreSQL service. See GitHub Actions for actual outcomes; a CI definition is not itself evidence of success.

Reports contain success rate, retry-run rate, rollback-run rate, mean recovery duration and mean end-to-end latency. The scenario suite intentionally injects faults, so numbers are demonstration observations, not production incident MTTR or SLOs.

## Limits and trade-offs
| Risk | Current control | Production follow-up |
|---|---|---|
| Shared API key | Constant-time comparison, deny if unset | OAuth/RBAC, per-user link ownership |
| Redirect abuse | HTTP(S) validation, no fetching | Reputation checks, reporting, rate limits |
| Data durability | PostgreSQL volume, database constraints | Managed HA database, backup and migrations |
| Untrusted AI | Typed advice, cap, timeout, no tools | Model gateway, redaction, evals |
| Security | Path allowlist, hashes, gates | SAST/SCA, full sandbox, external audit sink |
| Audit identity | Local actor label and hash chain | Authenticated approvers, signed events |
| Scope | Versioned reviewed v1/v2 capability | Generalized patch production, test isolation |
| Release | Atomic pointer and rollback | Backed-up production deployment and migration rollback |

A live model call requires a valid provider credential and is not asserted by offline CI. Docker deployment and load testing are separate validation tasks. This is an interview prototype, not a hardened general-purpose agent execution platform.
