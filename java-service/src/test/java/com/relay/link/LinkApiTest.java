package com.relay.link;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"relay.api-key=test-key","spring.ai.model.chat=none"})
@AutoConfigureMockMvc
class LinkApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired LinkService links;
    @Autowired com.relay.workflow.ModelAdvisor modelAdvisor;
    @Test void offlineAdviceDoesNotInstantiateChatModel(){assertEquals("offline",modelAdvisor.review("planning","synthetic requirement").get("mode"));}
    private void create(String alias) throws Exception {
        mvc.perform(post("/api/links").header("X-API-Key","test-key").contentType("application/json")
                .content("{\"destination\":\"https://example.com\",\"alias\":\""+alias+"\"}"))
                .andExpect(status().isCreated());
    }
    @Test void createsRedirectsAndCounts() throws Exception {
        create("route01");
        mvc.perform(get("/r/route01")).andExpect(status().isFound()).andExpect(header().string("Location","https://example.com"));
        mvc.perform(get("/api/links/route01").header("X-API-Key","test-key")).andExpect(status().isOk()).andExpect(jsonPath("$.clicks").value(1));
    }
    @Test void requiresManagementAuth() throws Exception {
        mvc.perform(get("/api/links/any")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/links").contentType("application/json").content("{\"destination\":\"https://example.com\"}")).andExpect(status().isUnauthorized());
    }
    @Test void rejectsUnsafeUrl() throws Exception {
        mvc.perform(post("/api/links").header("X-API-Key","test-key").contentType("application/json").content("{\"destination\":\"javascript:alert(1)\"}")).andExpect(status().isBadRequest());
    }
    @Test void duplicateAlias() throws Exception {
        create("dup123");
        mvc.perform(post("/api/links").header("X-API-Key","test-key").contentType("application/json").content("{\"destination\":\"https://example.com\",\"alias\":\"dup123\"}")).andExpect(status().isConflict());
    }
    @Test void expiryCapability() throws Exception {
        var result=mvc.perform(post("/api/links").header("X-API-Key","test-key").contentType("application/json").content("{\"destination\":\"https://example.com\",\"alias\":\"expiry01\",\"ttlSeconds\":100}"));
        if(!ExpiryPolicy.enabled()){result.andExpect(status().isBadRequest());return;}
        result.andExpect(status().isCreated());
        jdbc.update("UPDATE links SET expires_at=? WHERE code=?",0L,"expiry01");
        mvc.perform(get("/r/expiry01")).andExpect(status().isNotFound());
        assertEquals(0L,links.stats("expiry01").clicks());
    }
    @Test void concurrentClicks() throws Exception {
        create("atomic01");
        try(var pool=Executors.newFixedThreadPool(6)){
            var work=IntStream.range(0,20).mapToObj(i->(Callable<String>)()->links.redirect("atomic01")).toList();
            for(var f:pool.invokeAll(work)) assertEquals("https://example.com",f.get());
        }
        assertEquals(20L,links.stats("atomic01").clicks());
    }
    @Test void missingLink() throws Exception {mvc.perform(get("/r/missing")).andExpect(status().isNotFound());}
}
