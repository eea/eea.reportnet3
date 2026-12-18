package org.eea.dataset.controller;

import org.eea.dataset.persistence.metabase.domain.ReportingDataset;
import org.eea.dataset.persistence.metabase.repository.ReportingDatasetRepository;
import org.eea.dataset.service.*;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.communication.NotificationController.NotificationControllerZuul;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.recordstore.ProcessController.ProcessControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataset.CreateSnapshotVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.ReportingDatasetVO;
import org.eea.interfaces.vo.lock.LockVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.metabase.SnapshotVO;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessTypeEnum;
import org.eea.lock.service.LockService;
import org.eea.utils.LiteralConstants;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import javax.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.*;

/**
 * The Class DatasetSnapshotControllerImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class DatasetSnapshotControllerImplTest {


  /** The data set snapshot controller impl. */
  @InjectMocks
  private DatasetSnapshotControllerImpl datasetSnapshotControllerImpl;

  /** The dataset metabase service. */
  @Mock
  private DatasetSnapshotService datasetSnapshotService;

  /** The dataset service. */
  @Mock
  private DatasetService datasetService;

  @Mock
  private DatasetTableService datasetTableService;

  @Mock
  private DatasetSchemaService datasetSchemaService;


  /** The data collection service. */
  @Mock
  private DataCollectionService dataCollectionService;

  /** The reporting dataset repository. */
  @Mock
  private ReportingDatasetRepository reportingDatasetRepository;

  /** The dataflow controller zull. */
  @Mock
  private DataFlowControllerZuul dataflowControllerZull;

  /** The notification controller zuul. */
  @Mock
  private NotificationControllerZuul notificationControllerZuul;

  /** The security context. */
  private SecurityContext securityContext;

  /** The authentication. */
  private Authentication authentication;

  /** The snapshot VO. */
  private SnapshotVO snapshotVO;

  /** The datasets. */
  private List<ReportingDataset> datasets;

  @Mock
  LockService lockService;

  @Mock
  private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;

  @Mock
  private ProcessControllerZuul processControllerZuul;

  /**
   * Inits the mocks.
   */
  @Before
  public void initMocks() {
    authentication = Mockito.mock(Authentication.class);
    securityContext = Mockito.mock(SecurityContext.class);
    securityContext.setAuthentication(authentication);
    SecurityContextHolder.setContext(securityContext);
    snapshotVO = new SnapshotVO();
    snapshotVO.setId(1L);
    datasets = new ArrayList<>();
    ReportingDataset reportingDataset = new ReportingDataset();
    reportingDataset.setId(1L);
    reportingDataset.setDataProviderId(1L);
    datasets.add(reportingDataset);
    ReportingDataset reportingDataset2 = new ReportingDataset();
    reportingDataset2.setId(2L);
    reportingDataset2.setDataProviderId(1L);
    datasets.add(reportingDataset2);
    MockitoAnnotations.openMocks(this);
  }

  /**
   * Test get snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetSnapshots() throws Exception {
    when(datasetSnapshotService.getSnapshotsEnabledByIdDataset(Mockito.anyLong()))
        .thenReturn(new ArrayList<>());
    datasetSnapshotControllerImpl.getSnapshotsEnabledByIdDataset(Mockito.anyLong());
    Mockito.verify(datasetSnapshotService, times(1))
        .getSnapshotsEnabledByIdDataset(Mockito.anyLong());
  }

  /**
   * Test get snapshots throw EEA exception.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetSnapshotsThrowEEAException() throws Exception {
    Mockito.doThrow(EEAException.class).when(datasetSnapshotService)
        .getSnapshotsEnabledByIdDataset(Mockito.anyLong());
    datasetSnapshotControllerImpl.getSnapshotsEnabledByIdDataset(Mockito.anyLong());
    Mockito.verify(datasetSnapshotService, times(1))
        .getSnapshotsEnabledByIdDataset(Mockito.anyLong());
  }

  /**
   * Test add snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testAddSnapshots() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    datasetSnapshotControllerImpl.createSnapshot(1L, new CreateSnapshotVO());
    Mockito.verify(datasetSnapshotService, times(1)).addSnapshot(Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.anyBoolean(), Mockito.any());
  }

  /**
   * Test delete snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testDeleteSnapshots() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(1L));

    datasetSnapshotControllerImpl.deleteSnapshot(1L, 1L);
    Mockito.verify(datasetSnapshotService, times(1)).removeSnapshot(Mockito.any(), Mockito.any());
  }

  /**
   * Test delete snapshots legacy.
   *
   * @throws Exception the exception
   */
  @Test
  public void testDeleteSnapshotsLegacy() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(1L));

    datasetSnapshotControllerImpl.deleteSnapshotLegacy(1L, 1L);
    Mockito.verify(datasetSnapshotService, times(1)).removeSnapshot(Mockito.any(), Mockito.any());
  }

  /**
   * Test get snapshots exception.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testGetSnapshotsException() throws Exception {

    datasetSnapshotControllerImpl.getSnapshotsEnabledByIdDataset(null);
  }

  /**
   * Test delete snapshots exception.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testDeleteSnapshotsException() throws Exception {

    datasetSnapshotControllerImpl.deleteSnapshot(null, 1L);
  }

  /**
   * Test delete snapshots exception 2.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testDeleteSnapshotsException2() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(1L));

    doThrow(new EEAException()).when(datasetSnapshotService).removeSnapshot(Mockito.any(),
        Mockito.any());
    datasetSnapshotControllerImpl.deleteSnapshot(1L, 1L);
  }

  /**
   * Test restore snapshot.
   *
   * @throws Exception the exception
   */
  @Test
  public void testRestoreSnapshot() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(1L));
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(lockService.findByCriteria(Mockito.any())).thenReturn(null);
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    Mockito.when(processControllerZuul.updateProcess(anyLong(), anyLong(), any(ProcessStatusEnum.class), any(ProcessTypeEnum.class), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(true);
    datasetSnapshotControllerImpl.restoreSnapshot(1L, 1L);
    Mockito.verify(datasetSnapshotService, times(1)).restoreSnapshot(Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any());
    Mockito.verify(lockService, Mockito.never()).removeLockByCriteria(restoreLockOfDataset(1L));
  }

  /**
   * Test restsore snapshots exception.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testRestoreSnapshotsException() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    try {
      datasetSnapshotControllerImpl.restoreSnapshot(null, 1L);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getReason());
      throw e;
    }
  }

  /**
   * Test restore snapshots exception 2.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testRestoreSnapshotsException2() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(1L));
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(lockService.findByCriteria(Mockito.any())).thenReturn(null);
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    Mockito.when(processControllerZuul.updateProcess(anyLong(), anyLong(), any(ProcessStatusEnum.class), any(ProcessTypeEnum.class), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(true);
    doThrow(new EEAException()).when(datasetSnapshotService).restoreSnapshot(Mockito.any(),
        Mockito.any(), Mockito.anyBoolean(), Mockito.any());
    try {
      datasetSnapshotControllerImpl.restoreSnapshot(1L, 1L);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getReason());
      throw e;
    }
  }

  /**
   * Test release snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testReleaseSnapshot() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    datasetSnapshotControllerImpl.releaseSnapshot(1L, 1L, new Date().toString(), null);
    Mockito.verify(datasetSnapshotService, times(1)).releaseSnapshot(Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any());
  }

  /**
   * Test release snapshots exception 1.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testReleaseSnapshotException1() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    try {
      datasetSnapshotControllerImpl.releaseSnapshot(null, 1L, new Date().toString(), null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getReason());
      throw e;
    }
  }

  /**
   * Test release snapshot exception 2.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testReleaseSnapshotException2() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    doThrow(new EEAException(EEAErrorMessage.EXECUTION_ERROR)).when(datasetSnapshotService)
        .releaseSnapshot(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any());
    try {
      datasetSnapshotControllerImpl.releaseSnapshot(1L, 1L, new Date().toString(), null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.EXECUTION_ERROR, e.getReason());
      throw e;
    }
  }


  /**
   * Test get schema snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetSchemaSnapshots() throws Exception {
    when(datasetSnapshotService.getSchemaSnapshotsByIdDataset(Mockito.anyLong()))
        .thenReturn(new ArrayList<>());
    datasetSnapshotControllerImpl.getSchemaSnapshotsByIdDataset(Mockito.anyLong());
    Mockito.verify(datasetSnapshotService, times(1)).getSchemaSnapshotsByIdDataset(Mockito.any());
  }

  /**
   * Test add schema snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testAddSchemaSnapshots() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    datasetSnapshotControllerImpl.createSchemaSnapshot(1L, "5db99d0bb67ca68cb8fa7053", "test");
    Mockito.verify(datasetSnapshotService, times(1)).addSchemaSnapshot(Mockito.any(), Mockito.any(),
        Mockito.any());
  }

  /**
   * Test restore schema snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testRestoreSchemaSnapshots() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    Mockito.when(processControllerZuul.updateProcess(anyLong(), anyLong(), any(ProcessStatusEnum.class), any(ProcessTypeEnum.class), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(true);
    datasetSnapshotControllerImpl.restoreSchemaSnapshot(1L, 1L);
    Mockito.verify(datasetSnapshotService, times(1)).restoreSchemaSnapshot(Mockito.any(),
        Mockito.any(), Mockito.any());
  }

  /**
   * Test delete schema snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void testDeleteSchemaSnapshots() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    datasetSnapshotControllerImpl.deleteSchemaSnapshot(1L, 1L);
    Mockito.verify(datasetSnapshotService, times(1)).removeSchemaSnapshot(Mockito.any(),
        Mockito.any());
  }

  /**
   * Test get schema snapshots exception.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testGetSchemaSnapshotsException() throws Exception {

    datasetSnapshotControllerImpl.getSchemaSnapshotsByIdDataset(null);
  }


  /**
   * Test get schema snapshots exception 2.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetSchemaSnapshotsException2() throws Exception {

    doThrow(new EEAException()).when(datasetSnapshotService)
        .getSchemaSnapshotsByIdDataset(Mockito.any());
    datasetSnapshotControllerImpl.getSchemaSnapshotsByIdDataset(1L);
    Mockito.verify(datasetSnapshotService, times(1)).getSchemaSnapshotsByIdDataset(Mockito.any());
  }

  /**
   * Test delete schema snapshots exception.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testDeleteSchemaSnapshotsException() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    datasetSnapshotControllerImpl.deleteSchemaSnapshot(null, 1L);
  }

  /**
   * Test delete schema snapshots exception 2.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testDeleteSchemaSnapshotsException2() throws Exception {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    doThrow(new EEAException()).when(datasetSnapshotService).removeSchemaSnapshot(Mockito.any(),
        Mockito.any());
    datasetSnapshotControllerImpl.deleteSchemaSnapshot(1L, 1L);
  }

  /**
   * Test delete schema snapshots exception lock VO not null.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testDeleteSchemaSnapshotsExceptionLockVONotNull() throws Exception {
    LockVO importLockVO = new LockVO();

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(lockService.findByCriteria(Mockito.any())).thenReturn(importLockVO);
    try {
      datasetSnapshotControllerImpl.deleteSchemaSnapshot(1L, 1L);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.LOCKED, e.getStatus());
      throw e;
    }
  }

  /**
   * Restore snapshot test.
   */
  @Test(expected = ResponseStatusException.class)
  public void restoreSnapshotTest() {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    datasetSnapshotControllerImpl.restoreSnapshot(null, 1L);
  }

  /**
   * Test restore snapshot lock VO not null.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testRestoreSnapshotLockVONotNull() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(1L));
    LockVO importLockVO = new LockVO();

    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(lockService.findByCriteria(Mockito.any())).thenReturn(importLockVO);
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    Mockito.when(processControllerZuul.updateProcess(anyLong(), anyLong(), any(ProcessStatusEnum.class), any(ProcessTypeEnum.class), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(true);
    try {
      datasetSnapshotControllerImpl.restoreSnapshot(1L, 1L);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.LOCKED, e.getStatus());
      throw e;
    }
  }

  /**
   * Delete snapshot of another dataset is forbidden.
   *
   * @throws Exception the exception
   */
  @Test
  public void deleteSnapshotOfOtherDatasetForbiddenTest() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(2L));
    try {
      datasetSnapshotControllerImpl.deleteSnapshot(1L, 1L);
      Assert.fail("Expected 403");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }
    Mockito.verify(datasetSnapshotService, Mockito.never()).removeSnapshot(Mockito.any(),
        Mockito.any());
  }

  /**
   * Delete snapshot legacy of another dataset is forbidden.
   *
   * @throws Exception the exception
   */
  @Test
  public void deleteSnapshotLegacyOfOtherDatasetForbiddenTest() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(2L));
    try {
      datasetSnapshotControllerImpl.deleteSnapshotLegacy(1L, 1L);
      Assert.fail("Expected 403");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }
    Mockito.verify(datasetSnapshotService, Mockito.never()).removeSnapshot(Mockito.any(),
        Mockito.any());
  }

  /**
   * Delete snapshot that does not exist is forbidden.
   *
   * @throws Exception the exception
   */
  @Test
  public void deleteSnapshotNotFoundForbiddenTest() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(null);
    try {
      datasetSnapshotControllerImpl.deleteSnapshot(1L, 1L);
      Assert.fail("Expected 403");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }
    Mockito.verify(datasetSnapshotService, Mockito.never()).removeSnapshot(Mockito.any(),
        Mockito.any());
  }

  /**
   * Restore snapshot of another dataset is forbidden: no notification, no process, no restore.
   *
   * @throws Exception the exception
   */
  @Test
  public void restoreSnapshotOfOtherDatasetForbiddenTest() throws Exception {
    Mockito.when(datasetSnapshotService.getById(1L)).thenReturn(snapshotOfDataset(2L));
    try {
      datasetSnapshotControllerImpl.restoreSnapshot(1L, 1L);
      Assert.fail("Expected 403");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }
    Mockito.verifyNoInteractions(notificationControllerZuul, processControllerZuul);
    Mockito.verify(datasetSnapshotService, Mockito.never()).restoreSnapshot(Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any());
    Mockito.verify(lockService, times(1)).removeLockByCriteria(restoreLockOfDataset(1L));
  }

  /**
   * Criteria of the restore lock of a dataset, as created by the lock aspect.
   *
   * @param datasetId the dataset id
   * @return the lock criteria
   */
  private Map<String, Object> restoreLockOfDataset(Long datasetId) {
    Map<String, Object> criteria = new HashMap<>();
    criteria.put(LiteralConstants.SIGNATURE, LockSignature.RESTORE_SNAPSHOT.getValue());
    criteria.put(LiteralConstants.DATASETID, datasetId);
    return criteria;
  }

  /**
   * Snapshot of the given dataset.
   *
   * @param datasetId the dataset id
   * @return the snapshot VO
   */
  private SnapshotVO snapshotOfDataset(Long datasetId) {
    SnapshotVO snapshot = new SnapshotVO();
    snapshot.setDatasetId(datasetId);
    return snapshot;
  }

  /**
   * Test restore schema snapshots exception 2.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testRestoreSchemaSnapshotsException2() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
    Mockito.when(processControllerZuul.updateProcess(anyLong(), anyLong(), any(ProcessStatusEnum.class), any(ProcessTypeEnum.class), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(true);
    doThrow(new EEAException()).when(datasetSnapshotService).restoreSchemaSnapshot(Mockito.any(),
        Mockito.any(), Mockito.any());
    datasetSnapshotControllerImpl.restoreSchemaSnapshot(1L, 1L);
  }

  /**
   * Test restore schema snapshots exception dataset id null.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testRestoreSchemaSnapshotsExceptionDatasetIdNull() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    try {
      DataSetMetabaseVO dataset = new DataSetMetabaseVO();
      dataset.setId(1L);
      dataset.setDataflowId(1L);
      Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any())).thenReturn(dataset);
      datasetSnapshotControllerImpl.restoreSchemaSnapshot(null, 1L);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      throw e;
    }
  }

  /**
   * Gets the released and updated status test.
   *
   * @return the released and updated status test
   */
  @Test
  public void getReleasedAndUpdatedStatusTest() {
    HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
    Mockito.doNothing().when(response).setContentType(Mockito.anyString());
    Mockito.doNothing().when(response).setHeader(Mockito.anyString(), Mockito.anyString());

    datasetSnapshotControllerImpl.createReceiptPDF(response, 1L, 1L);
    Mockito.verify(response, times(1)).setContentType(Mockito.anyString());
  }

  /**
   * Test get snapshot exception.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetSnapshotException() throws Exception {
    doThrow(new EEAException("error")).when(datasetSnapshotService).getById(Mockito.anyLong());
    assertNull("not null", datasetSnapshotControllerImpl.getById(1L));
  }

  /**
   * Test get snapshot.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetSnapshot() throws Exception {
    when(datasetSnapshotService.getById(Mockito.anyLong())).thenReturn(snapshotVO);
    assertEquals("not equals", datasetSnapshotControllerImpl.getById(1L), snapshotVO);
  }

  /**
   * Historic releases reporting success test.
   *
   * @throws Exception the exception
   */
  @Test
  public void historicReleasesReportingSuccessTest() throws Exception {
    when(datasetSnapshotService.getReleases(Mockito.anyLong())).thenReturn(new ArrayList<>());
    assertEquals("not equals", datasetSnapshotControllerImpl.historicReleases(1L, null),
        new ArrayList<>());
  }


  @Test
  public void historicReleasesReportingLegacyTest() throws Exception {
    when(datasetSnapshotService.getReleases(Mockito.anyLong())).thenReturn(new ArrayList<>());
    assertEquals("not equals", datasetSnapshotControllerImpl.historicReleasesLegacy(1L, null),
        new ArrayList<>());
  }

  /**
   * Historic releases exception test.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void historicReleasesExceptionTest() throws Exception {
    doThrow(new EEAException(EEAErrorMessage.DATASET_NOTFOUND)).when(datasetSnapshotService)
        .getReleases(Mockito.anyLong());
    try {
      datasetSnapshotControllerImpl.historicReleases(1L, null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      throw e;
    }

  }

  /**
   * Gets the schema by id success test.
   *
   * @return the schema by id success test
   * @throws Exception the exception
   */
  @Test
  public void getSchemaByIdSuccessTest() throws Exception {
    when(datasetSnapshotService.getSchemaById(Mockito.anyLong())).thenReturn(snapshotVO);
    assertEquals("not equals", datasetSnapshotControllerImpl.getSchemaById(1L), snapshotVO);
  }

  /**
   * Gets the schema by id exception test.
   *
   * @return the schema by id exception test
   * @throws Exception the exception
   */
  @Test
  public void getSchemaByIdExceptionTest() throws Exception {
    doThrow(new EEAException()).when(datasetSnapshotService).getSchemaById(Mockito.anyLong());
    assertNull("not equals", datasetSnapshotControllerImpl.getSchemaById(1L));
  }

  /**
   * Historic releases by respresentative success test.
   *
   * @throws Exception the exception
   */
  @Test
  public void historicReleasesByRespresentativeSuccessTest() throws Exception {
    when(reportingDatasetRepository.findByDataflowId(Mockito.anyLong())).thenReturn(datasets);
    when(datasetSnapshotService.getSnapshotsReleasedByIdDataset(Mockito.anyLong()))
        .thenReturn(new ArrayList<>());
    assertEquals("not equals",
        datasetSnapshotControllerImpl.historicReleasesByRepresentative(1L, 1L), new ArrayList<>());
  }

  /**
   * Update snapshot EU release success test.
   *
   * @throws Exception the exception
   */
  @Test
  public void updateSnapshotEUReleaseSuccessTest() throws Exception {
    datasetSnapshotControllerImpl.updateSnapshotEURelease(Mockito.anyLong());
    Mockito.verify(datasetSnapshotService, times(1)).updateSnapshotEURelease(Mockito.anyLong());
  }

  /**
   * Creates the release snapshots.
   *
   * @throws Exception the exception
   */
  @Test
  public void createReleaseSnapshots() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setReleasable(true);
    ReportingDatasetVO ds1 = new ReportingDatasetVO();
    ds1.setId(1L);
    Mockito.when(
            dataSetMetabaseControllerZuul.findReportingDataSetIdByDataflowIdAndProviderId(
                    anyLong(), anyLong())
    ).thenReturn(List.of(ds1));
    Mockito.when(datasetSchemaService.getTableSchemasIds(Mockito.anyLong()))
            .thenReturn(new ArrayList<>());
    Mockito.when(datasetTableService.isAnyDatasetBeingEdited(Mockito.anyList()))
            .thenReturn(false);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(dataflowControllerZull.getMetabaseById(Mockito.any())).thenReturn(dataflow);
    Mockito.when(authentication.getName()).thenReturn("user");
    datasetSnapshotControllerImpl.createReleaseSnapshots(1L, 1L, false, true, null);
    Mockito.verify(datasetSnapshotService, times(1)).createReleaseSnapshots(1L, 1L, false, true, null);
  }

  /**
   * Creates the release snapshots throw.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void createReleaseSnapshotsThrow() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setReleasable(true);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(dataflowControllerZull.getMetabaseById(Mockito.any())).thenReturn(dataflow);
    Mockito.when(authentication.getName()).thenReturn("user");
    ReportingDatasetVO ds1 = new ReportingDatasetVO();
    ds1.setId(1L);
    Mockito.when(
            dataSetMetabaseControllerZuul.findReportingDataSetIdByDataflowIdAndProviderId(
                    anyLong(), anyLong())
    ).thenReturn(List.of(ds1));
    Mockito.when(datasetSchemaService.getTableSchemasIds(Mockito.anyLong()))
            .thenReturn(new ArrayList<>());
    Mockito.when(datasetTableService.isAnyDatasetBeingEdited(Mockito.anyList()))
            .thenReturn(false);

    doThrow(new EEAException()).when(datasetSnapshotService).createReleaseSnapshots(1L, 1L, true,
        true, null);
    try {
      datasetSnapshotControllerImpl.createReleaseSnapshots(1L, 1L, true, true, null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.EXECUTION_ERROR, e.getReason());
      throw e;
    }
  }

  /**
   * Creates the release snapshots throw release locks.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void createReleaseSnapshotsThrowReleaseLocks() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setReleasable(true);
    ReportingDatasetVO ds1 = new ReportingDatasetVO();
    ds1.setId(1L);
    Mockito.when(
            dataSetMetabaseControllerZuul.findReportingDataSetIdByDataflowIdAndProviderId(
                    anyLong(), anyLong())
    ).thenReturn(List.of(ds1));
    Mockito.when(datasetSchemaService.getTableSchemasIds(Mockito.anyLong()))
            .thenReturn(new ArrayList<>()); // or Collections.emptyList()
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(dataflowControllerZull.getMetabaseById(Mockito.any())).thenReturn(dataflow);
    Mockito.when(authentication.getName()).thenReturn("user");
    doThrow(new EEAException()).when(datasetSnapshotService).createReleaseSnapshots(1L, 1L, true,
        true, null);
    doThrow(new EEAException()).when(datasetSnapshotService).releaseLocksRelatedToRelease(1L, 1L);
    try {
      datasetSnapshotControllerImpl.createReleaseSnapshots(1L, 1L, true, true, null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.EXECUTION_ERROR, e.getReason());
      throw e;
    }
  }

  /**
   * Creates the release snapshots is reaseable throw.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void createReleaseSnapshotsIsReaseableThrow() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setReleasable(false);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(dataflowControllerZull.getMetabaseById(Mockito.any())).thenReturn(dataflow);
    Mockito.when(authentication.getName()).thenReturn("user");
    try {
      datasetSnapshotControllerImpl.createReleaseSnapshots(1L, 1L, true, true, null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.PRECONDITION_FAILED, e.getStatus());
      throw e;
    }
  }

  /**
   * Creates the release snapshots dataflow null throw.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void createReleaseSnapshotsDataflowNullThrow() throws Exception {
    Mockito.doNothing().when(notificationControllerZuul)
        .createUserNotificationPrivate(Mockito.anyString(), Mockito.any());

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(dataflowControllerZull.getMetabaseById(Mockito.any())).thenReturn(null);
    Mockito.when(authentication.getName()).thenReturn("user");
    doThrow(new EEAException()).when(datasetSnapshotService).releaseLocksRelatedToRelease(1L, 1L);
    try {
      datasetSnapshotControllerImpl.createReleaseSnapshots(1L, 1L, true, true, null);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.PRECONDITION_FAILED, e.getStatus());
      throw e;
    }
  }

  /**
   * Test releasing snapshots lock.
   *
   * @throws Exception the exception
   */
  @Test
  public void testReleasingSnapshotsLock() throws Exception {
    datasetSnapshotControllerImpl.releaseLocksFromReleaseDatasets(1L, 1L);
    Mockito.verify(datasetSnapshotService, times(1)).releaseLocksRelatedToRelease(1L, 1L);
  }

  /**
   * Test releasing snapshots lock exception.
   *
   * @throws Exception the exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testReleasingSnapshotsLockException() throws Exception {

    doThrow(new EEAException()).when(datasetSnapshotService).releaseLocksRelatedToRelease(1L, 1L);
    try {
      datasetSnapshotControllerImpl.releaseLocksFromReleaseDatasets(1L, 1L);
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, e.getStatus());
      throw e;
    }
  }

  /**
   * Test update snapshot disabled.
   *
   * @throws Exception the exception
   */
  @Test
  public void testUpdateSnapshotDisabled() throws Exception {
    datasetSnapshotControllerImpl.updateSnapshotDisabled(1L);
    Mockito.verify(datasetSnapshotService, times(1)).updateSnapshotDisabled(1L);
  }

  /**
   * Test delete snapshot by dataset id and date released is null.
   *
   * @throws Exception the exception
   */
  @Test
  public void testDeleteSnapshotByDatasetIdAndDateReleasedIsNull() throws Exception {
    datasetSnapshotControllerImpl.deleteSnapshotByDatasetIdAndDateReleasedIsNull(1L);
    Mockito.verify(datasetSnapshotService, times(1))
        .deleteSnapshotByDatasetIdAndDateReleasedIsNull(1L);
  }
}
