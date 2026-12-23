package com.portfolio.llm;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Usage {
    private final JdbcTemplate db;
    public Usage(JdbcTemplate db) { this.db = db; }
    public record Stats(int requestsToday, int dailyLimit, long completed, long cacheHits, double averageLatencyMs) {}
    public record History(String id, String createdAt, String status, String model, boolean cacheHit,
                          long latencyMs, int promptChars, int responseChars) {}

    // PostgreSQL's atomic upsert serializes concurrent reservations for the same tenant/day.
    public void reserve(Auth.Principal p) {
        var date = LocalDate.now(ZoneOffset.UTC);
        int modified = db.update("""
            INSERT INTO daily_usage(tenant_id,usage_date,requests) VALUES (?,?,1)
            ON CONFLICT (tenant_id,usage_date)
            DO UPDATE SET requests=daily_usage.requests+1 WHERE daily_usage.requests < ?
            """, p.tenantId(), date, p.dailyLimit());
        if (modified == 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Daily request limit reached");
    }

    public void record(Auth.Principal p, UUID id, String status, String model, boolean hit,
                       long latency, int input, int output) {
        db.update("""
            INSERT INTO request_history(id,tenant_id,status,model,cache_hit,latency_ms,prompt_chars,response_chars)
            VALUES (?,?,?,?,?,?,?,?)
            """, id, p.tenantId(), status, model, hit, latency, input, output);
    }

    public Stats stats(Auth.Principal p) {
        Integer today = db.queryForObject(
            "SELECT COALESCE(SUM(requests),0) FROM daily_usage WHERE tenant_id=? AND usage_date=?",
            Integer.class, p.tenantId(), LocalDate.now(ZoneOffset.UTC));
        return db.queryForObject("""
            SELECT COUNT(*) FILTER (WHERE status='SUCCESS'),
                   COUNT(*) FILTER (WHERE cache_hit AND status='SUCCESS'),
                   COALESCE(AVG(latency_ms) FILTER (WHERE status='SUCCESS'),0)
            FROM request_history WHERE tenant_id=?
            """, (rs,n) -> new Stats(today, p.dailyLimit(), rs.getLong(1), rs.getLong(2),
                  rs.getDouble(3)), p.tenantId());
    }

    public List<History> history(Auth.Principal p) {
        p.requireAdmin();
        return db.query("""
            SELECT id,created_at,status,model,cache_hit,latency_ms,prompt_chars,response_chars
            FROM request_history WHERE tenant_id=? ORDER BY created_at DESC LIMIT 100
            """, (rs,n) -> new History(rs.getString(1),rs.getString(2),rs.getString(3),
                 rs.getString(4),rs.getBoolean(5),rs.getLong(6),rs.getInt(7),rs.getInt(8)), p.tenantId());
    }
}
