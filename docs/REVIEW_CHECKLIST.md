# Review checklist

| Evaluation area | Evidence / demonstration |
|---|---|
| Requirements understanding | The requirements agent identifies ambiguity, acceptance criteria and assumptions; CLI blocks for clarification. |
| Task decomposition | Graph and stage outputs in state.json; plan defines ordered dependencies. |
| Brownfield reasoning | v1 baseline manifest, scoped file impacts, v2 expiration and preserved non-expiring records. |
| Stateful orchestration | Explicit DAG, persisted node states, parallel verification, approval checkpoints and release manifest. |
| Human oversight | Manual CLI workflow with named reviewer; clearly labeled simulated reviewers in automated demo. |
| Replanning | Clarification creates new requirement revision and invalidates downstream approvals. |
| Reliability and controlled failure | Bounded retry, failed-validation safe stop, pointer rollback and recovery metrics. |
| Engineering outputs | API, SQLite schema and atomic updates, web interface, exported OpenAPI schema, tests and engineering documentation. |
| Validation and security | Input constraints, API key, candidate file allowlist, evidence integrity verification, tests and documented security limitations. |
| Release readiness | Local verified versioned artifact, Docker/CI definitions, runbook, explicit production gaps. |

No internal assessment material is embedded. The engine intentionally operates on approved source capabilities, rather than unrestricted autonomous code synthesis. The model adapter is optional and advisory only. Do not represent this design as a production deployment, a hardened execution sandbox or an independently authored implementation. Review the actual code and rerun the demos before presenting it.
