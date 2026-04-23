package com.ratelimiter;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests covering the full request flow:
 * HTTP call → Controller → Service → Redis → response.
 *
 * <p>A real Redis instance is started automatically via Testcontainers, so
 * these tests validate the actual Lua script and connection behaviour, not mocks.
 *
 * <p>Tests run with {@code rate-limiter.strategy=LUA} to exercise the most
 * complex path (Redis + Lua script). Capacity is overridden to {@code 5}
 * to keep test loops short.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "rate-limiter.strategy=LUA",
                "rate-limiter.capacity=5",
                "rate-limiter.refill-rate-per-minute=5",
                "rate-limiter.metrics.file-path=/tmp/test-metrics.csv"
        }
)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("Rate Limiter Integration Tests (Real Redis via Testcontainers)")
class RateLimiterIntegrationTest {

    // ─── Redis container — shared across all tests in this class ─────────────

    @Container
    @SuppressWarnings("resource")
    static GenericContainer<?> redis =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    /** Wire Spring's Redis connection to the container's dynamic port. */
    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired MockMvc           mockMvc;
    @Autowired StringRedisTemplate redisTemplate;

    // ─── Setup / teardown ────────────────────────────────────────────────────

    /** Flush Redis and reset the admin state before each test for isolation. */
    @BeforeEach
    void setUp() throws Exception {
        // Flush all Redis keys
        redisTemplate.getConnectionFactory()
                .getConnection()
                .serverCommands()
                .flushAll();

        // Reset in-memory counters via the admin endpoint
        mockMvc.perform(post("/admin/reset"))
               .andExpect(status().isOk());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. First request always returns 200
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("1. First request for a new user is allowed (200 OK)")
    void firstRequestAllowed() throws Exception {
        mockMvc.perform(get("/api/request").param("user_id", "it-user-1"))
               .andExpect(status().isOk());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. Requests exhausting capacity → 429
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("2. Requests up to capacity allowed, then 429")
    void requestsUpToCapacityThenBlocked() throws Exception {
        String userId = "it-user-2";

        // First 5 requests must be 200 (capacity = 5)
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/request").param("user_id", userId))
                   .andExpect(status().isOk());
        }

        // 6th request must be 429
        mockMvc.perform(get("/api/request").param("user_id", userId))
               .andExpect(status().isTooManyRequests());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. Redis key is created after first request
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("3. Redis bucket key is created after first request")
    void redisKeyCreatedAfterRequest() throws Exception {
        String userId = "it-user-3";

        mockMvc.perform(get("/api/request").param("user_id", userId))
               .andExpect(status().isOk());

        // The Lua strategy stores state in a Redis hash keyed "rate_limit:user:<userId>"
        Boolean exists = redisTemplate.hasKey("rate_limit:user:" + userId);
        assertThat(exists).isTrue();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. Different users have independent rate limits
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("4. Different users have independent buckets")
    void differentUsersAreIndependent() throws Exception {
        String userA = "it-user-4a";
        String userB = "it-user-4b";

        // Exhaust userA
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/request").param("user_id", userA))
                   .andExpect(status().isOk());
        }
        // userA is now blocked
        mockMvc.perform(get("/api/request").param("user_id", userA))
               .andExpect(status().isTooManyRequests());

        // userB is unaffected
        mockMvc.perform(get("/api/request").param("user_id", userB))
               .andExpect(status().isOk());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Admin reset clears Redis keys and allows fresh requests
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("5. POST /admin/reset clears state and allows fresh requests")
    void adminResetClearsState() throws Exception {
        String userId = "it-user-5";

        // Exhaust bucket
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/request").param("user_id", userId))
                   .andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/request").param("user_id", userId))
               .andExpect(status().isTooManyRequests());

        // Reset via admin endpoint
        mockMvc.perform(post("/admin/reset"))
               .andExpect(status().isOk());

        // User should be allowed again
        mockMvc.perform(get("/api/request").param("user_id", userId))
               .andExpect(status().isOk());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. Stats endpoint returns correct counts
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("6. GET /admin/stats reflects correct allowed and blocked counts")
    void statsReflectCorrectCounts() throws Exception {
        String userId = "it-user-6";

        // 5 allowed + 2 blocked
        for (int i = 0; i < 7; i++) {
            mockMvc.perform(get("/api/request").param("user_id", userId));
        }

        String body = mockMvc.perform(
                get("/admin/stats").param("user_id", userId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("\"total\":7");
        assertThat(body).contains("\"allowed\":5");
        assertThat(body).contains("\"blocked\":2");
    }
}
