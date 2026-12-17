"""Resumable DAG, audit lineage, approvals, bounded retries, and atomic local release."""
import json, hashlib, time, uuid, shutil, os, fcntl
from pathlib import Path
from contextlib import contextmanager
from concurrent.futures import ThreadPoolExecutor
from .agents import AGENTS, manifest, digest

GRAPH={
 "requirements":(), "plan":("requirements",), "design":("plan",),
 "change_approval":("design",), "implementation":("change_approval",),
 "tests":("implementation",), "security":("implementation",), "documentation":("implementation",),
 "release_approval":("tests","security","documentation"), "release":("release_approval",)
}
GATES={"change_approval","release_approval"}
MAX_ATTEMPTS=2
TERMINAL={"released","stopped","failed"}
def canonical(obj): return json.dumps(obj,sort_keys=True,separators=(",",":")).encode()
def sha(obj): return hashlib.sha256(canonical(obj)).hexdigest()
def atomic_json(path,value):
    temp=path.with_suffix(".tmp"); temp.write_text(json.dumps(value,indent=2)+"\n"); os.replace(temp,path)

class Engine:
    def __init__(self, root):
        self.root=Path(root).resolve(); self.root.mkdir(parents=True,exist_ok=True)
        self.run=self.root
        self.path=self.run/"state.json"

    @contextmanager
    def lock(self):
        with (self.run/".lock").open("a") as f:
            fcntl.flock(f,fcntl.LOCK_EX)
            try: yield
            finally: fcntl.flock(f,fcntl.LOCK_UN)

    def create(self,scenario,fault=None):
        with self.lock():
            if self.path.exists(): raise ValueError("Run already exists")
            self.s={"id":uuid.uuid4().hex,"scenario":scenario,"status":"active","created":time.time(),"revision":1,"nodes":{k:"pending" for k in GRAPH},"outputs":{},"events":[],"attempts":{},"fault":fault,"metrics":{"retries":0,"rollbacks":0,"recoveries":[]}}
            self.event("run_created",scenario=scenario,graph=GRAPH)
            self.save()

    def load(self):
        self.s=json.loads(self.path.read_text())
        if not self.verify_audit(): raise ValueError("Audit chain invalid")

    def save(self): atomic_json(self.path,self.s)
    def event(self,kind,**details):
        prev=self.s["events"][-1]["hash"] if self.s["events"] else "GENESIS"
        e={"seq":len(self.s["events"])+1,"time":time.time(),"kind":kind,"revision":self.s["revision"],"previous":prev,**details}
        e["hash"]=sha(e); self.s["events"].append(e)

    def verify_audit(self):
        prev="GENESIS"
        for i,e in enumerate(self.s["events"],1):
            if e["seq"]!=i or e["previous"]!=prev or sha({k:v for k,v in e.items() if k!="hash"})!=e["hash"]: return False
            prev=e["hash"]
        return True

    def invalidate(self, reason):
        self.event("replan",reason=reason,prior_output_hashes={k:sha(v) for k,v in self.s["outputs"].items()})
        self.s["revision"]+=1
        self.s["nodes"]={k:"pending" for k in GRAPH}; self.s["outputs"]={}; self.s["attempts"]={}; self.s["status"]="active"
        self.save()

    def clarify(self,choice,actor):
        with self.lock():
            self.load()
            if self.s["scenario"]!="ambiguous" or self.s["status"] in TERMINAL: raise ValueError("Clarification not allowed")
            if choice!="explicit-ttl-404": raise ValueError("Supported clarification: explicit-ttl-404")
            self.s["clarification"]="Human selected optional per-link TTL, 1–31536000 seconds; expired links return 404."
            self.event("human_clarification",actor=actor,choice=choice)
            self.invalidate("Upstream requirement clarified")

    def approve(self,gate,actor):
        with self.lock():
            self.load()
            if self.s["status"] in TERMINAL or gate not in GATES or self.s["nodes"][gate]!="waiting": raise ValueError("Gate not awaiting approval")
            self.s["nodes"][gate]="done"
            self.s["outputs"][gate]={"actor":actor,"revision":self.s["revision"],"inputs":{dep:sha(self.s["outputs"][dep]) for dep in GRAPH[gate]},
                                      "candidate_manifest":manifest(self.run/"candidate") if gate=="release_approval" else None}
            self.event("human_approval",gate=gate,**self.s["outputs"][gate]); self.s["status"]="active"; self.save()

    def stop(self,actor):
        with self.lock():
            self.load()
            if self.s["status"] in TERMINAL: raise ValueError("Run is already terminal")
            self.s["status"]="stopped"; self.event("safe_stop",actor=actor); self.save()

    def execute_agent(self,node):
        started=time.monotonic(); failures=[]
        for attempt in range(1,MAX_ATTEMPTS+1):
            try:
                if node=="tests" and self.s.get("fault") in ("retry-tests","fail-tests") and (attempt==1 or self.s["fault"]=="fail-tests"): raise RuntimeError("Injected test failure")
                result=AGENTS[node](self.run,self.s)
                return result,failures,time.monotonic()-started
            except Exception as e: failures.append({"attempt":attempt,"error":str(e)})
        return None,failures,time.monotonic()-started

    def promote(self):
        candidate=self.run/"candidate"
        # Reconfirm each approval refers to the current revision and exact predecessor outputs.
        for gate in GATES:
            decision=self.s["outputs"].get(gate,{})
            if self.s["nodes"].get(gate)!="done" or decision.get("revision")!=self.s["revision"]:
                raise ValueError("Missing or stale approval: "+gate)
            if decision.get("inputs")!={dep:sha(self.s["outputs"][dep]) for dep in GRAPH[gate]}:
                raise ValueError("Approval input drift: "+gate)
        if digest(self.run/"test.log") != self.s["outputs"]["tests"]["log_sha256"]:
            raise ValueError("Test evidence changed after verification")
        if digest(self.run/"candidate-review.md") != self.s["outputs"]["documentation"]["sha256"]:
            raise ValueError("Documentation changed after verification")
        approved=self.s["outputs"]["release_approval"]["candidate_manifest"]
        if manifest(candidate)!=approved or approved!=self.s["outputs"]["implementation"]["manifest"]:
            raise ValueError("Candidate changed after implementation/approval")
        releases=self.run/"releases"; releases.mkdir(exist_ok=True)
        pointer=self.run/"current-release.json"
        previous=json.loads(pointer.read_text()) if pointer.exists() else None
        release=releases/f"revision-{self.s['revision']}"
        if release.exists(): shutil.rmtree(release)
        shutil.copytree(candidate,release,ignore=shutil.ignore_patterns("__pycache__"))
        if manifest(release)!=approved: raise ValueError("Release copy verification failed")
        # Persist recovery intent before pointer mutation.
        self.s["promotion"]={"previous":previous,"target":release.name}; self.save()
        try:
            atomic_json(pointer,{"release":release.name,"manifest":approved})
            if self.s.get("fault")=="release": raise RuntimeError("Injected post-promotion failure")
            if manifest(release)!=approved: raise RuntimeError("Release validation failed")
        except Exception:
            self.rollback()
            raise
        return {"path":str(release.relative_to(self.run)),"manifest":approved}

    def rollback(self):
        intent=self.s.pop("promotion",None)
        if intent is None: return
        started=time.monotonic()
        pointer=self.run/"current-release.json"
        if intent["previous"] is None: pointer.unlink(missing_ok=True)
        else: atomic_json(pointer,intent["previous"])
        self.s["metrics"]["rollbacks"]+=1
        duration=time.monotonic()-started; self.s["metrics"]["recoveries"].append(duration)
        self.event("rollback",restored=intent["previous"],recovery_seconds=duration); self.save()

    def advance(self):
        with self.lock():
            self.load()
            if self.s["status"] in TERMINAL: return self.s
            if "promotion" in self.s:
                self.rollback(); self.s["status"]="failed"; self.event("safe_stop",reason="Interrupted promotion"); self.save(); return self.s
            # Re-run unfinished tasks after process interruption; no external writes.
            for node, status in self.s["nodes"].items():
                if status=="running":
                    self.event("interrupted",node=node)
                    self.s["nodes"][node]="pending"
            while True:
                ready=[n for n,deps in GRAPH.items() if self.s["nodes"][n]=="pending" and all(self.s["nodes"][d]=="done" for d in deps)]
                if not ready: return self.s
                if ready[0] in GATES:
                    gate=ready[0]; self.s["nodes"][gate]="waiting"; self.s["status"]="waiting_approval"
                    self.event("approval_required",gate=gate,inputs={d:sha(self.s["outputs"][d]) for d in GRAPH[gate]}); self.save(); return self.s
                if ready==["release"]:
                    try:
                        self.s["outputs"]["release"]=self.promote()
                        self.s.pop("promotion",None); self.s["nodes"]["release"]="done"; self.s["status"]="released"
                        self.event("release_committed",artifact=self.s["outputs"]["release"])
                    except Exception as exc:
                        self.s["nodes"]["release"]="failed"; self.s["status"]="failed"; self.event("safe_stop",reason=str(exc))
                    self.save(); return self.s
                for node in ready:
                    self.s["nodes"][node]="running"; self.event("agent_started",node=node,inputs={d:sha(self.s["outputs"][d]) for d in GRAPH[node]})
                self.save()
                with ThreadPoolExecutor(max_workers=3) as pool:
                    results=list(pool.map(self.execute_agent,ready))
                failed=False
                for node,(result,errors,elapsed) in zip(ready,results):
                    self.s["attempts"][node]=len(errors)+(1 if result is not None else 0)
                    for error in errors: self.event("attempt_failed",node=node,**error)
                    self.s["metrics"]["retries"]+=max(0,self.s["attempts"][node]-1)
                    if errors and result is not None:
                        self.s["metrics"]["recoveries"].append(elapsed); self.event("fallback_recovered",node=node,method="bounded clean rerun")
                    if result is None:
                        failed=True; self.s["nodes"][node]="failed"; self.event("fallback",node=node,method="retain artifacts and safe stop")
                    else:
                        self.s["outputs"][node]=result
                        self.s["nodes"][node]="done"
                        self.event("agent_completed",node=node,output_hash=sha(result),elapsed_seconds=elapsed)
                        if result.get("needs_input"):
                            self.s["nodes"][node]="waiting"; self.s["status"]="waiting_clarification"; self.save(); return self.s
                if failed:
                    self.s["status"]="failed"; self.event("safe_stop",reason="Verification or agent execution exhausted retries"); self.save(); return self.s
                self.save()

    def summary(self):
        self.load(); s=self.s
        recoveries=s["metrics"]["recoveries"]
        terminal_time=s["events"][-1]["time"] if s["status"] in TERMINAL else time.time()
        return {"id":s["id"],"scenario":s["scenario"],"status":s["status"],"revision":s["revision"],"nodes":s["nodes"],"retries":s["metrics"]["retries"],"rollbacks":s["metrics"]["rollbacks"],"mean_recovery_seconds":sum(recoveries)/len(recoveries) if recoveries else None,"latency_seconds":terminal_time-s["created"],"audit_valid":self.verify_audit(),"events":len(s["events"])}
