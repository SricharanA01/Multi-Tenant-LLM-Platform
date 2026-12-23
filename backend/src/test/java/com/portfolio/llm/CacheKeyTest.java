package com.portfolio.llm;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CacheKeyTest {
    @Test void keyIsStableAndScopedToTenantModelAndPrompt() {
        var a=Inference.cacheKey("a","m","hello");
        assertEquals(a,Inference.cacheKey("a","m","hello"));
        assertNotEquals(a,Inference.cacheKey("b","m","hello"));
        assertNotEquals(a,Inference.cacheKey("a","n","hello"));
        assertNotEquals(a,Inference.cacheKey("a","m","world"));
        assertFalse(a.contains("hello"));
    }
}
