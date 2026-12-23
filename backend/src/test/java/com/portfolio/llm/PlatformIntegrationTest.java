package com.portfolio.llm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class PlatformIntegrationTest {
    @Container static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void config(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
        r.add("platform.demo-enabled", () -> true);
        r.add("platform.demo-key-a", () -> "test-atlas-admin-key-1234");
        r.add("platform.demo-key-b", () -> "test-nova-admin-key-12345");
        r.add("platform.demo-member-key", () -> "test-member-atlas-key-123");
        r.add("platform.daily-limit", () -> 5);
    }
    private static final String A="Bearer test-atlas-admin-key-1234";
    private static final String B="Bearer test-nova-admin-key-12345";
    private static final String MEMBER="Bearer test-member-atlas-key-123";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired Usage usage;
    @Autowired Auth auth;
    @MockitoBean StringRedisTemplate redis;
    @SuppressWarnings("unchecked")
    @BeforeEach void reset() {
        db.update("DELETE FROM request_history");
        db.update("DELETE FROM daily_usage");
        ValueOperations<String,String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
    }
    @Test void invalidKeyIsRejected() throws Exception {
        mvc.perform(get("/api/me").header("Authorization","Bearer invalid"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats")).andExpect(status().isUnauthorized());
    }
    @Test void historyIsTenantScopedAndRestrictedToAdmins() throws Exception {
        mvc.perform(post("/api/infer").header("Authorization",A).contentType("application/json")
            .content("{\"prompt\":\"hello there\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/history").header("Authorization",A))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/history").header("Authorization",B))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/history").header("Authorization",MEMBER))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/stats").header("Authorization",B))
            .andExpect(jsonPath("$.requestsToday").value(0));
    }
    @Test void quotaCannotBeExceededByConcurrentRequests() throws Exception {
        var p=auth.authenticate(A);
        try (var pool=Executors.newFixedThreadPool(8)) {
            var jobs=IntStream.range(0,32).mapToObj(i -> (Callable<Boolean>) () -> {
                try { usage.reserve(p); return true; }
                catch (ResponseStatusException e) { assertEquals(429,e.getStatusCode().value()); return false; }
            }).toList();
            int accepted=0;
            for (var f:pool.invokeAll(jobs)) if (f.get()) accepted++;
            assertEquals(5,accepted);
            assertEquals(5,usage.stats(p).requestsToday());
        }
    }
    @Test void rejectsBlankPrompt() throws Exception {
        mvc.perform(post("/api/infer").header("Authorization",A).contentType("application/json")
            .content("{\"prompt\":\"  \"}")).andExpect(status().isBadRequest());
    }
    @Test void cacheHitUsesTenantSpecificKeyAndCountsAgainstQuota() throws Exception {
        when(redis.opsForValue().get(Inference.cacheKey("atlas","demo-deterministic","test")))
            .thenReturn("cached response");
        mvc.perform(post("/api/infer").header("Authorization",A).contentType("application/json")
            .content("{\"prompt\":\"test\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.cacheHit").value(true));
        mvc.perform(post("/api/infer").header("Authorization",B).contentType("application/json")
            .content("{\"prompt\":\"test\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.cacheHit").value(false));
        assertEquals(1,usage.stats(auth.authenticate(A)).requestsToday());
    }
}
