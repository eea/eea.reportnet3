package org.eea.security.jwt.utils;

import static org.keycloak.TokenVerifier.IS_ACTIVE;
import static org.keycloak.TokenVerifier.SUBJECT_EXISTS_CHECK;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.annotation.PostConstruct;
import org.eea.security.jwt.data.CacheTokenVO;
import org.eea.security.jwt.data.TokenDataVO;
import org.keycloak.TokenVerifier;
import org.keycloak.common.VerificationException;
import org.keycloak.representations.AccessToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Header;
import io.jsonwebtoken.Jwt;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import lombok.extern.slf4j.Slf4j;

/**
 * The type Jwt token provider.
 */
@Component

/** The Constant log. */
@Slf4j
public class JwtTokenProvider {


  /** The Constant LOG_ERROR. */
  private static final Logger LOG_ERROR = LoggerFactory.getLogger("error_logger");

  /** The public key value. */
  @Value("${eea.keycloak.publicKey}")
  private String publicKeyValue;

  /** The public key. */
  private PublicKey publicKey;

  /** The external public key values. */
  @Value("${eea.external.publicKeys:#{null}}")
  private List<String> externalPublicKeyValues;

  /** The external public keys. */
  private Map<String, PublicKey> externalPublicKeys;

  /**
   * The audiences external tokens must be issued for, as "issuer:audience" entries. Optional: an
   * issuer without an entry is not checked for audience.
   */
  @Value("${eea.external.audiences:#{null}}")
  private List<String> externalAudienceValues;

  /** The external audiences, by issuer. */
  private Map<String, String> externalAudiences = new HashMap<>();


  /** The security redis template. */
  @Autowired
  @Qualifier("securityRedisTemplate")
  private RedisTemplate<String, CacheTokenVO> securityRedisTemplate;

  /**
   * Create public key.
   *
   * @throws NoSuchAlgorithmException the no such algorithm exception
   * @throws InvalidKeySpecException the invalid key spec exception
   * @throws CertificateException the certificate exception
   */
  @PostConstruct
  private void createPublicKey()
      throws NoSuchAlgorithmException, InvalidKeySpecException, CertificateException {
    this.externalPublicKeys = new HashMap<>();
    // Configure publicKey for Keycloak as it is the main Token Generator
    this.publicKey = retrievePubliKeyFromString(publicKeyValue);

    // Configure the rest of public keys the external systems in which Reportnet is going to trust
    // Token Generators
    if (null != externalPublicKeyValues && externalPublicKeyValues.size() > 0) {
      for (String providerKey : externalPublicKeyValues) {
        String[] providerKeyArray = providerKey.split(":");
        String issuer = providerKeyArray[0];
        String pkValue = providerKeyArray[1];

        if (pkValue.startsWith("-----BEGIN CERTIFICATE-----")
            && pkValue.endsWith("-----END CERTIFICATE-----")) {
          // is a Certificate
          this.externalPublicKeys.put(issuer,
              this.retrievePubliKeyFromCertifiate(
                  pkValue.replace("-----BEGIN CERTIFICATE-----", "-----BEGIN CERTIFICATE-----\n")
                      .replace("-----END CERTIFICATE-----", "\n-----END CERTIFICATE-----")));
        } else {
          this.externalPublicKeys.put(issuer, this.retrievePubliKeyFromString(pkValue));
        }
      }
    }
    this.externalAudiences = loadExternalAudiences(externalAudienceValues);
  }

  /**
   * Loads the "issuer:audience" entries. The audience may itself contain colons (e.g. a URL).
   *
   * @param values the configured entries, may be null
   *
   * @return the audiences by issuer
   */
  private static Map<String, String> loadExternalAudiences(List<String> values) {
    Map<String, String> audiences = new HashMap<>();
    if (null != values) {
      for (String value : values) {
        String[] issuerAndAudience = value.split(":", 2);
        if (issuerAndAudience.length == 2 && StringUtils.hasText(issuerAndAudience[1])) {
          audiences.put(issuerAndAudience[0].trim(), issuerAndAudience[1].trim());
        }
      }
    }
    return audiences;
  }


  /**
   * Retrieve token json web token from token cache.
   *
   * @param authToken the auth token
   *
   * @return the json web token
   *
   * @throws VerificationException the verification exception
   */
  public TokenDataVO retrieveToken(String authToken) throws VerificationException {
    String cachedToken = retrieveAccessToken(authToken);

    if (StringUtils.hasText(cachedToken)) {
      return parseToken(cachedToken);
    } else {
      throw new VerificationException("Error: Could not retrieve token from Cache");
    }
  }

