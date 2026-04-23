package com.ratelimiter.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * Configures the Spring Data Redis infrastructure.
 *
 * <p>{@link StringRedisTemplate} is used throughout the application so that
 * keys and values are stored as plain UTF-8 strings — human-readable in
 * Redis CLI and compatible with Lua scripts used later for atomic operations.
 */
@Configuration
public class RedisConfig {

    /**
     * Provides a {@link StringRedisTemplate} with explicit string serializers
     * for both keys and values.
     *
     * <p>Spring Boot auto-configures the {@link RedisConnectionFactory}
     * (Lettuce-backed) from {@code application.yml}; we simply receive it here.
     *
     * @param connectionFactory auto-configured Lettuce connection factory
     * @return configured {@link StringRedisTemplate} bean
     */
    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        StringRedisTemplate template = new StringRedisTemplate();
        template.setConnectionFactory(connectionFactory);
        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());
        template.setHashValueSerializer(new StringRedisSerializer());
        template.afterPropertiesSet();
        return template;
    }
}
