# Engineering review

## Component responsibilities
- FastAPI separates HTTP validation and API-key authorization from persistence.
- Store creates cryptographically random codes and enforces uniqueness with a database primary key. Redirect increments are one atomic SQL statement and expired records are never incremented. SQLite WAL allows concurrent reads with serialized writes.
- The dashboard is a lightweight client that never stores the API key in local storage.
- Requirements agent normalizes scope, captures assumptions and asks a blocking clarification for ambiguous intent. Optional model adviser can critique risks but has no execution authority.
- Plan and design agents identify dependencies, impact surface, schema evolution and verification criteria. Implementation agent populates an isolated candidate using versioned capability templates; brownfield updates only scoped files and checks for baseline drift.
- Three validation agents run in parallel. Test code is executed in a candidate cwd via a bounded subprocess, security validates file allowlist and static AST, documentation records scope and criteria.
- Human approvals bind to the run revision and relevant output hashes. Release gate additionally binds to all candidate bytes; promotion refuses a changed candidate. Pointer changes use atomic replacement with recovery intent written first.

## State and governance
A run directory contains state.json (node status, outputs, event ledger, attempts, revision), candidate artifact directory, baseline for brownfield, test log, candidate-review.md and immutable-by-convention release copies. A filesystem lock prevents concurrent CLI mutations. Each audit event is chained to its predecessor by SHA-256. This detects ordinary event tampering but is not a signed or externally anchored audit trail; a privileged writer could edit both state and chain. No external deployment rights are granted.

A clarification invalidates the downstream graph and increments revision; prior output hashes and human decision remain in the event ledger. At most two attempts are made per agent in one uninterrupted dispatch. When retries exhaust, artifacts remain for review and workflow safe-stops. Interrupted agents rerun locally on resume; interrupted promotion restores prior pointer. The model adapter has a ten-second network timeout and never follows redirects. No generated code from the network is run.

## Metrics
- Success rate: released runs / total demo runs.
- Retry run rate: runs involving retries / total runs.
- Rollback run rate: runs rolling back a release pointer / total runs.
- Mean recovery duration: elapsed retry-to-success dispatch or rollback restoration duration (not actual incident MTTR).
- End-to-end latency: wall time from run creation to terminal event, including approvals when run manually.
The included five-run results intentionally inject two unrecoverable faults; do not interpret the resulting success rate as operational reliability.

## Risk and trade-offs
| Risk | Implemented control | Production follow-up |
|---|---|---|
| Alias collision | Unique key, bounded retry | Distributed key allocation, idempotency |
| Lost clicks | Atomic update, concurrency regression test | Durable event ingestion or distributed DB |
| Unsafe redirect destination | HTTP(S) only, disallow credentials, backslash and whitespace | Abuse reporting, URL reputation, destination policy, throttling |
| Management API access | Shared secret with constant-time comparison | OAuth/RBAC, secret rotation, per-owner analytics |
| Unsafe agent action | Fixed file capability allowlist, gates and manifests | Container isolation, least privilege, signed attestations |
| Failed release | Atomic local pointer, persisted rollback intent | External deployment simulation, backups, tested database migrations |
| AI output / confidentiality | Fixed JSON schema, no execution, synthetic data only | Managed model gateway, content policy and redaction |
| Dependency vulnerabilities | Exact direct package pins and CI | Lock transitive dependencies, SCA and SBOM |
| Audit alteration | Linked per-event hashes, local lock | External append-only storage and signed reviewer identity |
| SQLite outage or overload | WAL, health check, bounded DB timeout | Managed database, observability, retries and SLO |
| Generated templates versus arbitrary engineering | Small reviewed capabilities, deterministic behavior | Introduce sandboxed patch-producing agents, diff approval, independent testing |

## Scope limitations
Linux/macOS/WSL locking is required for the agent CLI; local development API works elsewhere. The prototype models a brownfield system with a checked-in v1 baseline, not an arbitrary external codebase; the v1 DB reserves a nullable expiry field. Source-based tests are trusted; subprocess is time-bounded but not a security sandbox. Restart budget is per dispatch, not globally persisted across repeated crashes. The actor string records intent, not authenticated identity. The state file itself is not fully hash-bound to the ledger. The release pointer represents a local artifact, not live infrastructure. The workflow supports three predefined scenarios and one clarified expiry contract. No model credentials were provided, so actual model calls, Docker deployment, load tests and production security scans have not been verified. The GitHub Actions Verify workflow completed successfully on the initial published implementation; consult Actions for the latest run.

## Review questions
1. Why is a dependency graph better than a fixed list? Independent verifiers can run concurrently and synchronize before release.
2. How do you prevent stale work? Clarification creates a new revision; implementation checks baseline hashes and promotion checks candidate hashes.
3. Why use a database update instead of read-modify-write for click counts? SQLite updates atomically and prevents lost increments.
4. What makes autonomy controlled? Reviewable capabilities, fixed permissions, signed-in-user review still needed, explicit gates and safe-stop behavior.
5. Why is the prototype not production-grade? Shared API key, local audit and release, no rate limiter, no hardened sandbox, bounded domain model.
