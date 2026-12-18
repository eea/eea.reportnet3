package org.eea.ums.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.when;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.apache.commons.codec.digest.DigestUtils;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.vo.ums.ResourceAccessVO;
import org.eea.interfaces.vo.ums.ResourceAssignationVO;
import org.eea.interfaces.vo.ums.ResourceInfoVO;
import org.eea.interfaces.vo.ums.TokenVO;
import org.eea.interfaces.vo.ums.enums.AccessScopeEnum;
import org.eea.interfaces.vo.ums.enums.ResourceGroupEnum;
import org.eea.interfaces.vo.ums.enums.ResourceTypeEnum;
import org.eea.interfaces.vo.ums.enums.SecurityRoleEnum;
import org.eea.security.jwt.data.CacheTokenVO;
import org.eea.security.jwt.data.TokenDataVO;
import org.eea.security.jwt.utils.JwtTokenProvider;
import org.eea.ums.mapper.GroupInfoMapper;
import org.eea.ums.service.keycloak.model.GroupInfo;
import org.eea.ums.service.keycloak.model.TokenInfo;
import org.eea.ums.service.keycloak.service.KeycloakConnectorService;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.keycloak.common.VerificationException;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;

/**
 * The Class KeycloakSecurityProviderInterfaceServiceTest.
 */
public class KeycloakSecurityProviderInterfaceServiceTest {

  /**
   * The keycloak security provider interface service.
   */
  @InjectMocks
  private KeycloakSecurityProviderInterfaceService keycloakSecurityProviderInterfaceService;

  /**
   * The keycloak connector service.
   */
  @Mock
  private KeycloakConnectorService keycloakConnectorService;

  /**
   * The group info mapper.
   */
  @Mock
  private GroupInfoMapper groupInfoMapper;

  /**
   * The jwt token provider.
   */
  @Mock
  private JwtTokenProvider jwtTokenProvider;

  /**
   * The security redis template.
   */
  @Mock
  private RedisTemplate<String, CacheTokenVO> securityRedisTemplate;

  /**
   * The string redis template, holding the logout index (refresh token hash to session key).
   */
  @Mock
  private StringRedisTemplate stringRedisTemplate;

  /**
   * The cache manager.
   */
  @Mock
  private CacheManager cacheManager;

  /**
   * The api_key cache.
   */
  @Mock
  private Cache apiKeyCache;

  /**
   * Sets the up.
   *
   * @throws Exception the exception
   */
  @Before
  public void setUp() throws Exception {
    MockitoAnnotations.openMocks(this);
  }

  /**
   * Do login.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void doLogin() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshExpiresIn(System.currentTimeMillis());
    TokenDataVO tokenDataVO = new TokenDataVO();
    Map<String, Object> claims = new HashMap<>();
    List<String> roles = new ArrayList<>();
    roles.add("/LEAD_REPORTER");
    claims.put("user_groups", roles);
    tokenDataVO.setOtherClaims(claims);
    when(jwtTokenProvider.parseToken("token")).thenReturn(tokenDataVO);
    when(keycloakConnectorService.generateToken(Mockito.anyString(), Mockito.anyString()))
        .thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);
    TokenVO token = keycloakSecurityProviderInterfaceService.doLogin("user1", "1234");
    Assert.assertNotNull(token);
    Assert.assertNotNull(token.getAccessToken());
  }

  /**
   * Do admin login.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void doAdminLogin() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshExpiresIn(System.currentTimeMillis());
    TokenDataVO tokenDataVO = new TokenDataVO();
    Map<String, Object> claims = new HashMap<>();
    List<String> roles = new ArrayList<>();
    roles.add("/LEAD_REPORTER");
    claims.put("user_groups", roles);
    tokenDataVO.setOtherClaims(claims);
    when(jwtTokenProvider.parseToken("token")).thenReturn(tokenDataVO);
    when(keycloakConnectorService.generateAdminToken(Mockito.anyString(), Mockito.anyString()))
        .thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);

    TokenVO token = keycloakSecurityProviderInterfaceService.doLogin("user1", "1234", true);
    Assert.assertNotNull(token);
    Assert.assertNotNull(token.getAccessToken());
  }

  /**
   * Do not admin login.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void doNotAdminLogin() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshExpiresIn(System.currentTimeMillis());
    TokenDataVO tokenDataVO = new TokenDataVO();
    Map<String, Object> claims = new HashMap<>();
    List<String> roles = new ArrayList<>();
    roles.add("/LEAD_REPORTER");
    claims.put("user_groups", roles);
    tokenDataVO.setOtherClaims(claims);
    when(jwtTokenProvider.parseToken("token")).thenReturn(tokenDataVO);
    when(keycloakConnectorService.generateToken(Mockito.anyString(), Mockito.anyString()))
        .thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);

    TokenVO token = keycloakSecurityProviderInterfaceService.doLogin("user1", "1234", false);
    Assert.assertNotNull(token);
    Assert.assertNotNull(token.getAccessToken());
  }

  /**
   * Do login by code.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void doLoginByCode() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshExpiresIn(System.currentTimeMillis());
    TokenDataVO tokenDataVO = new TokenDataVO();

    Map<String, Object> claims = new HashMap<>();
    List<String> roles = new ArrayList<>();
    roles.add("/LEAD_REPORTER");
    claims.put("user_groups", roles);
    tokenDataVO.setOtherClaims(claims);
    when(jwtTokenProvider.parseToken("token")).thenReturn(tokenDataVO);
    when(keycloakConnectorService.generateToken(Mockito.anyString())).thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);

    TokenVO token = keycloakSecurityProviderInterfaceService.doLogin("code");
    Assert.assertNotNull(token);
    Assert.assertNotNull(token.getAccessToken());
  }

  /**
   * Refresh token.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void refreshToken() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshExpiresIn(System.currentTimeMillis());
    TokenDataVO tokenDataVO = new TokenDataVO();
    Map<String, Object> claims = new HashMap<>();
    List<String> roles = new ArrayList<>();
    roles.add("/LEAD_REPORTER");
    claims.put("user_groups", roles);
    tokenDataVO.setOtherClaims(claims);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);

    when(jwtTokenProvider.parseToken("token")).thenReturn(tokenDataVO);
    when(keycloakConnectorService.refreshToken(Mockito.anyString())).thenReturn(tokenInfo);
    TokenVO token = keycloakSecurityProviderInterfaceService.refreshToken("1234");
    Assert.assertNotNull(token);
    Assert.assertNotNull(token.getAccessToken());
  }

  /**
   * Check access permission.
   */
  @Test
  public void checkAccessPermission() {
    when(keycloakConnectorService.checkUserPermision("Dataflow",
        new AccessScopeEnum[] {AccessScopeEnum.CREATE})).thenReturn("PERMIT");
    AccessScopeEnum[] scopes = new AccessScopeEnum[] {AccessScopeEnum.CREATE};
    boolean checkedAccessPermission =
        keycloakSecurityProviderInterfaceService.checkAccessPermission("Dataflow", scopes);
    Assert.assertTrue(checkedAccessPermission);
  }


