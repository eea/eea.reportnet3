package org.eea.communication.configuration;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import org.eea.security.jwt.data.TokenDataVO;
import org.eea.security.jwt.utils.JwtTokenProvider;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

/**
 * The Class WebsocketChannelInterceptorTest.
 */
public class WebsocketChannelInterceptorTest {

  /** The interceptor. */
  @InjectMocks
  private WebsocketChannelInterceptor interceptor;

  /** The client outbound channel. */
  @Mock
  private MessageChannel clientOutboundChannel;

  /** The jwt token provider. */
  @Mock
  private JwtTokenProvider jwtTokenProvider;

  /** The channel. */
  @Mock
  private MessageChannel channel;

  /**
   * Inits the mocks.
   */
  @Before
  public void initMocks() {
    MockitoAnnotations.openMocks(this);
  }

  /**
   * Subscription to the user's own notifications is allowed.
   */
  @Test
  public void subscribeOwnNotificationsAllowedTest() {
    assertNotNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/queue/notifications", "alice"), channel));
  }

  /**
   * Subscription to the system notifications is allowed.
   */
  @Test
  public void subscribeSystemNotificationsAllowedTest() {
    assertNotNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/queue/systemnotifications", "alice"), channel));
  }

  /**
   * Subscription to a destination that is not in the allowed list is refused.
   */
  @Test
  public void subscribeUnknownDestinationRefusedTest() {
    assertNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/queue/other", "alice"), channel));
  }

  /**
   * Subscription to another user's queue is refused.
   */
  @Test
  public void subscribeOtherUserQueueRefusedTest() {
    assertNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/bob/queue/notifications", "alice"), channel));
  }

  /**
   * Subscription with a pattern is refused.
   */
  @Test
  public void subscribePatternRefusedTest() {
    assertNull(interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/user/**", "alice"), channel));
    assertNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/queue/*", "alice"), channel));
  }

  /**
   * Subscription outside the user queues is refused.
   */
  @Test
  public void subscribeOutsideUserQueueRefusedTest() {
    assertNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/queue/notifications", "alice"), channel));
  }

  /**
   * Messages sent by a client are refused.
   */
  @Test
  public void sendRefusedTest() {
    assertNull(interceptor.preSend(
        frame(StompCommand.SEND, "/user/bob/queue/notifications", "alice"), channel));
  }

  /**
   * Unsubscribe and disconnect still pass.
   */
  @Test
  public void unsubscribeAndDisconnectAllowedTest() {
    assertNotNull(interceptor.preSend(frame(StompCommand.UNSUBSCRIBE, null, "alice"), channel));
    assertNotNull(interceptor.preSend(frame(StompCommand.DISCONNECT, null, "alice"), channel));
  }

  /**
   * A frame of a client that is not logged in is refused, as before.
   */
  @Test
  public void notLoggedInRefusedTest() {
    assertNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/queue/notifications", null), channel));
  }

  /**
   * Login with a token that has a username is accepted.
   *
   * @throws Exception the exception
   */
  @Test
  public void connectWithUsernameAllowedTest() throws Exception {
    Mockito.when(jwtTokenProvider.retrieveToken("valid-token")).thenReturn(token("alice"));

    assertNotNull(interceptor.preSend(connect("valid-token"), channel));
  }

  /**
   * Login with a token without username is refused.
   *
   * @throws Exception the exception
   */
  @Test
  public void connectWithoutUsernameRefusedTest() throws Exception {
    Mockito.when(jwtTokenProvider.retrieveToken("no-name-token")).thenReturn(token(""));

    assertNull(interceptor.preSend(connect("no-name-token"), channel));
  }

  /**
   * A connection whose user has an empty name is not treated as logged in.
   */
  @Test
  public void emptyUsernameNotLoggedInTest() {
    assertNull(interceptor.preSend(
        frame(StompCommand.SUBSCRIBE, "/user/queue/notifications", ""), channel));
  }

  /**
   * Builds a CONNECT frame with a token header.
   *
   * @param token the token
   * @return the message
   */
  private Message<byte[]> connect(String token) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
    accessor.setSessionId("session-1");
    accessor.setNativeHeader("token", token);
    accessor.setLeaveMutable(true);
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }

  /**
   * Builds token data with the given username.
   *
   * @param username the username
   * @return the token data VO
   */
  private TokenDataVO token(String username) {
    TokenDataVO tokenData = new TokenDataVO();
    tokenData.setPreferredUsername(username);
    return tokenData;
  }

  /**
   * Builds a STOMP frame.
   *
   * @param command the command
   * @param destination the destination
   * @param user the user, or null when not logged in
   * @return the message
   */
  private Message<byte[]> frame(StompCommand command, String destination, String user) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
    accessor.setSessionId("session-1");
    if (destination != null) {
      accessor.setDestination(destination);
    }
    if (user != null) {
      accessor.setUser(new StompPrincipal(user));
    }
    accessor.setLeaveMutable(true);
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }
}
