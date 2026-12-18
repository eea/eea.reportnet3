package org.eea.ums.configuration;

import java.time.Duration;
import org.junit.Assert;
import org.junit.Test;
import org.springframework.data.redis.cache.RedisCacheConfiguration;

/**
 * The Class ApiKeyCacheConfigurationTest.
 */
public class ApiKeyCacheConfigurationTest {

  /**
   * The configured time to live is applied, and the Spring Boot defaults are kept (VG-039).
   */
  @Test
  public void redisCacheConfigurationHasTtl() {
    RedisCacheConfiguration configuration =
        new ApiKeyCacheConfiguration().redisCacheConfiguration(10L);

    Assert.assertEquals(Duration.ofMinutes(10), configuration.getTtl());
    Assert.assertTrue(configuration.getAllowCacheNullValues());
    Assert.assertTrue(configuration.usePrefix());
    Assert.assertEquals("api_key::", configuration.getKeyPrefixFor("api_key"));
  }

  /**
   * A time to live of 0 would mean "never expire" in Redis, so it is refused (VG-039).
   */
  @Test(expected = IllegalArgumentException.class)
  public void redisCacheConfigurationRefusesZeroTtl() {
    new ApiKeyCacheConfiguration().redisCacheConfiguration(0L);
  }

  /**
   * A negative time to live is refused (VG-039).
   */
  @Test(expected = IllegalArgumentException.class)
  public void redisCacheConfigurationRefusesNegativeTtl() {
    new ApiKeyCacheConfiguration().redisCacheConfiguration(-1L);
  }
}
