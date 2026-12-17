import tempfile, unittest, time
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from fastapi.testclient import TestClient
from shortener.api import create_app
from shortener.store import Store, validate_url

class ServiceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name)/"test.db"
        self.client = TestClient(create_app(self.path, "test-key"))
        self.headers = {"X-API-Key":"test-key"}
    def tearDown(self):
        self.client.close()
        self.temp.cleanup()
    def create(self, **kwargs):
        return self.client.post("/api/links", json={"destination":"https://example.com", **kwargs},headers=self.headers)
    def test_create_redirect_stats(self):
        r=self.create(alias="test123")
        self.assertEqual(r.status_code,201)
        r=self.client.get("/r/test123",follow_redirects=False)
        self.assertEqual((r.status_code,r.headers["location"]),(302,"https://example.com"))
        self.assertEqual(self.client.get("/api/links/test123",headers=self.headers).json()["clicks"],1)
    def test_auth(self):
        self.assertEqual(self.client.post("/api/links",json={"destination":"https://example.com"}).status_code,401)
        self.assertEqual(self.client.get("/api/links/test123").status_code,401)
    def test_invalid_url_and_duplicate(self):
        self.assertEqual(self.create(destination="javascript:alert(1)").status_code,400)
        self.assertEqual(self.create(alias="test123").status_code,201)
        self.assertEqual(self.create(alias="test123").status_code,409)
    def test_expiry(self):
        self.assertEqual(self.create(alias="test123",ttl_seconds=10).status_code,201)
        with Store(self.path).connection() as db: db.execute("UPDATE links SET expires_at=?", (int(time.time())-1,))
        self.assertEqual(self.client.get("/r/test123",follow_redirects=False).status_code,404)
        self.assertEqual(self.client.get("/api/links/test123",headers=self.headers).json()["clicks"],0)
    def test_concurrent_clicks(self):
        self.create(alias="test123")
        store=Store(self.path)
        with ThreadPoolExecutor(max_workers=8) as pool: list(pool.map(store.resolve,["test123"]*30))
        self.assertEqual(store.stats("test123")["clicks"],30)
    def test_missing(self):
        self.assertEqual(self.client.get("/r/missing",follow_redirects=False).status_code,404)
    def test_unsafe_destination(self):
        for url in ["https://user:pw@example.com","https://example.com/\n","file:///etc/passwd","https://example.com\\@evil.com"]:
            with self.subTest(url=url), self.assertRaises(ValueError): validate_url(url)

if __name__=="__main__": unittest.main()
