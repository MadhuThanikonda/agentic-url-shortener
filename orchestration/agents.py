"""Bounded specialist agents. Source templates are reviewed capabilities, not opaque LLM output."""
import hashlib, json, shutil, subprocess, sys, os, ast
from pathlib import Path
from .advisor import advise

ROOT = Path(__file__).resolve().parents[1]
FILES = ["shortener/__init__.py", "shortener/store.py", "shortener/api.py", "shortener/dashboard.html", "tests/test_service.py", "requirements.txt"]
FEATURE_FILES = FILES[1:5]

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def manifest(path):
    return {str(p.relative_to(path)):digest(p) for p in sorted(path.rglob("*")) if p.is_file() and "__pycache__" not in p.parts}

def write_json(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n")

def stage_version(dest, version):
    dest.mkdir(parents=True, exist_ok=True)
    for rel in FILES:
        source=ROOT/rel
        if version=="v1" and rel in FEATURE_FILES:
            source=ROOT/"templates/v1"/Path(rel).name
        target=dest/rel; target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source,target)

def requirements(run, context):
    scenario=context["scenario"]
    if scenario=="ambiguous" and not context.get("clarification"):
        return {"needs_input":"Does expiration mean explicit TTL per link or automatic expiry? Should expired links redirect or return 404?", "ambiguity":["expiration trigger","duration","HTTP behavior"]}
    normalized = {"intent":"Build transactional short links with click analytics" if scenario=="greenfield" else "Enhance existing URL shortener with optional per-link expiration",
            "acceptance":["Only HTTP(S) destinations", "Authenticated creation and analytics", "Atomic redirect counters"] + ([] if scenario=="greenfield" else ["Optional TTL: 1–31536000 seconds","Expired links return 404 without incrementing clicks", "Existing links remain non-expiring"]),
            "decision":context.get("clarification","Core scope, no expiration"),
            "assumptions":["SQLite single-node","No destination fetching","Synthetic demo data only"]}

    normalized["advisor"] = advise(normalized)
    return normalized

def plan(run, context):
    target="v1" if context["scenario"]=="greenfield" else "v2"
    return {"target":target, "tasks":[{"id":"design","depends":["plan"]},{"id":"implementation","depends":["design","change_approval"]},{"id":"tests","depends":["implementation"]},{"id":"security","depends":["implementation"]},{"id":"documentation","depends":["implementation"]},{"id":"release","depends":["tests","security","documentation","release_approval"]}],
            "rationale":"Isolate candidate changes; parallelize independent verification after implementation."}

def design(run, context):
    baseline=run/"baseline"
    if context["scenario"]!="greenfield":
        stage_version(baseline,"v1")
    return {"architecture":"FastAPI -> Store -> SQLite (WAL); browser -> HTTP API",
            "baseline_manifest":manifest(baseline) if baseline.exists() else {},
            "impacts":FEATURE_FILES if context["scenario"]!="greenfield" else FILES,
            "data_flow":"POST creates record; redirect atomically increments clicks; analytics reads record",
            "migration":"v1 reserves nullable expires_at; v2 activates it without rewriting existing rows",
            "risk":"Public redirects can be abused; auth on management endpoints; no remote fetching"}

def implementation(run, context):
    candidate=run/"candidate"
    if candidate.exists(): shutil.rmtree(candidate)
    if context["scenario"]!="greenfield":
        baseline=run/"baseline"
        expected=context["outputs"]["design"]["baseline_manifest"]
        if manifest(baseline)!=expected: raise ValueError("Baseline drift detected; replan required")
        shutil.copytree(baseline,candidate)
        for rel in FEATURE_FILES: shutil.copyfile(ROOT/rel,candidate/rel)
    else: stage_version(candidate,"v1")
    return {"manifest":manifest(candidate),"changed_files":FEATURE_FILES if context["scenario"]!="greenfield" else FILES, "target":context["outputs"]["plan"]["target"]}

def tests(run, context):
    candidate=run/"candidate"
    result=subprocess.run([sys.executable,"-m","unittest","discover","-s","tests","-v"],cwd=candidate, text=True,capture_output=True,timeout=45, env={**os.environ,"PYTHONDONTWRITEBYTECODE":"1"})
    log=run/"test.log"; log.write_text(result.stdout+result.stderr)
    if result.returncode: raise RuntimeError("Candidate tests failed; see test.log")
    return {"exit_code":result.returncode,"log_sha256":digest(log),"summary":result.stderr.strip().splitlines()[-4:]}

def security(run, context):
    candidate=run/"candidate"
    findings=[]
    for p in candidate.rglob("*.py"):
        tree=ast.parse(p.read_text())
        for node in ast.walk(tree):
            if isinstance(node,ast.Call) and isinstance(node.func,ast.Name) and node.func.id in ("eval","exec"):
                findings.append(f"{p.name}: dangerous dynamic execution")
    if set(manifest(candidate)) != set(FILES): findings.append("Unexpected candidate files")
    if findings: raise ValueError("; ".join(findings))
    return {"checks":["approved file allowlist","Python AST parses","no eval/exec calls"],"limitations":"Not a full SAST or dependency vulnerability scan"}

def documentation(run, context):
    path=run/"candidate-review.md"
    req=context["outputs"]["requirements"]
    path.write_text("# Engineering review\n\n"+req["intent"]+"\n\n## Acceptance criteria\n"+"\n".join("- "+x for x in req["acceptance"])+"\n\n## Change scope\n"+ "\n".join("- "+x for x in context["outputs"]["implementation"]["changed_files"])+"\n\n## Risks\n- Single-node SQLite.\n- Public redirect abuse requires production rate limiting.\n- Release is local only.\n")
    return {"artifact":path.name,"sha256":digest(path)}

AGENTS={f.__name__:f for f in (requirements,plan,design,implementation,tests,security,documentation)}