  /**
   * Parse a JWT Token extracting the more relevant data from the JWT into a TokenDataVO.
   *
   * @param jwt the jwt token
   *
   * @return the token data vo
   *
   * @throws VerificationException the verification exception
   * @see TokenDataVO
   */
  public TokenDataVO parseToken(String jwt) throws VerificationException {

    TokenVerifier tokenVerifier = TokenVerifier.create(jwt, AccessToken.class).publicKey(publicKey)
        .withChecks(SUBJECT_EXISTS_CHECK, IS_ACTIVE).verify();

    AccessToken token = (AccessToken) tokenVerifier.getToken();

    TokenDataVO tokenDataVO = new TokenDataVO();
    tokenDataVO.setOtherClaims(token.getOtherClaims());
    tokenDataVO.setPreferredUsername(token.getPreferredUsername());
    tokenDataVO.setUserId(token.getSubject());
    if (null != token.getRealmAccess()) {
      tokenDataVO.setRoles(token.getRealmAccess().getRoles());
    }
    Date tokenTime =
        new Date(TimeUnit.MILLISECONDS.convert(token.getExpiration(), TimeUnit.SECONDS));
    Date timeNow = new Date();
    Long diff = tokenTime.getTime() - timeNow.getTime();// it should be 5 minutes as initial time
    tokenDataVO.setExpiration(diff.intValue());
    return tokenDataVO;
  }

  /**
   * Parse a token generated by an external trusted application to retrieve the user email. The
   * token must be signed by the key configured for its issuer, carry an
   * expiration date and an email, and, when an audience is configured for the issuer, be issued for
   * that audience. Any other token is rejected.
   *
   * @param jwt the jwt
   *
   * @return the user's email, or null if the token is not accepted
   */
  public String retrieveUserEmail(String jwt) {
    try {
      // Read the issuer and algorithm without trusting them, only to choose the key to verify with
      int endBodyIndex = jwt.lastIndexOf('.');
      String withoutSignature = jwt.substring(0, endBodyIndex + 1);
      Jwt<Header, Claims> untrusted = Jwts.parser().parseClaimsJwt(withoutSignature);
      String issuer = untrusted.getBody().getIssuer();
      PublicKey publicKey = null == issuer ? null : this.externalPublicKeys.get(issuer);
      if (publicKey == null) {
        log.warn("No public key for issuer {}", issuer);
        return null;
      }

      JwtParser parser = Jwts.parser().setSigningKey(publicKey).requireIssuer(issuer);
      String audience = this.externalAudiences.get(issuer);
      if (null != audience) {
        parser.requireAudience(audience);
      }
      // parseClaimsJws only accepts signed tokens, and verifies the signature
      Claims claims = parser.parseClaimsJws(jwt).getBody();
      if (null == claims.getExpiration()) {
        log.warn("Rejected external token of issuer {}: no expiration", issuer);
        return null;
      }
      Object email = claims.get("email");
      if (null == email || !StringUtils.hasText(email.toString())) {
        log.warn("Rejected external token of issuer {}: no email", issuer);
        return null;
      }
      return email.toString();
    } catch (JwtException | IllegalArgumentException e) {
      log.warn("Rejected external token: {}", e.getClass().getSimpleName());
      return null;
    }
  }

  /**
   * Retrieve access token string from redis if exists, otherwise retrieves keyToken input
   * parameter.
   *
   * @param keyToken the key token
   *
   * @return the string
   */
  public String retrieveAccessToken(String keyToken) {
    CacheTokenVO result = securityRedisTemplate.opsForValue().get(keyToken);

    return null != result ? result.getAccessToken() : keyToken;
  }

  /**
   * Retrieve refresh token string from redis if exists, otherwise retrieves keyToken input
   * parameter.
   *
   * @param keyToken the key token
   *
   * @return the string
   */
  public String retrieveRefreshToken(String keyToken) {
    CacheTokenVO result = securityRedisTemplate.opsForValue().get(keyToken);

    return result != null ? result.getRefreshToken() : null;
  }

  /**
   * Retrieve publi key from certifiate.
   *
   * @param certificate the certificate
   * @return the public key
   * @throws CertificateException the certificate exception
   */
  private PublicKey retrievePubliKeyFromCertifiate(String certificate) throws CertificateException {
    byte[] certBytes = certificate.getBytes(java.nio.charset.StandardCharsets.UTF_8);

    CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
    InputStream in = new ByteArrayInputStream(certBytes);
    X509Certificate x509Certificate = (X509Certificate) certFactory.generateCertificate(in);

    return x509Certificate.getPublicKey();
  }

  /**
   * Retrieve publi key from string.
   *
   * @param publicKeyValue the public key value
   * @return the public key
   * @throws CertificateException the certificate exception
   * @throws NoSuchAlgorithmException the no such algorithm exception
   * @throws InvalidKeySpecException the invalid key spec exception
   */
  private PublicKey retrievePubliKeyFromString(String publicKeyValue)
      throws CertificateException, NoSuchAlgorithmException, InvalidKeySpecException {
    X509EncodedKeySpec X509publicKey =
        new X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyValue.getBytes()));
    KeyFactory kf = null;
    kf = KeyFactory.getInstance("RSA");
    return kf.generatePublic(X509publicKey);
  }
}
