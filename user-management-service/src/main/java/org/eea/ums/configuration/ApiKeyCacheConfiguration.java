package org.eea.ums.configuration;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;

/**
 * Redis cache configuration of the user management service.
 *
 * <p>The only cache of this service is "api_key" (API key to authenticated identity). Its
 * entries must expire, so that changes of the user's groups, roles or status reach API-key
 * sessions within a bounded time (VG-039). Spring Boot uses this bean instead of the
 * spring.cache.redis.* properties.</p>
 */
@Configuration
public class ApiKeyCacheConfiguration {

  /**
   * Redis cache configuration: the Spring Boot defaults (JDK serialization with the application
   * class loader, "cacheName::" key prefix, null values allowed) plus a time to live.
   *
   * @param ttlMinutes the time to live of a cache entry, in minutes
   * @return the redis cache configuration
   */
  @Bean
  public RedisCacheConfiguration redisCacheConfiguration(
      @Value("${eea.ums.apiKey.cache.ttlMinutes:10}") long ttlMinutes) {
    if (ttlMinutes <= 0) {
      throw new IllegalArgumentException(
          "eea.ums.apiKey.cache.ttlMinutes must be greater than 0, found " + ttlMinutes);
    }
    return RedisCacheConfiguration.defaultCacheConfig(getClass().getClassLoader())
        .entryTtl(Duration.ofMinutes(ttlMinutes));
  }
}
