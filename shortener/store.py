"""Transactional SQLite storage. No destination fetching or tracking of personal data."""
import sqlite3, secrets, string, time
from contextlib import contextmanager
from urllib.parse import urlsplit

ALPHABET = string.ascii_letters + string.digits

class Missing(Exception): pass
class Conflict(Exception): pass

def validate_url(value):
    if not isinstance(value, str) or len(value) > 2048 or any(c.isspace() or ord(c)<32 for c in value):
        raise ValueError("Invalid destination")
    try:
        parts = urlsplit(value)
        if parts.scheme not in ("http", "https") or not parts.hostname or parts.username or parts.password:
            raise ValueError("Use an absolute HTTP(S) URL without credentials")
        if "\\" in value or not parts.hostname.isascii():
            raise ValueError("Invalid destination host")
        _ = parts.port
    except (ValueError, UnicodeError) as e:
        raise ValueError("Invalid HTTP(S) destination") from e
    return value

class Store:
    def __init__(self, path):
        self.path = str(path)
        with self.connection() as db:
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("""CREATE TABLE IF NOT EXISTS links(
                code TEXT PRIMARY KEY, destination TEXT NOT NULL, created_at INTEGER NOT NULL,
                expires_at INTEGER, clicks INTEGER NOT NULL DEFAULT 0)""")

    @contextmanager
    def connection(self):
        db = sqlite3.connect(self.path, timeout=5)
        db.row_factory = sqlite3.Row
        try:
            with db:
                yield db
        finally:
            db.close()

    def create(self, destination, alias=None, ttl_seconds=None):
        destination = validate_url(destination)
        if alias is not None and (not alias.isascii() or not alias.isalnum() or not 4 <= len(alias) <= 24):
            raise ValueError("Alias must contain 4–24 ASCII letters or digits")
        if ttl_seconds is not None and not 1 <= ttl_seconds <= 31536000:
            raise ValueError("TTL must be between 1 second and 365 days")
        now = int(time.time())
        for _ in range(5):
            code = alias or "".join(secrets.choice(ALPHABET) for _ in range(8))
            try:
                with self.connection() as db:
                    db.execute("INSERT INTO links VALUES(?,?,?,?,0)", (code,destination,now, now+ttl_seconds if ttl_seconds else None))
                return self.stats(code)
            except sqlite3.IntegrityError:
                if alias: raise Conflict("Alias already exists")
        raise Conflict("Generated code collision; retry request")

    def stats(self, code):
        with self.connection() as db:
            row = db.execute("SELECT * FROM links WHERE code=?", (code,)).fetchone()
            if not row: raise Missing(code)
            return dict(row)

    def resolve(self, code):
        with self.connection() as db:
            row = db.execute("""UPDATE links SET clicks=clicks+1
                WHERE code=? AND (expires_at IS NULL OR expires_at>?)
                RETURNING destination""", (code,int(time.time()))).fetchone()
            if not row: raise Missing(code)
            return row["destination"]
