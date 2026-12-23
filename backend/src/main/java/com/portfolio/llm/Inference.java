package com.portfolio.llm;

import java.time.Duration;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Inference {
    private final LlmProvider provider;
    private final Usage usage;
    private final StringRedisTemplate redis;
    public Inference(LlmProvider provider, Usage usage, StringRedisTemplate redis) {
        this.provider=provider; this.usage=usage; this.redis=redis;
    }
    public record Result(UUID id, String model, String output, boolean cacheHit, long latencyMs) {}
    static String cacheKey(String tenant, String model, String prompt) {
        return "llm:v1:" + Auth.hash(tenant + "\0" + model + "\0" + prompt);
    }
    public Result run(Auth.Principal p, String prompt) {
        usage.reserve(p); // Every accepted request consumes quota, including errors/cache hits.
        UUID id = UUID.randomUUID();
        long start = System.nanoTime();
        String model = provider.model();
        String key = cacheKey(p.tenantId(), model, prompt);
        String output = null;
        boolean hit = false;
        // Redis failures degrade to uncached operation; PostgreSQL quota remains authoritative.
        try { output = redis.opsForValue().get(key); } catch (DataAccessException ignored) {}
        if (output != null) hit = true;
        else {
            try { output = provider.generate(prompt); }
            catch (RuntimeException e) {
                usage.record(p,id,"ERROR",model,false,elapsed(start),prompt.length(),0);
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Inference provider failed");
            }
            try { redis.opsForValue().set(key, output, Duration.ofMinutes(5)); }
            catch (DataAccessException ignored) {}
        }
        long latency=elapsed(start);
        usage.record(p,id,"SUCCESS",model,hit,latency,prompt.length(),output.length());
        return new Result(id,model,output,hit,latency);
    }
    private static long elapsed(long start) { return (System.nanoTime()-start)/1_000_000; }
}
