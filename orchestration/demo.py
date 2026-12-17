"""Automated synthetic reviewer demo. Human approval is simulated and labeled."""
import argparse,json
from pathlib import Path
from .engine import Engine

def demo(root):
    summaries=[]
    for label,scenario,fault in [
        ("greenfield","greenfield",None),("brownfield","brownfield","retry-tests"),
        ("ambiguous","ambiguous",None),("test-failure","brownfield","fail-tests"),
        ("release-failure","brownfield","release")]:
        e=Engine(root/label)
        e.create(scenario,fault); e.advance()
        if scenario=="ambiguous": e.clarify("explicit-ttl-404","SIMULATED-DEMO-REVIEWER"); e.advance()
        e.approve("change_approval","SIMULATED-DEMO-REVIEWER"); e.advance()
        if e.s["status"]=="waiting_approval":
            e.approve("release_approval","SIMULATED-DEMO-REVIEWER"); e.advance()
        summaries.append({"label":label,**e.summary()})
    recoveries=[]
    for run in summaries:
        e=Engine(root/run["label"]); e.load(); recoveries.extend(e.s["metrics"]["recoveries"])
    n=len(summaries)
    metrics={"runs":n,"success_rate":sum(r["status"]=="released" for r in summaries)/n,"retry_run_rate":sum(r["retries"]>0 for r in summaries)/n,"rollback_run_rate":sum(r["rollbacks"]>0 for r in summaries)/n,"mean_recovery_seconds":sum(recoveries)/len(recoveries) if recoveries else None,"mean_end_to_end_seconds":sum(r["latency_seconds"] for r in summaries)/n}
    return {"note":"Synthetic fault-injection demonstration; not production SLO data. Reviewer approvals are simulated.","metrics":metrics,"runs":summaries}
if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("--directory",default="runs/demo");a=p.parse_args()
    root=Path(a.directory);root.mkdir(parents=True,exist_ok=True)
    result=demo(root); (root/"report.json").write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps(result,indent=2))