  /**
   * Gets the users.
   *
   * @return the users
   */
  @Test(expected = UnsupportedOperationException.class)
  public void getUsers() {
    keycloakSecurityProviderInterfaceService.getUsers("");

  }

  /**
   * Creates the resource instance.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createResourceInstance() throws EEAException {
    ResourceInfoVO resourceInfoVO = new ResourceInfoVO();
    resourceInfoVO.setResourceId(1l);
    resourceInfoVO.setSecurityRoleEnum(SecurityRoleEnum.LEAD_REPORTER);
    resourceInfoVO.setResourceTypeEnum(ResourceTypeEnum.DATAFLOW);

    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);
    CacheTokenVO tokenVO = new CacheTokenVO();

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);
    when(operations.get(Mockito.anyString())).thenReturn(tokenVO);
    keycloakSecurityProviderInterfaceService.createResourceInstance(resourceInfoVO);
    Mockito.verify(this.keycloakConnectorService, Mockito.times(1))
        .createGroupDetail(Mockito.any(GroupInfo.class));
  }

  /**
   * Gets the resources by user.
   *
   * @return the resources by user
   */
  @Test
  public void getResourcesByUser() {
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setId("1");
    groupInfo.setName("Dataflow-1-LEAD_REPORTER");
    groupInfo.setPath("/path");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsByUser(Mockito.anyString())).thenReturn(groupInfos);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);
    CacheTokenVO tokenVO = new CacheTokenVO();

    when(securityRedisTemplate.opsForValue()).thenReturn(operations);
    when(operations.get(Mockito.anyString())).thenReturn(tokenVO);
    List<ResourceAccessVO> result =
        keycloakSecurityProviderInterfaceService.getResourcesByUser("user1");
    Assert.assertNotNull(result);
    Assert.assertEquals(1, result.size());
    Assert.assertEquals(ResourceTypeEnum.DATAFLOW, result.get(0).getResource());
    Assert.assertEquals(SecurityRoleEnum.LEAD_REPORTER, result.get(0).getRole());
  }

  /**
   * Do logout.
   */
  @Test
  public void doLogout() {
    ValueOperations<String, String> stringOperations = Mockito.mock(ValueOperations.class);
    when(stringRedisTemplate.opsForValue()).thenReturn(stringOperations);
    keycloakSecurityProviderInterfaceService.doLogout("authToken");
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).logout("authToken");
  }

  /**
   * Login with a refresh token stores the logout index: hash of the refresh token to the session
   * key, with the same lifetime as the session.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void doLoginStoresLogoutIndex() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshToken("refresh-1");
    tokenInfo.setRefreshExpiresIn(1800L);
    when(jwtTokenProvider.parseToken("token")).thenReturn(new TokenDataVO());
    when(keycloakConnectorService.generateToken(Mockito.anyString())).thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);
    when(securityRedisTemplate.opsForValue()).thenReturn(operations);
    ValueOperations<String, String> stringOperations = Mockito.mock(ValueOperations.class);
    when(stringRedisTemplate.opsForValue()).thenReturn(stringOperations);

    TokenVO token = keycloakSecurityProviderInterfaceService.doLogin("code");

    Mockito.verify(operations).set(Mockito.eq(token.getAccessToken()),
        Mockito.any(CacheTokenVO.class), Mockito.eq(1800L), Mockito.eq(TimeUnit.SECONDS));
    Mockito.verify(stringOperations).set(logoutIndexKey("refresh-1"), token.getAccessToken(),
        1800L, TimeUnit.SECONDS);
  }

  /**
   * Refresh stores the logout index for the new session key.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void refreshTokenStoresLogoutIndex() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshToken("refresh-2");
    tokenInfo.setRefreshExpiresIn(1800L);
    when(jwtTokenProvider.parseToken("token")).thenReturn(new TokenDataVO());
    when(keycloakConnectorService.refreshToken("refresh-1")).thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);
    when(securityRedisTemplate.opsForValue()).thenReturn(operations);
    ValueOperations<String, String> stringOperations = Mockito.mock(ValueOperations.class);
    when(stringRedisTemplate.opsForValue()).thenReturn(stringOperations);

    TokenVO token = keycloakSecurityProviderInterfaceService.refreshToken("refresh-1");

    Mockito.verify(stringOperations).set(logoutIndexKey("refresh-2"), token.getAccessToken(),
        1800L, TimeUnit.SECONDS);
  }

  /**
   * Login without a refresh token stores no logout index.
   *
   * @throws VerificationException the verification exception
   */
  @Test
  public void doLoginWithoutRefreshTokenStoresNoLogoutIndex() throws VerificationException {
    TokenInfo tokenInfo = new TokenInfo();
    tokenInfo.setAccessToken("token");
    tokenInfo.setRefreshExpiresIn(1800L);
    when(jwtTokenProvider.parseToken("token")).thenReturn(new TokenDataVO());
    when(keycloakConnectorService.generateToken(Mockito.anyString())).thenReturn(tokenInfo);
    ValueOperations<String, CacheTokenVO> operations = Mockito.mock(ValueOperations.class);
    when(securityRedisTemplate.opsForValue()).thenReturn(operations);

    keycloakSecurityProviderInterfaceService.doLogin("code");

    Mockito.verifyNoInteractions(stringRedisTemplate);
  }

  /**
   * Logout removes the session key and the logout index, so a copied session key stops working at
   * once.
   */
  @Test
  public void doLogoutRemovesSessionAndLogoutIndex() {
    ValueOperations<String, String> stringOperations = Mockito.mock(ValueOperations.class);
    when(stringRedisTemplate.opsForValue()).thenReturn(stringOperations);
    when(stringOperations.get(logoutIndexKey("refresh-1"))).thenReturn("session-key");

    keycloakSecurityProviderInterfaceService.doLogout("refresh-1");

    Mockito.verify(keycloakConnectorService).logout("refresh-1");
    Mockito.verify(securityRedisTemplate).delete("session-key");
    Mockito.verify(stringRedisTemplate).delete(logoutIndexKey("refresh-1"));
  }

  /**
   * Logout still removes the session when Keycloak fails, and the Keycloak error still reaches the
   * caller.
   */
  @Test
  public void doLogoutRemovesSessionWhenKeycloakFails() {
    ValueOperations<String, String> stringOperations = Mockito.mock(ValueOperations.class);
    when(stringRedisTemplate.opsForValue()).thenReturn(stringOperations);
    when(stringOperations.get(logoutIndexKey("refresh-1"))).thenReturn("session-key");
    Mockito.doThrow(new IllegalStateException("keycloak down")).when(keycloakConnectorService)
        .logout("refresh-1");

    try {
      keycloakSecurityProviderInterfaceService.doLogout("refresh-1");
      Assert.fail("The Keycloak error must reach the caller");
    } catch (IllegalStateException e) {
      assertEquals("keycloak down", e.getMessage());
    }

    Mockito.verify(securityRedisTemplate).delete("session-key");
    Mockito.verify(stringRedisTemplate).delete(logoutIndexKey("refresh-1"));
  }

  /**
   * Logout of a session created before the logout index existed only calls Keycloak, as before.
   */
  @Test
  public void doLogoutWithoutLogoutIndexOnlyCallsKeycloak() {
    ValueOperations<String, String> stringOperations = Mockito.mock(ValueOperations.class);
    when(stringRedisTemplate.opsForValue()).thenReturn(stringOperations);

    keycloakSecurityProviderInterfaceService.doLogout("refresh-1");

    Mockito.verify(keycloakConnectorService).logout("refresh-1");
    Mockito.verify(securityRedisTemplate, Mockito.never()).delete(Mockito.anyString());
  }

  /**
   * Logout without a refresh token only calls Keycloak and doesn't touch the cache.
   */
  @Test
  public void doLogoutWithoutRefreshTokenOnlyCallsKeycloak() {
    keycloakSecurityProviderInterfaceService.doLogout("");

    Mockito.verify(keycloakConnectorService).logout("");
    Mockito.verifyNoInteractions(stringRedisTemplate);
    Mockito.verify(securityRedisTemplate, Mockito.never()).delete(Mockito.anyString());
  }

  /**
   * The expected logout index key, computed independently of the service (commons-codec).
   *
   * @param refreshToken the refresh token
   * @return the logout index key
   */
  private static String logoutIndexKey(String refreshToken) {
    return "ums:logout:" + DigestUtils.sha256Hex(refreshToken);
  }

  /**
   * Adds the user to user group.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void addUserToUserGroup() throws EEAException {
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setId("idGroupInfo");
    groupInfo.setName("Dataflow-1-DATA_CUSTODIAN");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString())).thenReturn(groupInfos);
    keycloakSecurityProviderInterfaceService.addUserToUserGroup("user1",
        "DATAFLOW-1-DATA_CUSTODIAN");
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).addUserToGroup("user1",
        "idGroupInfo");
  }

  /**
   * Gets the group detail.
   *
   * @return the group detail
   */
  @Test
  public void getGroupDetail() {
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setId("idGroupInfo");
    groupInfo.setName("Dataflow-1-DATA_CUSTODIAN");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString())).thenReturn(groupInfos);
    when(keycloakConnectorService.getGroupDetail("idGroupInfo")).thenReturn(groupInfo);

    ResourceInfoVO resourceInfoVO = new ResourceInfoVO();
    resourceInfoVO.setResourceId(1l);
    resourceInfoVO.setName("Dataflow-1-DATA_CUSTODIAN");
    when(groupInfoMapper.entityToClass(Mockito.any(GroupInfo.class))).thenReturn(resourceInfoVO);
    ResourceInfoVO result = this.keycloakSecurityProviderInterfaceService
        .getResourceDetails("Dataflow-1-DATA_CUSTODIAN");
    Assert.assertNotNull(result);
    Assert.assertEquals(result.getName(), resourceInfoVO.getName());
    Assert.assertEquals(ResourceTypeEnum.DATAFLOW, result.getResourceTypeEnum());
    Assert.assertEquals(SecurityRoleEnum.DATA_CUSTODIAN, result.getSecurityRoleEnum());
  }

  /**
   * Delete resource instances.
   */
  @Test
  public void deleteResourceInstances() {
    List<ResourceInfoVO> resourceInfoVOs = new ArrayList<>();
    ResourceInfoVO resourceInfoVO = new ResourceInfoVO();
    resourceInfoVO.setName("Dataflow-1-DATA_CUSTODIAN");
    resourceInfoVOs.add(resourceInfoVO);
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setId("idGroupInfo");
    groupInfo.setName("Dataflow-1-DATA_CUSTODIAN");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString())).thenReturn(groupInfos);
    keycloakSecurityProviderInterfaceService.deleteResourceInstances(resourceInfoVOs);
    Mockito.verify(keycloakConnectorService, Mockito.times(1))
        .getGroupsWithSearch(Mockito.anyString());
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).deleteGroupDetail("idGroupInfo");
  }

  /**
   * Delete resource instances by name.
   */
  @Test
  public void deleteResourceInstancesByName() {
    List<String> resourceNames = new ArrayList<>();
    resourceNames.add("Dataflow-1-DATA_CUSTODIAN");

    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setId("idGroupInfo");
    groupInfo.setName("Dataflow-1-DATA_CUSTODIAN");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString())).thenReturn(groupInfos);
    keycloakSecurityProviderInterfaceService.deleteResourceInstancesByName(resourceNames);
    Mockito.verify(keycloakConnectorService, Mockito.times(1))
        .getGroupsWithSearch(Mockito.anyString());
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).deleteGroupDetail("idGroupInfo");
  }


  /**
   * Update api key full attributes test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void updateApiKeyFullAttributesTest() throws EEAException {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    List<String> oldKeys = new ArrayList<>();
    oldKeys.add("uuid");
    attributes.put("ApiKeys", oldKeys);
    user.setAttributes(attributes);
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    String key = keycloakSecurityProviderInterfaceService.getApiKey("userId", 1L, 1L);
    assertNotNull(key);
  }

  /**
   * Gets the api key empty test.
   *
   * @return the api key empty test
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void getApiKeyEmptyTest() throws EEAException {
    UserRepresentation user = new UserRepresentation();
    user.setAttributes(null);
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    String key = keycloakSecurityProviderInterfaceService.getApiKey("userId", 1L, 1L);
    assertNotNull(key);
  }

  /**
   * Gets the api key attributes test.
   *
   * @return the api key attributes test
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void getApiKeyAttributesTest() throws EEAException {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    attributes.put("ApiKeys", new ArrayList<>());
    user.setAttributes(attributes);
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    String key = keycloakSecurityProviderInterfaceService.getApiKey("userId", 1L, 1L);
    assertEquals("", key);
  }

  /**
   * Gets the api key full attributes test.
   *
   * @return the api key full attributes test
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void getApiKeyFullAttributesTest() throws EEAException {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    List<String> oldKeys = new ArrayList<>();
    oldKeys.add("uuid,1,1");
    attributes.put("ApiKeys", oldKeys);
    user.setAttributes(attributes);
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    String key = keycloakSecurityProviderInterfaceService.getApiKey("userId", 1L, 1L);
    assertEquals("uuid", key);
  }

  /**
   * Creates the api key.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createApiKey() throws EEAException {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    List<String> oldKeys = new ArrayList<>();
    oldKeys.add("uuid,1,1");
    attributes.put("ApiKeys", oldKeys);
    user.setAttributes(attributes);
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    String key = keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L);
    assertNotNull(key);
  }

  /**
   * Replacing an api key evicts the old key from the api_key cache, after Keycloak has been
   * updated, and leaves the keys of other dataflows/providers in place (VG-039).
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createApiKeyEvictsReplacedKeyAfterUpdate() throws EEAException {
    UserRepresentation user = userWithApiKeys("oldKey,1,1", "otherKey,2,1");
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    when(cacheManager.getCache("api_key")).thenReturn(apiKeyCache);

    String key = keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L);

    InOrder inOrder = Mockito.inOrder(keycloakConnectorService, apiKeyCache);
    inOrder.verify(keycloakConnectorService).updateUser(user);
    inOrder.verify(apiKeyCache).evict("oldKey");
    Mockito.verify(apiKeyCache, Mockito.never()).evict("otherKey");
    Assert.assertEquals(Arrays.asList("otherKey,2,1", key + ",1,1"),
        user.getAttributes().get("ApiKeys"));
  }

  /**
   * The first api key of a dataflow/provider evicts nothing (VG-039).
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createApiKeyFirstKeyEvictsNothing() throws EEAException {
    UserRepresentation user = userWithApiKeys("otherKey,2,1");
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    when(cacheManager.getCache("api_key")).thenReturn(apiKeyCache);

    keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L);

    Mockito.verify(keycloakConnectorService).updateUser(user);
    Mockito.verifyNoInteractions(apiKeyCache);
  }

  /**
   * A missing api_key cache, or a failing eviction, does not fail the key creation (VG-039).
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createApiKeyCacheProblemsDoNotFail() throws EEAException {
    when(keycloakConnectorService.getUser(Mockito.anyString()))
        .thenReturn(userWithApiKeys("oldKey,1,1"));
    when(cacheManager.getCache("api_key")).thenReturn(null);
    assertNotNull(keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L));

    when(keycloakConnectorService.getUser(Mockito.anyString()))
        .thenReturn(userWithApiKeys("oldKey,1,1"));
    when(cacheManager.getCache("api_key")).thenReturn(apiKeyCache);
    Mockito.doThrow(new IllegalStateException("redis down")).when(apiKeyCache).evict("oldKey");
    assertNotNull(keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L));
  }

  /**
   * When Keycloak cannot be updated, the old key is still valid and is not evicted (VG-039).
   */
  @Test
  public void createApiKeyUpdateFailureEvictsNothing() {
    UserRepresentation user = userWithApiKeys("oldKey,1,1");
    when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(user);
    when(cacheManager.getCache("api_key")).thenReturn(apiKeyCache);
    Mockito.doThrow(new IllegalStateException("keycloak down")).when(keycloakConnectorService)
        .updateUser(user);

    try {
      keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L);
      Assert.fail("The Keycloak failure must be propagated");
    } catch (IllegalStateException | EEAException e) {
      Mockito.verifyNoInteractions(apiKeyCache);
    }
  }

  /**
   * Failed api key lookups (null result) must not be cached (VG-039).
   *
   * @throws NoSuchMethodException the no such method exception
   */
  @Test
  public void authenticateApiKeyDoesNotCacheNullResults() throws NoSuchMethodException {
    Cacheable cacheable = KeycloakSecurityProviderInterfaceService.class
        .getMethod("authenticateApiKey", String.class).getAnnotation(Cacheable.class);
    assertNotNull(cacheable);
    Assert.assertArrayEquals(new String[] {"api_key"}, cacheable.value());
    Assert.assertEquals("#result == null", cacheable.unless());
  }

  private UserRepresentation userWithApiKeys(String... storedKeys) {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    attributes.put("ApiKeys", new ArrayList<>(Arrays.asList(storedKeys)));
    user.setAttributes(attributes);
    return user;
  }

  /**
   * Creates the api key user not found error.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createApiKeyUserNotFoundError() throws EEAException {

    try {
      keycloakSecurityProviderInterfaceService.createApiKey("userId", 1L, 1L);
    } catch (EEAException e) {
      Assert.assertEquals(String.format(EEAErrorMessage.USER_NOTFOUND, "userId"), e.getMessage());
      throw e;
    }
  }

  /**
   * Authenticate api key.
   */
  @Test
  public void authenticateApiKey() {

    // Configuration of user representations for "userId1"
    UserRepresentation[] userRepresentations = new UserRepresentation[1];
    UserRepresentation userRepresentation = new UserRepresentation();
    userRepresentations[0] = userRepresentation;
    Map<String, List<String>> attributes = new HashMap<>();
    List<String> apiKey = new ArrayList<>();
    apiKey.add("ApiKey1,1,1");
    attributes.put("ApiKeys", apiKey);
    userRepresentation.setAttributes(attributes);
    userRepresentation.setId("userId1");
    userRepresentation.setUsername("userName1");
    when(keycloakConnectorService.getUsers()).thenReturn(userRepresentations);

    // Configuration of group info for the user "userId1"
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setName("Dataflow-1-LEAD_REPORTER");
    groupInfo.setPath("/Dataflow-1-LEAD_REPORTER");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsByUser(Mockito.eq("userId1"))).thenReturn(groupInfos);

    // Configuration of user roles for user "userId1"
    RoleRepresentation[] roleRepresentations = new RoleRepresentation[1];
    RoleRepresentation roleRepresentation = new RoleRepresentation();
    roleRepresentation.setName("LEAD_REPORTER");
    roleRepresentations[0] = roleRepresentation;
    when(keycloakConnectorService.getUserRoles(Mockito.eq("userId1")))
        .thenReturn(roleRepresentations);

    TokenVO result = keycloakSecurityProviderInterfaceService.authenticateApiKey("ApiKey1");
    Assert.assertNotNull(result);
    Assert.assertEquals("userId1", result.getUserId());
    Assert.assertEquals("userName1", result.getPreferredUsername());
    Assert.assertEquals(1, result.getGroups().size());
    Assert.assertEquals(1, result.getRoles().size());
    Assert.assertEquals("Dataflow-1-LEAD_REPORTER", result.getGroups().iterator().next());
    Assert.assertEquals("LEAD_REPORTER", result.getRoles().iterator().next());

  }

  /**
   * Authenticate api key wrong api.
   */
  @Test
  public void authenticateApiKeyWrongApi() {

    // Configuration of user representations for "userId1"
    UserRepresentation[] userRepresentations = new UserRepresentation[1];
    UserRepresentation userRepresentation = new UserRepresentation();
    userRepresentations[0] = userRepresentation;
    userRepresentation.setId("userId1");
    userRepresentation.setUsername("userName1");
    when(keycloakConnectorService.getUsers()).thenReturn(userRepresentations);

    TokenVO result = keycloakSecurityProviderInterfaceService.authenticateApiKey("ApiKey1");
    Assert.assertNull(result);
  }

  /**
   * Authenticate api key with only a prefix of the stored key must fail (VG-037).
   */
  @Test
  public void authenticateApiKeyPrefixRejected() {
    mockUserWithApiKeys("3f2a9c1e-0000-4000-8000-000000000001,1,1");

    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey("3"));
    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey("3f2a"));
    Assert.assertNull(keycloakSecurityProviderInterfaceService
        .authenticateApiKey("3f2a9c1e-0000-4000-8000-00000000000"));
  }

  /**
   * Authenticate api key with the dataflow/provider suffix appended must fail (VG-037).
   */
  @Test
  public void authenticateApiKeyWithStoredSuffixRejected() {
    mockUserWithApiKeys("ApiKey1,1,1");

    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey("ApiKey1,"));
    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey("ApiKey1,1,1"));
  }

  /**
   * Authenticate api key: a key sharing a prefix with another user's key authenticates only its
   * own user (VG-037).
   */
  @Test
  public void authenticateApiKeySharedPrefixMatchesOnlyExactUser() {
    UserRepresentation user1 = new UserRepresentation();
    Map<String, List<String>> attributes1 = new HashMap<>();
    attributes1.put("ApiKeys", new ArrayList<>(Arrays.asList("abc,1,1")));
    user1.setAttributes(attributes1);
    user1.setId("userId1");
    user1.setUsername("userName1");
    UserRepresentation user2 = new UserRepresentation();
    Map<String, List<String>> attributes2 = new HashMap<>();
    attributes2.put("ApiKeys", new ArrayList<>(Arrays.asList("abcdef,2,2")));
    user2.setAttributes(attributes2);
    user2.setId("userId2");
    user2.setUsername("userName2");
    when(keycloakConnectorService.getUsers())
        .thenReturn(new UserRepresentation[] {user1, user2});
    when(keycloakConnectorService.getGroupsByUser(Mockito.anyString()))
        .thenReturn(new GroupInfo[0]);
    when(keycloakConnectorService.getUserRoles(Mockito.anyString()))
        .thenReturn(new RoleRepresentation[0]);

    TokenVO result = keycloakSecurityProviderInterfaceService.authenticateApiKey("abc");
    Assert.assertNotNull(result);
    Assert.assertEquals("userId1", result.getUserId());
  }

  /**
   * Authenticate api key with a blank key fails without reading users (VG-037).
   */
  @Test
  public void authenticateApiKeyBlankRejected() {
    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey(""));
    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey(" "));
    Assert.assertNull(keycloakSecurityProviderInterfaceService.authenticateApiKey(null));
    Mockito.verify(keycloakConnectorService, Mockito.never()).getUsers();
  }

  private void mockUserWithApiKeys(String... storedKeys) {
    UserRepresentation userRepresentation = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    attributes.put("ApiKeys", new ArrayList<>(Arrays.asList(storedKeys)));
    userRepresentation.setAttributes(attributes);
    userRepresentation.setId("userId1");
    userRepresentation.setUsername("userName1");
    when(keycloakConnectorService.getUsers())
        .thenReturn(new UserRepresentation[] {userRepresentation});
  }

  /**
   * Gets the user without keys success test.
   *
   * @return the user without keys success test
   */
  @Test
  public void getUserWithoutKeysSuccessTest() {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    List<String> oldKeys = new ArrayList<>();
    oldKeys.add("uuid,1,1");
    attributes.put("ApiKeys", oldKeys);
    user.setAttributes(attributes);
    when(keycloakConnectorService.getUser(Mockito.any())).thenReturn(user);
    assertEquals(user, keycloakSecurityProviderInterfaceService.getUserWithoutKeys(""));
  }

  /**
   * Gets the user without keys empty attibutes test.
   *
   * @return the user without keys empty attibutes test
   */
  @Test
  public void getUserWithoutKeysEmptyAttibutesTest() {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    user.setAttributes(attributes);
    when(keycloakConnectorService.getUser(Mockito.any())).thenReturn(user);
    assertEquals(user, keycloakSecurityProviderInterfaceService.getUserWithoutKeys(""));
  }

  /**
   * Gets the user without keys user null test.
   *
   * @return the user without keys user null test
   */
  @Test
  public void getUserWithoutKeysUserNullTest() {
    when(keycloakConnectorService.getUser(Mockito.any())).thenReturn(null);
    assertEquals(null, keycloakSecurityProviderInterfaceService.getUserWithoutKeys(""));
  }


  /**
   * Sets the attributes with api key test.
   */
  @Test
  public void setAttributesWithApiKeyTest() {
    UserRepresentation user = new UserRepresentation();
    Map<String, List<String>> attributes = new HashMap<>();
    List<String> oldKeys = new ArrayList<>();
    oldKeys.add("uuid,1,1");
    attributes.put("ApiKeys", oldKeys);
    user.setAttributes(attributes);
    assertEquals(user,
        keycloakSecurityProviderInterfaceService.setAttributesWithApiKey(user, attributes));
  }

  @Test
  public void removeContributorFromUserGroup() throws EEAException {
    GroupInfo[] groups = {new GroupInfo()};
    Mockito.when(keycloakConnectorService.getGroupsWithSearch(Mockito.any())).thenReturn(groups);
    keycloakSecurityProviderInterfaceService
        .removeContributorFromUserGroup(Optional.of(new UserRepresentation()), "", "");
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).removeUserFromGroup(Mockito.any(),
        Mockito.any());
  }

  @Test(expected = EEAException.class)
  public void removeContributorFromUserGroupNoUser() throws EEAException {
    GroupInfo[] groups = {new GroupInfo()};
    List<UserRepresentation> users = Arrays.asList(new UserRepresentation[] {});
    // Mockito.when(keycloakConnectorService.getUsers()).thenReturn(users);
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users", users);
    Mockito.when(keycloakConnectorService.getGroupsWithSearch(Mockito.any())).thenReturn(groups);
    try {
      keycloakSecurityProviderInterfaceService.removeContributorFromUserGroup(Optional.empty(), "",
          "");
    } catch (EEAException e) {
      assertEquals("Error, user not found", e.getMessage());
      throw e;
    }
  }

  @Test
  public void removeContributorsFromUserGroup() throws EEAException {
    List<ResourceAssignationVO> resources = new ArrayList<>();
    GroupInfo[] groups = {new GroupInfo()};
    ResourceAssignationVO resource = new ResourceAssignationVO();
    resource.setEmail("a");
    resource.setResourceGroup(ResourceGroupEnum.DATAFLOW_EDITOR_WRITE);
    resources.add(resource);
    UserRepresentation user = new UserRepresentation();
    user.setEmail("a");
    List<UserRepresentation> users = Arrays.asList(new UserRepresentation[] {user});
    // Mockito.when(keycloakConnectorService.getUsers()).thenReturn(users);
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users", users);
    Mockito.when(keycloakConnectorService.getGroupsWithSearch(Mockito.any())).thenReturn(groups);
    keycloakSecurityProviderInterfaceService.removeContributorsFromUserGroup(resources);
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).removeUserFromGroup(Mockito.any(),
        Mockito.any());
  }

  @Test(expected = EEAException.class)
  public void removeContributorsFromUserGroupException() throws EEAException {
    List<ResourceAssignationVO> resources = new ArrayList<>();
    GroupInfo[] groups = {new GroupInfo()};
    ResourceAssignationVO resource = new ResourceAssignationVO();
    resource.setEmail("a");
    resource.setResourceGroup(ResourceGroupEnum.DATAFLOW_EDITOR_WRITE);
    resources.add(resource);
    List<UserRepresentation> users = Arrays.asList(new UserRepresentation[] {});
    // Mockito.when(keycloakConnectorService.getUsers()).thenReturn(users);
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users", users);
    Mockito.when(keycloakConnectorService.getGroupsWithSearch(Mockito.any())).thenReturn(groups);
    try {
      keycloakSecurityProviderInterfaceService.removeContributorsFromUserGroup(resources);
    } catch (EEAException e) {
      assertEquals("Error, user not found", e.getMessage());
      throw e;
    }
  }

  @Test
  public void addContributorToUserGroupNotPresentUser() throws EEAException {
    String userMail = "test@reportnet.net";
    String groupName = "group1";
    UserRepresentation userRepresentation = new UserRepresentation();
    userRepresentation.setEmail(userMail);
    userRepresentation.setId("user1");
    UserRepresentation[] userRepresentations = new UserRepresentation[] {userRepresentation};
    Mockito.when(keycloakConnectorService.getUsers()).thenReturn(userRepresentations);

    Optional<UserRepresentation> contributor = Optional.empty();
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users",
        new ArrayList<>());
    GroupInfo[] groups = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setName(groupName);
    groupInfo.setId(groupName);
    groups[0] = groupInfo;

    Mockito.when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString()))
        .thenReturn(groups);
    keycloakSecurityProviderInterfaceService.addContributorToUserGroup(contributor, userMail,
        groupName);

    Mockito.verify(keycloakConnectorService, Mockito.times(1)).addUserToGroup(Mockito.eq("user1"),
        Mockito.eq("group1"));
  }


  @Test
  public void authenticateEmail() {
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users",
        new ArrayList<>());
    // Configuration of user representations for "userId1"
    UserRepresentation[] userRepresentations = new UserRepresentation[1];
    UserRepresentation userRepresentation = new UserRepresentation();
    userRepresentations[0] = userRepresentation;
    Map<String, List<String>> attributes = new HashMap<>();

    userRepresentation.setAttributes(attributes);
    userRepresentation.setId("userId1");
    userRepresentation.setUsername("userName1");
    userRepresentation.setEmail("userName1@reportnet.net");
    when(keycloakConnectorService.getUsers()).thenReturn(userRepresentations);
    when(keycloakConnectorService.getUser("userId1")).thenReturn(keycloakUser("userId1", true));

    // Configuration of group info for the user "userId1"
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setName("Dataflow-1-LEAD_REPORTER");
    groupInfo.setPath("/Dataflow-1-LEAD_REPORTER");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsByUser(Mockito.eq("userId1"))).thenReturn(groupInfos);

    // Configuration of user roles for user "userId1"
    RoleRepresentation[] roleRepresentations = new RoleRepresentation[1];
    RoleRepresentation roleRepresentation = new RoleRepresentation();
    roleRepresentation.setName("LEAD_REPORTER");
    roleRepresentations[0] = roleRepresentation;
    when(keycloakConnectorService.getUserRoles(Mockito.eq("userId1")))
        .thenReturn(roleRepresentations);

    TokenVO result =
        keycloakSecurityProviderInterfaceService.authenticateEmail("userName1@reportnet.net");
    Assert.assertNotNull(result);
    Assert.assertEquals("userId1", result.getUserId());
    Assert.assertEquals("userName1", result.getPreferredUsername());
    Assert.assertEquals(1, result.getGroups().size());
    Assert.assertEquals(1, result.getRoles().size());
    Assert.assertEquals("Dataflow-1-LEAD_REPORTER", result.getGroups().iterator().next());
    Assert.assertEquals("LEAD_REPORTER", result.getRoles().iterator().next());
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).getUsers();
  }

  private static UserRepresentation keycloakUser(String id, boolean enabled) {
    UserRepresentation user = new UserRepresentation();
    user.setId(id);
    user.setUsername("userName1");
    user.setEmail("userName1@reportnet.net");
    user.setEnabled(enabled);
    return user;
  }

  /** Caches one user "userId1" with the email userName1@reportnet.net, enabled when cached. */
  private void cacheUserForEmailLogin() {
    List<UserRepresentation> users = new ArrayList<>();
    users.add(keycloakUser("userId1", true));
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users", users);
  }

  @Test
  public void authenticateEmailRefusesAccountDisabledInKeycloak() {
    cacheUserForEmailLogin();
    when(keycloakConnectorService.getUser("userId1")).thenReturn(keycloakUser("userId1", false));

    Assert.assertNull(
        keycloakSecurityProviderInterfaceService.authenticateEmail("userName1@reportnet.net"));
    Mockito.verify(keycloakConnectorService, Mockito.never()).getGroupsByUser(Mockito.any());
    Mockito.verify(keycloakConnectorService, Mockito.never()).getUserRoles(Mockito.any());
  }

  @Test
  public void authenticateEmailRefusesAccountNoLongerInKeycloak() {
    cacheUserForEmailLogin();
    when(keycloakConnectorService.getUser("userId1")).thenReturn(null);

    Assert.assertNull(
        keycloakSecurityProviderInterfaceService.authenticateEmail("userName1@reportnet.net"));
    Mockito.verify(keycloakConnectorService, Mockito.never()).getGroupsByUser(Mockito.any());
  }

  @Test
  public void authenticateEmailRefusesAccountDeletedFromKeycloak() {
    cacheUserForEmailLogin();
    // What Keycloak's admin API answers for a deleted user, as the RestTemplate raises it
    when(keycloakConnectorService.getUser("userId1")).thenThrow(
        HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", null, null, null));

    Assert.assertNull(
        keycloakSecurityProviderInterfaceService.authenticateEmail("userName1@reportnet.net"));
    Mockito.verify(keycloakConnectorService, Mockito.never()).getGroupsByUser(Mockito.any());
  }

  @Test
  public void authenticateEmailAuthFail() {
    ReflectionTestUtils.setField(keycloakSecurityProviderInterfaceService, "users",
        new ArrayList<>());
    // Configuration of user representations for "userId1"
    UserRepresentation[] userRepresentations = new UserRepresentation[1];
    UserRepresentation userRepresentation = new UserRepresentation();
    userRepresentations[0] = userRepresentation;
    Map<String, List<String>> attributes = new HashMap<>();

    userRepresentation.setAttributes(attributes);
    userRepresentation.setId("otherUser");
    userRepresentation.setUsername("otherUser");
    userRepresentation.setEmail("otherUser@reportnet.net");
    when(keycloakConnectorService.getUsers()).thenReturn(userRepresentations);

    // Configuration of group info for the user "userId1"
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setName("Dataflow-1-LEAD_REPORTER");
    groupInfo.setPath("/Dataflow-1-LEAD_REPORTER");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsByUser(Mockito.eq("userId1"))).thenReturn(groupInfos);

    // Configuration of user roles for user "userId1"
    RoleRepresentation[] roleRepresentations = new RoleRepresentation[1];
    RoleRepresentation roleRepresentation = new RoleRepresentation();
    roleRepresentation.setName("LEAD_REPORTER");
    roleRepresentations[0] = roleRepresentation;
    when(keycloakConnectorService.getUserRoles(Mockito.eq("userId1")))
        .thenReturn(roleRepresentations);

    TokenVO result =
        keycloakSecurityProviderInterfaceService.authenticateEmail("userName1@reportnet.net");
    Assert.assertNull(result);

    Mockito.verify(keycloakConnectorService, Mockito.times(1)).getUsers();
  }

  @Test
  public void getGroupsByIdResourceTypeTest() {
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setName("Dataflow-0-LEAD_REPORTER");
    groupInfo.setPath("/Dataflow-0-LEAD_REPORTER");
    groupInfos[0] = groupInfo;
    when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString())).thenReturn(groupInfos);

    assertNotNull("is null", keycloakSecurityProviderInterfaceService.getGroupsByIdResourceType(0L,
        ResourceTypeEnum.DATAFLOW));
  }

  @Test
  public void deleteResourceInstancesByDatasetIdTest() {
    GroupInfo[] groupInfos = new GroupInfo[1];
    GroupInfo groupInfo = new GroupInfo();
    groupInfo.setName("Dataflow-1-LEAD_REPORTER");
    groupInfo.setPath("/Dataflow-1-LEAD_REPORTER");
    groupInfos[0] = groupInfo;
    Mockito.when(keycloakConnectorService.getGroupsWithSearch(Mockito.anyString()))
        .thenReturn(groupInfos);
    keycloakSecurityProviderInterfaceService.deleteResourceInstancesByDatasetId(Arrays.asList(1L));
    Mockito.verify(keycloakConnectorService, Mockito.times(1))
        .getGroupsWithSearch(Mockito.anyString());
  }

  @Test
  public void createResourceInstanceTest() throws EEAException {
    List<ResourceInfoVO> resources = new ArrayList<>();
    ResourceInfoVO resourceInfoVO = new ResourceInfoVO();
    resourceInfoVO.setResourceId(1l);
    resourceInfoVO.setSecurityRoleEnum(SecurityRoleEnum.LEAD_REPORTER);
    resourceInfoVO.setResourceTypeEnum(ResourceTypeEnum.DATAFLOW);
    resources.add(resourceInfoVO);
    keycloakSecurityProviderInterfaceService.createResourceInstance(resources);
    Mockito.verify(keycloakConnectorService, Mockito.times(1)).createGroupDetail(Mockito.any());
  }

  @Test(expected = EEAException.class)
  public void createResourceInstanceExceptionTest() throws EEAException {
    List<ResourceInfoVO> resources = new ArrayList<>();
    ResourceInfoVO resourceInfoVO = new ResourceInfoVO();
    resourceInfoVO.setResourceId(1l);
    resourceInfoVO.setSecurityRoleEnum(SecurityRoleEnum.LEAD_REPORTER);
    resourceInfoVO.setResourceTypeEnum(ResourceTypeEnum.DATAFLOW);
    resources.add(resourceInfoVO);
    try {
      Mockito.doThrow(EEAException.class).when(keycloakConnectorService)
          .createGroupDetail(Mockito.any());
      keycloakSecurityProviderInterfaceService.createResourceInstance(resources);
    } catch (EEAException e) {
      assertNotNull(e);
      throw e;
    }
  }

  @Test(expected = EEAException.class)
  public void getApiKeyExceptionTest() throws EEAException {
    try {
      Mockito.when(keycloakConnectorService.getUser(Mockito.anyString())).thenReturn(null);
      keycloakSecurityProviderInterfaceService.getApiKey("id", 1L, 1L);
    } catch (EEAException e) {
      assertNotNull(e);
      throw e;
    }
  }

}


