package org.eea.collaboration.service.impl;

import org.eea.collaboration.mapper.MessageMapper;
import org.eea.collaboration.persistence.domain.Message;
import org.eea.collaboration.persistence.repository.MessageRepository;
import org.eea.collaboration.service.helper.CollaborationServiceHelper;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.exception.EEAForbiddenException;
import org.eea.exception.EEAIllegalArgumentException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.document.DocumentController.DocumentControllerZuul;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.MessageVO;
import org.eea.interfaces.vo.dataset.enums.MessageTypeEnum;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.security.authorization.ObjectAccessRoleEnum;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.*;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class CollaborationServiceImplTest {

  @InjectMocks
  private CollaborationServiceImpl collaborationServiceImpl;

  @Mock
  private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;

  @Mock
  private UserManagementControllerZull userManagementControllerZull;

  @Mock
  private DocumentControllerZuul documentControllerZuul;

  @Mock
  private KafkaSenderUtils kafkaSenderUtils;

  @Mock
  private CollaborationServiceHelper collaborationServiceHelper;

  @Mock
  private MessageRepository messageRepository;

  @Mock
  private MessageMapper messageMapper;

  @Mock
  private SecurityContext securityContext;

  @Mock
  private Authentication authentication;

  @Mock
  private DataFlowControllerZuul dataFlowControllerZuul;

  @Before
  public void initMocks() {
    SecurityContextHolder.setContext(securityContext);
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void createMessageEEAIllegalArgumentExceptionTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(1L);
    messageVO.setContent("");
    try {
      collaborationServiceImpl.createMessage(1L, messageVO, "test", 1L, Boolean.FALSE);
    } catch (EEAIllegalArgumentException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_BAD_REQUEST, e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAForbiddenException.class)
  public void createMessageEEAForbiddenExceptionTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(1L);
    messageVO.setContent("content");
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(new ArrayList<Long>());
    try {
      collaborationServiceImpl.createMessage(1L, messageVO, "test", null,  Boolean.FALSE);
    } catch (EEAForbiddenException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_AUTHORIZATION_FAILED, e.getMessage());
      throw e;
    }
  }

  @Test
  public void createMessageReporterWriteTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(1L);
    messageVO.setContent("content");
    List<Long> datasetIds = new ArrayList<>();
    datasetIds.add(1L);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_REPORTER_WRITE.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_REPORTER_WRITE.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(datasetIds);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    collaborationServiceImpl.createMessage(1L, messageVO, "test", null, Boolean.FALSE);
    Mockito.verify(messageMapper, Mockito.times(1)).entityToClass(Mockito.any());
  }

  @Test
  public void createMessageMaxMessageLegnthContentTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(1L);
    messageVO.setContent("a");
    List<Long> datasetIds = new ArrayList<>();
    datasetIds.add(1L);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_REPORTER_WRITE.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_REPORTER_WRITE.getAccessRole(1L)));
    ReflectionTestUtils.setField(collaborationServiceImpl, "maxMessageLength", 10);
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(datasetIds);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    collaborationServiceImpl.createMessage(1L, messageVO, "test", null, Boolean.FALSE);
    Mockito.verify(messageMapper, Mockito.times(1)).entityToClass(Mockito.any());
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void createMessageEEAIllegalArgumentExceptionProviderIdNullTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(null);
    messageVO.setContent("content");
    try {
      collaborationServiceImpl.createMessage(1L, messageVO, "test", 1L, Boolean.FALSE);
    } catch (EEAIllegalArgumentException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_BAD_REQUEST, e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void createMessageEEAIllegalArgumentExceptionContentNullTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(1L);
    messageVO.setContent(null);
    try {
      collaborationServiceImpl.createMessage(1L, messageVO, "test", 1L, Boolean.FALSE);
    } catch (EEAIllegalArgumentException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_BAD_REQUEST, e.getMessage());
      throw e;
    }
  }

  @Test
  public void createMessageAttachmentTest()
          throws Exception {

    List<Long> datasetIds = new ArrayList<>();
    datasetIds.add(1L);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_REPORTER_WRITE.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_REPORTER_WRITE.getAccessRole(1L)));
    MessageVO messageVO = new MessageVO();

    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(datasetIds);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(messageMapper.entityToClass(Mockito.any())).thenReturn(messageVO);

    Message message = new Message();
    message.setContent("file.csv");
    message.setId(1L);
    when(messageRepository.save(Mockito.any())).thenReturn(message);

    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
    when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    collaborationServiceImpl.createMessageAttachment(1L, 1L,
        new MockMultipartFile("file.csv", "content".getBytes()).getInputStream(), "fileName",
        "fileSize", "test/test");
    Mockito.verify(messageMapper, Mockito.times(1)).entityToClass(Mockito.any());
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void updateMessageReadStatusEEAIllegalArgumentExceptionTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    try {
      collaborationServiceImpl.updateMessageReadStatus(1L, new ArrayList<MessageVO>());
    } catch (EEAIllegalArgumentException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_BAD_REQUEST, e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void updateMessageReadStatusEEAIllegalArgumentExceptionNoIdTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    messageVOs.add(new MessageVO());
    try {
      collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    } catch (EEAIllegalArgumentException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_BAD_REQUEST, e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAForbiddenException.class)
  public void updateMessageReadStatusEEAForbiddenExceptionTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    MessageVO messageVO = new MessageVO();
    messageVO.setId(1L);
    messageVOs.add(messageVO);
    List<Message> messages = new ArrayList<>();
    Message message = new Message();
    message.setId(1L);
    message.setDirection(false);
    messages.add(message);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities
        .add(new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN.getAccessRole(1L)));
    when(messageRepository.findByDataflowIdAndIdIn(Mockito.anyLong(), Mockito.any()))
        .thenReturn(messages);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    try {
      collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    } catch (EEAForbiddenException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_AUTHORIZATION_FAILED, e.getMessage());
      throw e;
    }

  }

  @Test
  public void updateMessageReadStatusCustodianTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    MessageVO messageVO = new MessageVO();
    messageVO.setId(1L);
    messageVOs.add(messageVO);
    List<Message> messages = new ArrayList<>();
    Message message = new Message();
    message.setId(1L);
    message.setDirection(true);
    messages.add(message);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities
        .add(new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN.getAccessRole(1L)));
    when(messageRepository.findByDataflowIdAndIdIn(Mockito.anyLong(), Mockito.any()))
        .thenReturn(messages);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    Mockito.verify(messageRepository, Mockito.times(1)).saveAll(Mockito.anyIterable());
  }

  @Test
  public void updateMessageReadStatusStewardTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    MessageVO messageVO = new MessageVO();
    messageVO.setId(1L);
    messageVOs.add(messageVO);
    List<Message> messages = new ArrayList<>();
    Message message = new Message();
    message.setId(1L);
    message.setDirection(true);
    messages.add(message);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities
        .add(new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_STEWARD.getAccessRole(1L)));
    when(messageRepository.findByDataflowIdAndIdIn(Mockito.anyLong(), Mockito.any()))
        .thenReturn(messages);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    Mockito.verify(messageRepository, Mockito.times(1)).saveAll(Mockito.anyIterable());
  }

  @Test
  public void updateMessageReadStatusReporterTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    MessageVO messageVO = new MessageVO();
    messageVO.setId(1L);
    messageVOs.add(messageVO);
    List<Message> messages = new ArrayList<>();
    Message message = new Message();
    message.setId(1L);
    message.setProviderId(1L);
    message.setDirection(false);
    messages.add(message);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L)));
    List<Long> providerIds = new ArrayList<>();
    providerIds.add(1L);
    when(messageRepository.findByDataflowIdAndIdIn(Mockito.anyLong(), Mockito.any()))
        .thenReturn(messages);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(dataSetMetabaseControllerZuul.getUserProviderIdsByDataflowId(Mockito.anyLong()))
        .thenReturn(providerIds);
    collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    Mockito.verify(messageRepository, Mockito.times(1)).saveAll(Mockito.anyIterable());
  }

  @Test(expected = EEAForbiddenException.class)
  public void updateMessageReadStatusReporterWitchoutProviderIdTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    MessageVO messageVO = new MessageVO();
    messageVO.setId(1L);
    messageVOs.add(messageVO);
    List<Message> messages = new ArrayList<>();
    Message message = new Message();
    message.setId(1L);
    message.setDirection(false);
    messages.add(message);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L)));
    List<Long> providerIds = new ArrayList<>();
    providerIds.add(1L);
    when(messageRepository.findByDataflowIdAndIdIn(Mockito.anyLong(), Mockito.any()))
        .thenReturn(messages);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    try {
      collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    } catch (EEAForbiddenException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_AUTHORIZATION_FAILED, e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAForbiddenException.class)
  public void updateMessageReadStatusReporterWitchoutProviderIdTest2()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    List<MessageVO> messageVOs = new ArrayList<>();
    MessageVO messageVO = new MessageVO();
    messageVO.setId(1L);
    messageVOs.add(messageVO);
    List<Message> messages = new ArrayList<>();
    Message message = new Message();
    message.setId(1L);
    message.setDirection(true);
    messages.add(message);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L)));
    List<Long> providerIds = new ArrayList<>();
    providerIds.add(1L);
    when(messageRepository.findByDataflowIdAndIdIn(Mockito.anyLong(), Mockito.any()))
        .thenReturn(messages);
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    try {
      collaborationServiceImpl.updateMessageReadStatus(1L, messageVOs);
    } catch (EEAForbiddenException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_AUTHORIZATION_FAILED, e.getMessage());
      throw e;
    }
  }

  @Test
  public void deleteMessageTest() throws EEAException {
    Mockito.doNothing().when(messageRepository).delete(Mockito.any());
    Message message = new Message();
    message.setId(1L);
    message.setContent("test");
    message.setType(MessageTypeEnum.TEXT);
    when(messageRepository.findById(Mockito.anyLong())).thenReturn(Optional.of(message));
    collaborationServiceImpl.deleteMessage(1L);
    Mockito.verify(messageRepository, times(1)).delete(Mockito.any());
  }

  @Test
  public void deleteMessageAndAttachmentTest() throws EEAException {
    Message message = new Message();
    message.setId(1L);
    message.setContent("");
    message.setType(MessageTypeEnum.ATTACHMENT);
    when(messageRepository.findById(Mockito.anyLong())).thenReturn(Optional.of(message));

    collaborationServiceImpl.deleteMessage(1L);
    Mockito.verify(messageRepository, times(1)).delete(Mockito.any());
  }

  @Test
  public void deleteMessageTypeText() throws EEAException {
    Message message = new Message();
    message.setId(1L);
    message.setContent("");
    message.setType(MessageTypeEnum.TEXT);
    when(messageRepository.findById(Mockito.anyLong())).thenReturn(Optional.of(message));
    Mockito.doNothing().when(messageRepository).delete(Mockito.any());
    collaborationServiceImpl.deleteMessage(1L);
    Mockito.verify(messageRepository, times(1)).delete(Mockito.any());
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void deleteMessageEEAIllegalArgumentExceptionTest() throws EEAException {
    Mockito.doThrow(new EmptyResultDataAccessException(1)).when(messageRepository)
        .findById(Mockito.any());

    try {
      collaborationServiceImpl.deleteMessage(1L);
    } catch (EmptyResultDataAccessException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGE_INCORRECT_ID, e.getMessage());
      throw e;
    }
  }

  private Message messageOf(Long dataflowId, Long providerId) {
    Message message = new Message();
    message.setId(2L);
    message.setDataflowId(dataflowId);
    message.setProviderId(providerId);
    message.setContent("file.pdf");
    message.setType(MessageTypeEnum.ATTACHMENT);
    return message;
  }

  @Test
  public void getAuthorizedMessageReporterOwnProviderTest() throws EEAException {
    Message message = messageOf(1L, 2L);
    when(messageRepository.findById(2L)).thenReturn(Optional.of(message));
    when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(1L, 2L))
        .thenReturn(Arrays.asList(5L));
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_LEAD_REPORTER.getAccessRole(5L)));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    Assert.assertSame(message, collaborationServiceImpl.getAuthorizedMessage(1L, 2L));
  }

  @Test
  public void getAuthorizedMessageCustodianTest() throws EEAException {
    Message message = messageOf(1L, 7L);
    when(messageRepository.findById(2L)).thenReturn(Optional.of(message));
    when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(1L, 7L))
        .thenReturn(Arrays.asList(9L));
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN.getAccessRole(1L)));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    Assert.assertSame(message, collaborationServiceImpl.getAuthorizedMessage(1L, 2L));
  }

  @Test(expected = EEAForbiddenException.class)
  public void getAuthorizedMessageOfOtherProviderForbiddenTest() throws EEAException {
    // The user reports for provider 2 (dataset 5); the message was sent to provider 7 (dataset 9)
    when(messageRepository.findById(2L)).thenReturn(Optional.of(messageOf(1L, 7L)));
    when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(1L, 7L))
        .thenReturn(Arrays.asList(9L));
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_LEAD_REPORTER.getAccessRole(5L)));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    collaborationServiceImpl.getAuthorizedMessage(1L, 2L);
  }

  @Test
  public void getAuthorizedMessageOfOtherDataflowNotFoundTest() {
    when(messageRepository.findById(2L)).thenReturn(Optional.of(messageOf(1L, 2L)));
    try {
      collaborationServiceImpl.getAuthorizedMessage(5L, 2L);
      Assert.fail("Expected EEAException");
    } catch (EEAException e) {
      Assert.assertFalse(e instanceof EEAForbiddenException);
      Assert.assertEquals(EEAErrorMessage.MESSAGE_INCORRECT_ID, e.getMessage());
    }
    Mockito.verify(dataSetMetabaseControllerZuul, Mockito.never())
        .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong());
  }

  @Test
  public void getAuthorizedMessageNotFoundTest() {
    when(messageRepository.findById(2L)).thenReturn(Optional.empty());
    try {
      collaborationServiceImpl.getAuthorizedMessage(1L, 2L);
      Assert.fail("Expected EEAException");
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGE_INCORRECT_ID, e.getMessage());
    }
  }

  @Test
  public void findMessagesReadTest() throws EEAException {
    Page<Message> pageResponse = Mockito.mock(Page.class);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities
        .add(new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(Arrays.asList(1L));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(messageRepository.findByDataflowIdAndProviderIdAndRead(Mockito.anyLong(),
        Mockito.anyLong(), Mockito.anyBoolean(), Mockito.any())).thenReturn(pageResponse);
    when(pageResponse.getContent()).thenReturn(new ArrayList<Message>());
    when(messageMapper.entityListToClass(Mockito.any()))
        .thenReturn(new ArrayList<MessageVO>());
    Assert.assertNotNull(collaborationServiceImpl.findMessages(1L, 1L, true, 1));
  }

  @Test
  public void findMessagesTest() throws EEAException {
    Page<Message> pageResponse = Mockito.mock(Page.class);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities
        .add(new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(Arrays.asList(1L));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(messageRepository.findByDataflowIdAndProviderId(Mockito.anyLong(),
        Mockito.anyLong(), Mockito.any())).thenReturn(pageResponse);
    when(pageResponse.getContent()).thenReturn(new ArrayList<Message>());
    when(messageMapper.entityListToClass(Mockito.any()))
        .thenReturn(new ArrayList<MessageVO>());
    Assert.assertNotNull(collaborationServiceImpl.findMessages(1L, 1L, null, 1));
  }

  @Test
  public void getMessageAttachmentTest() throws Exception {
    collaborationServiceImpl.getMessageAttachment(1L, 1L, "test.csv");
    Mockito.verify(documentControllerZuul, times(1)).getCollaborationDocument(Mockito.anyLong(),
        Mockito.any(), Mockito.any());
  }

  @Test
  public void authorizeAndGetDirectionDataflowStewardRoleTest() throws EEAException {
    Page<Message> pageResponse = Mockito.mock(Page.class);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities
        .add(new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_STEWARD.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(Arrays.asList(1L));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(messageRepository.findByDataflowIdAndProviderIdAndRead(Mockito.anyLong(),
        Mockito.anyLong(), Mockito.anyBoolean(), Mockito.any())).thenReturn(pageResponse);
    when(pageResponse.getContent()).thenReturn(new ArrayList<Message>());
    when(messageMapper.entityListToClass(Mockito.any()))
        .thenReturn(new ArrayList<MessageVO>());
    Assert.assertNotNull(collaborationServiceImpl.findMessages(1L, 1L, true, 1));
  }

  @Test
  public void authorizeAndGetDirectionDataflowLeadReporterRoleTest() throws EEAException {
    Page<Message> pageResponse = Mockito.mock(Page.class);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_LEAD_REPORTER.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(Arrays.asList(1L));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(messageRepository.findByDataflowIdAndProviderId(Mockito.anyLong(),
        Mockito.anyLong(), Mockito.any())).thenReturn(pageResponse);
    when(pageResponse.getContent()).thenReturn(new ArrayList<Message>());
    when(messageMapper.entityListToClass(Mockito.any()))
        .thenReturn(new ArrayList<MessageVO>());
    Assert.assertNotNull(collaborationServiceImpl.findMessages(1L, 1L, null, 1));
  }

  @Test(expected = EEAForbiddenException.class)
  public void authorizeAndGetDirectionDataflowReporterReadRoleAuthorizationFailedTest()
      throws EEAException {
    Page<Message> pageResponse = Mockito.mock(Page.class);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_REPORTER_READ.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(Arrays.asList(1L));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();

    try {
      collaborationServiceImpl.findMessages(1L, 1L, true, 1);
    } catch (EEAForbiddenException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_AUTHORIZATION_FAILED, e.getMessage());
      throw e;
    }
  }

  @Test
  public void authorizeAndGetDirectionDataflowReporterReadRoleTest() throws EEAException {
    Page<Message> pageResponse = Mockito.mock(Page.class);
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_REPORTER_READ.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_REPORTER_READ.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(Arrays.asList(1L));
    when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.doReturn(authorities).when(authentication).getAuthorities();
    when(messageRepository.findByDataflowIdAndProviderId(Mockito.anyLong(),
        Mockito.anyLong(), Mockito.any())).thenReturn(pageResponse);
    when(pageResponse.getContent()).thenReturn(new ArrayList<Message>());
    when(messageMapper.entityListToClass(Mockito.any()))
        .thenReturn(new ArrayList<MessageVO>());
    Assert.assertNotNull(collaborationServiceImpl.findMessages(1L, 1L, null, 1));
  }

  @Test(expected = EEAForbiddenException.class)
  public void authorizeAndGetDirectionDatasetIdNullTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    MessageVO messageVO = new MessageVO();
    messageVO.setProviderId(1L);
    messageVO.setContent("a");
    Collection<SimpleGrantedAuthority> authorities = new HashSet<>();
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATAFLOW_REPORTER_WRITE.getAccessRole(1L)));
    authorities.add(
        new SimpleGrantedAuthority(ObjectAccessRoleEnum.DATASET_REPORTER_WRITE.getAccessRole(1L)));
    when(dataSetMetabaseControllerZuul
            .getDatasetIdsByDataflowIdAndDataProviderId(Mockito.anyLong(), Mockito.anyLong()))
        .thenReturn(null);
    try {
      collaborationServiceImpl.createMessage(1L, messageVO, "test", null, Boolean.FALSE);
    } catch (EEAForbiddenException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_AUTHORIZATION_FAILED, e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAIllegalArgumentException.class)
  public void buildMessageMapListMessageVOTest()
      throws EEAForbiddenException, EEAIllegalArgumentException {
    try {
      collaborationServiceImpl.updateMessageReadStatus(1L, null);
    } catch (EEAIllegalArgumentException e) {
      Assert.assertEquals(EEAErrorMessage.MESSAGING_BAD_REQUEST, e.getMessage());
      throw e;
    }
  }
}
