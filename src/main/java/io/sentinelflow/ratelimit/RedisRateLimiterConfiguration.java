package io.sentinelflow.ratelimit;

import io.netty.resolver.DefaultAddressResolverGroup;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;

import java.util.concurrent.Executor;

/**
 * Redis configuration for distributed rate limiting.
 * Provides RedisTemplate configuration with proper serializers and async support.
 */
@Configuration
@EnableAsync
public class RedisRateLimiterConfiguration {
    
    @Bean
    @ConditionalOnProperty(name = "ratelimiter.redis.enabled", havingValue = "true", matchIfMissing = true)
    public RedisTemplate<String, Object> rateLimiterRedisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        
        // Use String serialization for keys
        template.setKeySerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());
        
        // Use Jackson 3 JSON serialization with an explicit type allow-list.
        var typeValidator = BasicPolymorphicTypeValidator.builder()
            .allowIfSubType("io.sentinelflow.")
            .allowIfSubType("java.lang.")
            .allowIfSubType("java.util.")
            .allowIfSubTypeIsArray()
            .build();
        var jsonSerializer = GenericJacksonJsonRedisSerializer.builder()
            .enableDefaultTyping(typeValidator)
            .build();
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);
        
        // Enable transaction support for better consistency
        template.setEnableTransactionSupport(true);
        
        template.afterPropertiesSet();
        return template;
    }
    
    /**
     * Look up the Redis address through the JVM, which asks again after 30 seconds. The client's own cache
     * follows the DNS record, 10 minutes in Docker, and keeps trying the old address of a restarted Redis.
     */
    @Bean
    public ClientResourcesBuilderCustomizer redisAddressLookup() {
        return builder -> builder.addressResolverGroup(DefaultAddressResolverGroup.INSTANCE);
    }
    
    /**
     * Thread pool executor for async rate limiter operations like cleanup tasks.
     */
    @Bean(name = "rateLimiterTaskExecutor")
    public Executor rateLimiterTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("RateLimiter-Async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }
}
