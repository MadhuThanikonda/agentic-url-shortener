import argparse,json
from .engine import Engine

def main():
    p=argparse.ArgumentParser(description="Governed delivery workflow")
    p.add_argument("--run",required=True,help="Local run directory")
    sub=p.add_subparsers(dest="action",required=True)
    start=sub.add_parser("start"); start.add_argument("scenario",choices=["greenfield","brownfield","ambiguous"]); start.add_argument("--fault",choices=["retry-tests","fail-tests","release"])
    sub.add_parser("advance"); sub.add_parser("status")
    for name in ["approve","clarify","stop"]:
        cmd=sub.add_parser(name); cmd.add_argument("--actor",required=True)
        if name=="approve": cmd.add_argument("gate",choices=["change_approval","release_approval"])
        if name=="clarify": cmd.add_argument("choice",choices=["explicit-ttl-404"])
    a=p.parse_args(); e=Engine(a.run)
    try:
        if a.action=="start": e.create(a.scenario,a.fault)
        elif a.action=="advance": e.advance()
        elif a.action=="approve": e.approve(a.gate,a.actor)
        elif a.action=="clarify": e.clarify(a.choice,a.actor)
        elif a.action=="stop": e.stop(a.actor)
        print(json.dumps(e.summary(),indent=2))
        if e.s["status"]=="waiting_clarification":
            print(e.s["outputs"]["requirements"]["needs_input"])
    except (ValueError,OSError) as exc: p.exit(2,str(exc)+"\n")

if __name__=="__main__": main()
