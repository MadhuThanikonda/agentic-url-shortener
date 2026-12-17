"""HTTP interface; API key gates creation and analytics, redirects remain public."""
import hmac, os
from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.responses import RedirectResponse, HTMLResponse
from pydantic import BaseModel, Field
from .store import Store, Missing, Conflict

class LinkIn(BaseModel):
    destination: str = Field(max_length=2048)
    alias: str | None = Field(default=None, max_length=24)
    ttl_seconds: int | None = Field(default=None, ge=1, le=31536000)

def create_app(path, api_key):
    if not api_key: raise ValueError("API key must be configured")
    store = Store(path)
    app = FastAPI(title="Relay | URL shortener", version="1.0.0")

    def authorize(x_api_key: str = Header(default="")):
        if not hmac.compare_digest(x_api_key.encode(), api_key.encode()):
            raise HTTPException(401, "Invalid API key")

    @app.get("/health")
    def health():
        with store.connection() as db: db.execute("SELECT 1").fetchone()
        return {"status":"ok"}

    @app.post("/api/links", status_code=201, dependencies=[Depends(authorize)])
    def create(link: LinkIn):
        try: return store.create(link.destination, link.alias, link.ttl_seconds)
        except ValueError as exc: raise HTTPException(400, str(exc)) from exc
        except Conflict as exc: raise HTTPException(409, str(exc)) from exc

    @app.get("/api/links/{code}", dependencies=[Depends(authorize)])
    def analytics(code: str):
        try: return store.stats(code)
        except Missing: raise HTTPException(404, "Link not found")

    @app.get("/r/{code}")
    def redirect(code: str):
        try: return RedirectResponse(store.resolve(code), status_code=302, headers={"Cache-Control":"no-store"})
        except Missing: raise HTTPException(404, "Link missing or expired")

    @app.get("/", response_class=HTMLResponse, include_in_schema=False)
    def index():
        from pathlib import Path
        return Path(__file__).with_name("dashboard.html").read_text()
    return app

def factory():
    return create_app(os.getenv("RELAY_DB", "relay.db"), os.environ["RELAY_API_KEY"])
