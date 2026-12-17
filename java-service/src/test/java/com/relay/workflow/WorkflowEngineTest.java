package com.relay.workflow;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkflowEngineTest {
    @TempDir Path temp;
    WorkflowEngine engine;
    @BeforeEach void setup() throws Exception {
        var advisor=mock(ModelAdvisor.class);when(advisor.review(anyString(),anyString())).thenReturn(Map.of("mode","offline"));
        // The unit suite stubs Maven execution; CI's demo actually invokes Maven on each candidate.
        Path stub=temp.resolve("test-runner.sh"); Files.writeString(stub,"#!/bin/sh\necho candidate-test-stub\nexit 0\n");assertTrue(stub.toFile().setExecutable(true));
        engine=new WorkflowEngine(new ObjectMapper(),advisor,Path.of("").toAbsolutePath().toString(),stub.toString());
    }
    private Path ready(String scenario,String fault)throws Exception{
        Path p=temp.resolve("run");engine.start(p,scenario,fault);assertEquals("waiting_approval",engine.advance(p).status);
        engine.approve(p,"change_approval","test-reviewer");engine.advance(p);return p;
    }
    private RunState release(Path p)throws Exception{engine.approve(p,"release_approval","test-reviewer");return engine.advance(p);}
    @Test void greenfieldCompletes()throws Exception{Path p=ready("greenfield",null);assertEquals("released",release(p).status);assertTrue(Files.exists(p.resolve("current-release.json")));}
    @Test void brownfieldRetry()throws Exception{Path p=ready("brownfield","retry-tests");RunState s=release(p);assertEquals("released",s.status);assertEquals(1,s.retries);assertTrue(engine.verifyAudit(s));}
    @Test void exhaustedTestsSafeStop()throws Exception{Path p=ready("brownfield","fail-tests");assertEquals("failed",engine.status(p).status);assertFalse(Files.exists(p.resolve("current-release.json")));}
    @Test void rollback()throws Exception{Path p=ready("brownfield","release");RunState s=release(p);assertEquals("failed",s.status);assertEquals(1,s.rollbacks);assertFalse(Files.exists(p.resolve("current-release.json")));}
    @Test void ambiguousReplansAndInvalidatesApproval()throws Exception{
        Path p=temp.resolve("ambiguous");engine.start(p,"ambiguous",null);assertEquals("waiting_clarification",engine.advance(p).status);
        engine.clarify(p,"reviewer","explicit-ttl-404");engine.advance(p);engine.approve(p,"change_approval","reviewer");engine.advance(p);
        RunState s=engine.clarify(p,"reviewer","explicit-ttl-404");assertEquals(3,s.revision);assertEquals("pending",s.nodes.get("change_approval"));
        assertThrows(IllegalArgumentException.class,()->engine.approve(p,"release_approval","reviewer"));
    }
    @Test void tamperedEvidenceBlocksPromotion()throws Exception{
        Path p=ready("brownfield",null);engine.approve(p,"release_approval","reviewer");Files.writeString(p.resolve("test.log"),"tampered");assertEquals("failed",engine.advance(p).status);
    }
    @Test void noSkippingGates()throws Exception{Path p=temp.resolve("gate");engine.start(p,"greenfield",null);assertThrows(IllegalArgumentException.class,()->engine.approve(p,"release_approval","reviewer"));}
    @Test void safeStop()throws Exception{Path p=temp.resolve("safe");engine.start(p,"greenfield",null);engine.advance(p);engine.stop(p,"reviewer");assertEquals("stopped",engine.advance(p).status);}
}
