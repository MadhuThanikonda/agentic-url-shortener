"""Optional language-model adviser. Its untrusted output is advisory, never executable."""
import json, os, urllib.request

def advise(requirement):
    endpoint=os.getenv("RELAY_ADVISOR_URL")
    if not endpoint: return {"mode":"offline","note":"Deterministic requirements agent; optional AI adviser disabled"}
    key=os.environ.get("RELAY_ADVISOR_KEY")
    model=os.environ.get("RELAY_ADVISOR_MODEL")
    if not key or not model: return {"mode":"fallback","note":"Advisor configuration incomplete"}
    if not endpoint.startswith("https://"): return {"mode":"fallback","note":"Advisor must use HTTPS"}
    # Only synthetic normalized requirements are sent, never repository contents or user data.
    payload={"model":model,"messages":[{"role":"system","content":"Review this synthetic software requirement. Return only a JSON object with two arrays of short strings: risks and questions. Do not propose commands or patches."},{"role":"user","content":json.dumps(requirement)}],"temperature":0}
    # Disable redirects so credentials cannot be forwarded to a different host.
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self,*args,**kwargs): return None
    try:
        req=urllib.request.Request(endpoint,data=json.dumps(payload).encode(),headers={"Authorization":"Bearer "+key,"Content-Type":"application/json"})
        with urllib.request.build_opener(NoRedirect).open(req,timeout=10) as response:
            raw=json.loads(response.read(65536))
        value=json.loads(raw["choices"][0]["message"]["content"])
        if set(value)!={"risks","questions"} or any(not isinstance(v,list) or len(v)>8 or any(not isinstance(x,str) or len(x)>300 for x in v) for v in value.values()):
            raise ValueError("Unexpected adviser schema")
        return {"mode":"llm-advisory",**value}
    except Exception:
        return {"mode":"fallback","note":"Advisor unavailable or invalid; deterministic review retained"}
