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
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;

/**
 * Redis configuration for distributed rate limiting.
 * Provides RedisTemplate configuration with proper serializers.
 */
@Configuration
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
}
