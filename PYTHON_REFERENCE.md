# Relay — governed agentic delivery for a URL shortener

A runnable engineering prototype demonstrating controlled autonomy: a URL-shortening API, a small link-management UI, and a stateful delivery engine that builds and verifies release candidates in isolated workspaces.

**Design choice:** Python 3.12, FastAPI and SQLite keep the demo reproducible without a cloud account. AI assistance was used to build this prototype. Runtime specialist agents execute predefined, reviewable capabilities; an optional LLM adviser adds requirement critique. It is not a general-purpose autonomous coding agent.

## Quick start

Prerequisites: Python 3.12 (Linux/macOS/WSL for workflow locking), Git optional. 
```bash
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export RELAY_API_KEY=local-demo-key
uvicorn shortener.api:factory --factory --host 127.0.0.1 --port 8000
```

Open http://127.0.0.1:8000 for the link studio or /docs for the OpenAPI interface. Use the configured API key in the dashboard. For production generate a high-entropy secret instead of the demo key.

```bash
curl -X POST http://127.0.0.1:8000/api/links \
  -H 'X-API-Key: local-demo-key' -H 'Content-Type: application/json' \
  -d '{"destination":"https://example.com","alias":"demo2026","ttl_seconds":3600}'
curl -i http://127.0.0.1:8000/r/demo2026
curl -H 'X-API-Key: local-demo-key' http://127.0.0.1:8000/api/links/demo2026
```

| Endpoint | Purpose | Access |
|---|---|---|
| POST /api/links | Create random/custom code; optional TTL | API key |
| GET /r/{code} | Redirect and atomically count click | Public |
| GET /api/links/{code} | Destination, timestamps, click total | API key |
| GET /health | Database connectivity | Public |
| GET /docs | Generated OpenAPI | Public, local demo |

Alternative: `RELAY_API_KEY=local-demo-key docker compose up --build`. Container exposes only loopback and stores SQLite in a volume. Container build is provided but was not tested here.

## Demonstrate the agent workflow

```bash
python -m unittest discover -s tests -v
python -m orchestration.demo --directory runs/demo
```

The demo executes five runs: greenfield, brownfield with retry, ambiguous with replan, persistent test failure, and release rollback. It **simulates** reviewers using a labeled actor. It creates a JSON metrics report plus separate state, candidate, review, test logs and local release artifacts. Use a new run directory each time.

### Manual approval walkthrough
```bash
python -m orchestration.cli --run runs/manual start ambiguous
python -m orchestration.cli --run runs/manual advance
# Read the clarification prompt and choose supported behavior:
python -m orchestration.cli --run runs/manual clarify explicit-ttl-404 --actor reviewer
python -m orchestration.cli --run runs/manual advance
# Review runs/manual/state.json (requirements, plan, file impact, hashes)
python -m orchestration.cli --run runs/manual approve change_approval --actor reviewer
python -m orchestration.cli --run runs/manual advance
# Inspect candidate/, candidate-review.md, test.log; approve only if acceptable.
python -m orchestration.cli --run runs/manual approve release_approval --actor reviewer
python -m orchestration.cli --run runs/manual advance
python -m orchestration.cli --run runs/manual status
```

For independent human control, run these commands yourself. An actor label is not authentication. Before a release, `stop --actor reviewer` safely stops a run. To execute the generated service candidate, use `cd runs/manual/releases/revision-2` and invoke the same uvicorn factory command as above.

## Architecture

```mermaid
flowchart TD
  R[Requirements agent] --> P[Planning agent]
  P --> D[Design and impact agent]
  R --> Q{Clarification needed?}
  Q -->|Human input / new revision| R
  D --> A{Change approval}
  A --> I[Implementation agent]
  I --> T[Testing agent]
  I --> S[Security agent]
  I --> W[Documentation agent]
  T --> G{Release approval}
  S --> G
  W --> G
  G --> V[Local release and verify]
  V -->|Verification failure| B[Rollback / safe stop]
  V -->|Success| O[Versioned artifact]
```

The explicit dependency graph is in `orchestration/engine.py`. Agent stages have prerequisite completion gates, outputs, lineage hashes and persisted state. Testing, security and documentation run concurrently and synchronize at release approval. Candidate changes are scoped to an allowlist; a release manifest verifies artifact integrity. Promotion is local, never an automatic deployment to production.

## Scenarios and acceptance criteria

| Scenario | Requirements & implementation | Validation |
|---|---|---|
| Greenfield | Empty candidate → v1 API/store/UI; create, redirect, analytics | API contract, auth, collision, concurrent counters |
| Brownfield | v1 baseline → v2 optional TTL; impact analysis identifies API, store, UI and tests; reserved nullable DB column preserves prior records | Existing API behavior plus expiration test; transient failure retry demonstration |
| Ambiguous | "Make links temporary" → human clarifies per-link TTL and 404 behavior; upstream requirement revision invalidates plan and subsequent stages | Replanning event, new revision, approvals, full v2 suite |
| Persistent failure | Inject two test failures | No release; safe stop |
| Promotion failure | Inject failure after pointer switch | Restore previous pointer (or remove if none) |

## Optional AI requirement adviser

Because no model credentials are required for the reproducible demo, the offline requirements agent is rule-based. To enable a real language-model review, configure a trusted HTTPS OpenAI-compatible chat-completions endpoint and model:

```bash
export RELAY_ADVISOR_URL='https://YOUR-TRUSTED-ENDPOINT/v1/chat/completions'
export RELAY_ADVISOR_MODEL='YOUR-MODEL'
export RELAY_ADVISOR_KEY='YOUR-SECRET'
```

Run the workflow as usual. Only synthetic, normalized requirement text is sent. The adviser returns constrained risks/questions; it has no tools, cannot write code, and cannot override gates. Invalid or unavailable responses fall back to deterministic review. The active mode is recorded in state. **The external LLM path has not been tested against a live provider.**

## Repo structure

- `shortener/`: current v2 API, data access, web interface.
- `templates/v1/`: reviewed v1 capability templates.
- `orchestration/`: requirements, design, implementation, validation, state machine, CLI, demo.
- `tests/`: API and workflow regression suites.
- `docs/`: architecture, risks and actual local verification evidence.
- `.github/workflows/`: CI definition; see the repository Actions tab for the latest verified run.

Read [engineering review](docs/ENGINEERING.md) for decisions, metrics definitions and limitations, [review checklist](docs/REVIEW_CHECKLIST.md) for traceability, [OpenAPI schema](docs/openapi.json) for the API contract, [test results](docs/TEST_RESULTS.txt) and [live HTTP smoke results](docs/HTTP_SMOKE_RESULTS.txt) for verification, and [demo evidence](docs/DEMO_EVIDENCE.json) for actual synthetic execution results.

## Ownership and limitations

This is a prototype, not a production-ready service. Deterministic capability templates limit changes to known scenarios. Reviewers should reproduce tests, inspect all code and decide whether the scope meets the interview requirement. No internal assessment document or company data is included. No claim is made that the project was independently authored without AI.
