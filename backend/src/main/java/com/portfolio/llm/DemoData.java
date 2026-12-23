package com.portfolio.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class DemoData {
    @Bean
    ApplicationRunner seed(JdbcTemplate db,
          @Value("${platform.demo-enabled}") boolean enabled,
          @Value("${platform.demo-key-a}") String a,
          @Value("${platform.demo-key-b}") String b,
          @Value("${platform.demo-member-key}") String member,
          @Value("${platform.daily-limit}") int limit) {
        return args -> {
            if (!enabled) return;
            if (a.length() < 20 || b.length() < 20 || member.length() < 20 ||
                a.equals(b) || a.equals(member) || b.equals(member))
                throw new IllegalArgumentException("Demo keys must be distinct and at least 20 characters");
            for (String id : new String[]{"atlas","nova"}) {
                db.update("INSERT INTO tenants VALUES (?, ?, ?) ON CONFLICT (id) DO UPDATE SET daily_limit=EXCLUDED.daily_limit",
                    id, id.equals("atlas") ? "Atlas Operations" : "Nova Research", limit);
            }
            // Only demo tenant keys are rotated; the seed is disabled by default.
            db.update("DELETE FROM api_keys WHERE tenant_id IN ('atlas','nova')");
            db.update("INSERT INTO api_keys VALUES (?, 'atlas', 'ADMIN')", Auth.hash(a));
            db.update("INSERT INTO api_keys VALUES (?, 'nova', 'ADMIN')", Auth.hash(b));
            db.update("INSERT INTO api_keys VALUES (?, 'atlas', 'MEMBER')", Auth.hash(member));
        };
    }
}
