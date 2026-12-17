import tempfile, unittest, json, os
from pathlib import Path
from unittest.mock import patch
from orchestration.engine import Engine

class WorkflowTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.root=Path(self.temp.name)
        self.e=Engine(self.root)
    def tearDown(self): self.temp.cleanup()
    def run_to_gate(self,scenario="brownfield",fault=None):
        self.e.create(scenario,fault)
        self.e.advance()
        self.assertEqual(self.e.summary()["status"],"waiting_approval")
        self.e.approve("change_approval","test-reviewer")
        self.e.advance()
    def release(self):
        self.e.approve("release_approval","test-reviewer")
        self.e.advance()
    def test_greenfield(self):
        self.run_to_gate("greenfield"); self.release()
        self.assertEqual(self.e.summary()["status"],"released")
        self.assertTrue((self.root/"current-release.json").exists())
        self.assertTrue(self.e.verify_audit())
    def test_brownfield_retry(self):
        self.run_to_gate(fault="retry-tests"); self.release()
        self.assertEqual(self.e.summary()["status"],"released")
        self.assertEqual(self.e.summary()["retries"],1)
    def test_ambiguous_replan(self):
        self.e.create("ambiguous"); self.e.advance()
        self.assertEqual(self.e.summary()["status"],"waiting_clarification")
        self.e.clarify("explicit-ttl-404","test-reviewer")
        self.e.advance(); self.e.approve("change_approval","test-reviewer"); self.e.advance(); self.release()
        self.assertEqual(self.e.summary()["revision"],2)
        self.assertEqual(self.e.summary()["status"],"released")
    def test_upstream_revision_invalidates_prior_approval(self):
        self.e.create("ambiguous"); self.e.advance()
        self.e.clarify("explicit-ttl-404","test-reviewer")
        self.e.advance(); self.e.approve("change_approval","test-reviewer")
        self.e.advance()
        self.assertEqual(self.e.summary()["nodes"]["release_approval"],"waiting")
        self.e.clarify("explicit-ttl-404","test-reviewer")
        self.assertEqual(self.e.summary()["revision"],3)
        self.assertEqual(self.e.summary()["nodes"]["change_approval"],"pending")
        with self.assertRaises(ValueError): self.e.approve("release_approval","test-reviewer")
        self.e.advance()
        self.assertEqual(self.e.summary()["nodes"]["change_approval"],"waiting")
    def test_approval_cannot_be_skipped(self):
        self.e.create("greenfield")
        with self.assertRaises(ValueError): self.e.approve("release_approval","test-reviewer")
    def test_failed_tests_block_release(self):
        self.run_to_gate(fault="fail-tests")
        self.assertEqual(self.e.summary()["status"],"failed")
        self.assertFalse((self.root/"current-release.json").exists())
    def test_release_rollback(self):
        self.run_to_gate(fault="release"); self.release()
        self.assertEqual(self.e.summary()["status"],"failed")
        self.assertEqual(self.e.summary()["rollbacks"],1)
        self.assertFalse((self.root/"current-release.json").exists())
    def test_tampered_candidate_blocked(self):
        self.run_to_gate()
        self.e.approve("release_approval","test-reviewer")
        (self.root/"candidate/shortener/store.py").write_text("# altered")
        self.e.advance()
        self.assertEqual(self.e.summary()["status"],"failed")
    def test_tampered_test_evidence_blocks_release(self):
        self.run_to_gate()
        self.e.approve("release_approval","test-reviewer")
        (self.root/"test.log").write_text("tampered")
        self.e.advance()
        self.assertEqual(self.e.summary()["status"],"failed")
    def test_stale_approval_blocks_release(self):
        self.run_to_gate()
        self.e.approve("release_approval","test-reviewer")
        data=json.loads(self.e.path.read_text())
        data["outputs"]["release_approval"]["revision"]=0
        self.e.path.write_text(json.dumps(data))
        self.e.advance()
        self.assertEqual(self.e.summary()["status"],"failed")
    def test_audit_tamper_detected(self):
        self.e.create("greenfield")
        data=json.loads(self.e.path.read_text()); data["events"][0]["scenario"]="other"; self.e.path.write_text(json.dumps(data))
        with self.assertRaises(ValueError): self.e.summary()
    def test_stop(self):
        self.e.create("greenfield"); self.e.advance(); self.e.stop("test-reviewer"); self.e.advance()
        self.assertEqual(self.e.summary()["status"],"stopped")
    def test_baseline_drift(self):
        self.e.create("brownfield"); self.e.advance()
        (self.root/"baseline/shortener/store.py").write_text("# altered")
        self.e.approve("change_approval","test-reviewer"); self.e.advance()
        self.assertEqual(self.e.summary()["status"],"failed")

if __name__=="__main__": unittest.main()
