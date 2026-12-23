package com.portfolio.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Auth {
    private final JdbcTemplate db;
    public Auth(JdbcTemplate db) { this.db = db; }

    public record Principal(String tenantId, String name, String role, int dailyLimit) {
        public void requireAdmin() {
            if (!role.equals("ADMIN")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    public Principal authenticate(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ") ||
                authorization.length() > 512 || authorization.length() <= 7) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        var results = db.query("""
            SELECT t.id, t.name, k.role, t.daily_limit
            FROM api_keys k JOIN tenants t ON t.id=k.tenant_id
            WHERE k.key_hash=?
            """, (rs, n) -> new Principal(rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getInt(4)), hash(authorization.substring(7)));
        if (results.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return results.getFirst();
    }

    public static String hash(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
