package org.eea.recordstore.controller;

import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.vo.dataset.enums.DatasetRunningStatusEnum;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.recordstore.ConnectionDataVO;
import org.eea.recordstore.exception.RecordStoreAccessException;
import org.eea.recordstore.service.RecordStoreService;
import org.eea.recordstore.service.impl.JdbcRecordStoreServiceImpl;
import org.eea.recordstore.service.impl.SnapshotHelper;
import org.eea.security.authorization.ObjectAccessRoleEnum;
import org.eea.security.jwt.utils.EeaUserDetails;
import org.eea.thread.ThreadPropertiesManager;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;

/**
 * The Class RecordStoreControllerImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class RecordStoreControllerImplTest {



  /** The record store controller impl. */
  @InjectMocks
  private RecordStoreControllerImpl recordStoreControllerImpl;

  /** The record store service. */
  @Mock
  private RecordStoreService recordStoreService;

  @Mock
  private JdbcRecordStoreServiceImpl jdbcRecordStoreServiceImpl;

  @Mock
  private SnapshotHelper restoreSnapshotHelper;

  @Mock
  private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;

  @Mock
  private org.eea.kafka.utils.KafkaSenderUtils kafkaSenderUtils;

  @Mock
  private org.eea.interfaces.controller.dataset.DatasetSnapshotController.DataSetSnapshotControllerZuul dataSetSnapshotControllerZuul;


  /** The Constant TEST. */
  private static final String TEST = "test";

  /** The Constant FAILED. */
  private static final String FAILED = "failed";

  /**
   * Inits the mocks.
   */
  @Before
  public void initMocks() {
    ThreadPropertiesManager.setVariable("user", "user");
    Set<String> roles = new HashSet<>();
    roles.add(ObjectAccessRoleEnum.DATAFLOW_LEAD_REPORTER.getAccessRole(1L));
    UserDetails userDetails = EeaUserDetails.create("test", roles);
    UsernamePasswordAuthenticationToken authenticationToken =
        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
    Map<String, String> details = new HashMap<>();
    details.put("", "");
    authenticationToken.setDetails(details);
    SecurityContextHolder.getContext().setAuthentication(authenticationToken);
    MockitoAnnotations.openMocks(this);
  }



  /**
   * Test create empty data set.
   *
   * @throws RecordStoreAccessException the docker access exception
   */
  @Test
  public void testCreateEmptyDataSet() throws RecordStoreAccessException {
    recordStoreControllerImpl.createEmptyDataset(TEST, TEST);
    Mockito.verify(recordStoreService, times(1)).createEmptyDataSet(Mockito.any(), Mockito.any());
  }

  /**
   * Test create empty data set exception.
   *
   * @throws RecordStoreAccessException the docker access exception
   */
  @Test(expected = ResponseStatusException.class)
  public void testCreateEmptyDataSetException() throws RecordStoreAccessException {
    doThrow(new RecordStoreAccessException("error")).when(recordStoreService)
        .createEmptyDataSet(TEST, TEST);
    try {
      recordStoreControllerImpl.createEmptyDataset(TEST, TEST);
    } catch (ResponseStatusException e) {
      assertEquals(EEAErrorMessage.CREATING_EMPTY_DATASET, e.getReason());
      assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, e.getStatus());
      throw e;
    }
  }

  /**
   * Gets the connection to dataset test.
   *
   * @return the connection to dataset test
   * @throws RecordStoreAccessException the docker access exception
   */
  @Test
  public void getConnectionToDatasetTest() throws RecordStoreAccessException {
    ConnectionDataVO expectedResult = new ConnectionDataVO();
    Mockito.when(recordStoreService.getConnectionDataForDataset(TEST)).thenReturn(expectedResult);
    ConnectionDataVO result = recordStoreControllerImpl.getConnectionToDataset(TEST);
    assertEquals(FAILED, expectedResult, result);
  }

  /**
   * Gets the connection to dataset test exception.
   *
   * @return the connection to dataset test exception
   * @throws RecordStoreAccessException the docker access exception
   */
  @Test
  public void getConnectionToDatasetTestException() throws RecordStoreAccessException {
    doThrow(new RecordStoreAccessException()).when(recordStoreService)
        .getConnectionDataForDataset(TEST);
    ConnectionDataVO result = recordStoreControllerImpl.getConnectionToDataset(TEST);
    assertNull(FAILED, result);
  }


  /**
   * Gets the data set connections test.
   *
   * @return the data set connections test
   * @throws RecordStoreAccessException the docker access exception
   */
  @Test
  public void getDataSetConnectionsTest() throws RecordStoreAccessException {
    List<ConnectionDataVO> expectedResult = new ArrayList<>();
    expectedResult.add(new ConnectionDataVO());
    Mockito.when(recordStoreService.getConnectionDataForDataset()).thenReturn(expectedResult);
    List<ConnectionDataVO> result = recordStoreControllerImpl.getDataSetConnections();
    assertEquals(FAILED, expectedResult, result);
  }

  /**
   * Gets the data set connections test exception.
   *
   * @return the data set connections test exception
   * @throws RecordStoreAccessException the docker access exception
   */
  @Test
  public void getDataSetConnectionsTestException() throws RecordStoreAccessException {
    doThrow(new RecordStoreAccessException()).when(recordStoreService)
        .getConnectionDataForDataset();
    List<ConnectionDataVO> result = recordStoreControllerImpl.getDataSetConnections();
    assertNull(FAILED, result);
  }

  @Test
  public void testCreateSnapshot()
      throws SQLException, IOException, RecordStoreAccessException, EEAException {
    recordStoreControllerImpl.createSnapshotData(1L, 1L, 1L,
        java.sql.Timestamp.valueOf(LocalDateTime.now()).toString(), false, null);

    Mockito.verify(recordStoreService, times(1)).createDataSnapshot(Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.anyBoolean(), Mockito.any());
  }

  @Test
  public void testCreateSnapshotIsBlankDate()
      throws SQLException, IOException, RecordStoreAccessException, EEAException {
    recordStoreControllerImpl.createSnapshotData(1L, 1L, 1L, "", false, null);

    Mockito.verify(recordStoreService, times(1)).createDataSnapshot(Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.anyBoolean(), Mockito.any());
  }

  @Test
  public void testRestoreSnapshot()
      throws SQLException, IOException, RecordStoreAccessException, EEAException {
    Mockito.doNothing().when(dataSetMetabaseControllerZuul).updateDatasetRunningStatus(1L,
        DatasetRunningStatusEnum.RESTORING_SNAPSHOT);
    recordStoreControllerImpl.restoreSnapshotData(1L, 1L, 1L, DatasetTypeEnum.DESIGN, true, false,
        false, null);
    Mockito.verify(restoreSnapshotHelper, times(1)).processRestoration(Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyBoolean(), Mockito.any());
  }

  @Test
  public void testDeleteSnapshot() throws IOException {
    recordStoreControllerImpl.deleteSnapshotData(1L, 1L);

    Mockito.verify(recordStoreService, times(1)).deleteDataSnapshot(Mockito.any(), Mockito.any());
  }

  @Ignore
  @Test
  public void testDeleteDataset() throws IOException {
    recordStoreControllerImpl.deleteDataset("schema");

    Mockito.verify(recordStoreService, times(1)).deleteDataset(Mockito.any());
  }


  @Test
  public void testRefreshMaterializedView() {
    recordStoreControllerImpl.refreshMaterializedView(1L, null);
    Mockito.verify(recordStoreService, times(1)).refreshMaterializedQuery(Mockito.any(),
        Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any(), Mockito.any());
  }

  @Test
  public void cloneDataTest() {
    Map<String, String> dictionary = new HashMap<String, String>();
    recordStoreControllerImpl.cloneData(dictionary, 1L, 1L, 1L, Arrays.asList("schema"));
    Mockito.verify(recordStoreService, times(1)).createSnapshotToClone(Mockito.anyLong(),
        Mockito.any(), Mockito.any(), Mockito.anyLong(), Mockito.anyList());
  }

  @Test
  public void createUpdateQueryViewTest() {
    recordStoreControllerImpl.createUpdateQueryView(1L, false);
    Mockito.verify(recordStoreService, times(1)).createUpdateQueryView(Mockito.anyLong(),
        Mockito.anyBoolean());
  }

  @Test
  public void createSchemasTest() {
    Map<Long, String> map = new HashMap<Long, String>();
    recordStoreControllerImpl.createSchemas(map, 1L, false, false);
    Mockito.verify(recordStoreService, times(1)).createSchemas(Mockito.anyMap(), Mockito.anyLong(),
        Mockito.anyBoolean(), Mockito.anyBoolean());
  }

  @Test(expected = ResponseStatusException.class)
  public void deleteSnapshotDataExceptionTest() throws IOException {
    try {
      Mockito.doThrow(IOException.class).when(recordStoreService)
          .deleteDataSnapshot(Mockito.anyLong(), Mockito.anyLong());
      recordStoreControllerImpl.deleteSnapshotData(1L, 1L);
    } catch (ResponseStatusException e) {
      Assert.assertNotNull(e);
      throw e;
    }
  }

  @Test(expected = ResponseStatusException.class)
  public void restoreSnapshotDataExceptionTest() throws EEAException {
    try {
      Mockito.doThrow(EEAException.class).when(restoreSnapshotHelper).processRestoration(
          Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.any(),
          Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any());
      recordStoreControllerImpl.restoreSnapshotData(1L, 1L, 1L, DatasetTypeEnum.COLLECTION, false,
          false, false, null);
    } catch (ResponseStatusException e) {
      Assert.assertNotNull(e);
      throw e;
    }
  }

  @Test(expected = ResponseStatusException.class)
  public void createSnapshotDataExceptionTest()
      throws SQLException, IOException, RecordStoreAccessException, EEAException {
    try {
      Mockito.doThrow(SQLException.class).when(recordStoreService).createDataSnapshot(
          Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyString(),
          Mockito.anyBoolean(), Mockito.any());
      recordStoreControllerImpl.createSnapshotData(1L, 1L, 1L,
          java.sql.Timestamp.valueOf(LocalDateTime.now()).toString(), false, null);
    } catch (ResponseStatusException e) {
      Assert.assertNotNull(e);
      throw e;
    }
  }

  /**
   * Update snapshot disabled test.
   */
  @Test
  public void updateSnapshotDisabledTest() {
    recordStoreControllerImpl.updateSnapshotDisabled(1L);
    Mockito.verify(recordStoreService, times(1)).updateSnapshotDisabled(Mockito.anyLong());
  }

  @Test
  public void downloadSnapshotFileOfDatasetTest() throws EEAException, IOException {
    java.nio.file.Path base = java.nio.file.Files.createTempDirectory("snapshots");
    java.nio.file.Files.write(base.resolve("snapshot_10_table_DatasetValue.snap"), "data".getBytes());
    org.springframework.test.util.ReflectionTestUtils.setField(recordStoreControllerImpl,
        "pathSnapshot", base.toString());
    org.eea.interfaces.vo.metabase.SnapshotVO snapshot = new org.eea.interfaces.vo.metabase.SnapshotVO();
    snapshot.setDatasetId(1L);
    Mockito.when(dataSetSnapshotControllerZuul.getById(10L)).thenReturn(snapshot);
    org.springframework.mock.web.MockHttpServletResponse response =
        new org.springframework.mock.web.MockHttpServletResponse();
    recordStoreControllerImpl.downloadSnapshotFile(1L, 1L, "snapshot_10_table_DatasetValue.snap", response);
    assertEquals("data", response.getContentAsString());
  }

  @Test
  public void downloadSnapshotFileOfAnotherDatasetTest() throws IOException {
    java.nio.file.Path base = java.nio.file.Files.createTempDirectory("snapshots");
    java.nio.file.Files.write(base.resolve("snapshot_20_table_DatasetValue.snap"), "data".getBytes());
    org.springframework.test.util.ReflectionTestUtils.setField(recordStoreControllerImpl,
        "pathSnapshot", base.toString());
    org.eea.interfaces.vo.metabase.SnapshotVO snapshot = new org.eea.interfaces.vo.metabase.SnapshotVO();
    snapshot.setDatasetId(2L);
    Mockito.when(dataSetSnapshotControllerZuul.getById(20L)).thenReturn(snapshot);
    org.springframework.mock.web.MockHttpServletResponse response =
        new org.springframework.mock.web.MockHttpServletResponse();
    try {
      recordStoreControllerImpl.downloadSnapshotFile(1L, 1L, "snapshot_20_table_DatasetValue.snap", response);
      Assert.fail("Expected the file not to be served");
    } catch (EEAException e) {
      assertEquals(EEAErrorMessage.FILE_NOT_FOUND, e.getMessage());
      assertEquals("", response.getContentAsString());
    }
  }

  @Test
  public void downloadSnapshotFileNotOfASnapshotTest() throws IOException {
    java.nio.file.Path base = java.nio.file.Files.createTempDirectory("snapshots");
    java.nio.file.Files.write(base.resolve("clone_2_to_3_table_DatasetValue.snap"), "data".getBytes());
    org.springframework.test.util.ReflectionTestUtils.setField(recordStoreControllerImpl,
        "pathSnapshot", base.toString());
    org.springframework.mock.web.MockHttpServletResponse response =
        new org.springframework.mock.web.MockHttpServletResponse();
    try {
      recordStoreControllerImpl.downloadSnapshotFile(1L, 1L, "clone_2_to_3_table_DatasetValue.snap", response);
      Assert.fail("Expected the file not to be served");
    } catch (EEAException e) {
      assertEquals(EEAErrorMessage.FILE_NOT_FOUND, e.getMessage());
      assertEquals("", response.getContentAsString());
    }
  }

}
