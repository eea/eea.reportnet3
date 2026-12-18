package org.eea.recordstore.service.impl;

import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DataCollectionController.DataCollectionControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetController.DataSetControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetSchemaController.DatasetSchemaControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetSnapshotController.DataSetSnapshotControllerZuul;
import org.eea.interfaces.controller.dataset.EUDatasetController.EUDatasetControllerZuul;
import org.eea.interfaces.controller.dataset.ReferenceDatasetController.ReferenceDatasetControllerZuul;
import org.eea.interfaces.controller.dataset.TestDatasetController.TestDatasetControllerZuul;
import org.eea.interfaces.controller.document.DocumentController.DocumentControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobProcessController.JobProcessControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataset.*;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.DataSetSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.RecordSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.metabase.SnapshotVO;
import org.eea.interfaces.vo.recordstore.ConnectionDataVO;
import org.eea.interfaces.vo.recordstore.ProcessVO;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessTypeEnum;
import org.eea.interfaces.vo.validation.TaskVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.service.LockService;
import org.eea.recordstore.exception.RecordStoreAccessException;
import org.eea.recordstore.service.ProcessService;
import org.eea.recordstore.service.TaskService;
import org.eea.thread.ThreadPropertiesManager;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.*;
import org.mockito.junit.MockitoJUnitRunner;
import org.postgresql.copy.CopyIn;
import org.postgresql.copy.CopyOperation;
import org.postgresql.copy.CopyOut;
import org.postgresql.core.BaseConnection;
import org.postgresql.core.Encoding;
import org.postgresql.core.QueryExecutor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;

import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;


@RunWith(MockitoJUnitRunner.class)
public class JdbcRecordStoreServiceImplTest {

  @InjectMocks
  private JdbcRecordStoreServiceImpl jdbcRecordStoreService;
  @Mock
  private JdbcTemplate jdbcTemplate;

  @Mock
  private KafkaSenderUtils kafkaSender;

  @Mock
  private LockService lockService;

  @Mock
  private DataCollectionControllerZuul dataCollectionControllerZuul;

  @Mock
  private DataSetSnapshotControllerZuul dataSetSnapshotControllerZuul;

  @Mock
  private DataSetControllerZuul datasetControllerZuul;

  @Mock
  private DataSetMetabaseControllerZuul datasetMetabaseControllerZuul;

  @Mock
  private DocumentControllerZuul documentControllerZuul;

  @Mock
  private DatasetSchemaControllerZuul datasetSchemaControllerZuul;

  @Mock
  private TestDatasetControllerZuul testDatasetControllerZuul;

  @Mock
  private EUDatasetControllerZuul euDatasetControllerZuul;

  /** The dataflow controller zuul. */
  @Mock
  private DataFlowControllerZuul dataflowControllerZuul;

  @Mock
  private ReferenceDatasetControllerZuul referenceDatasetControllerZuul;

  /** The job process controller zuul */
  @Mock
  private JobProcessControllerZuul jobProcessControllerZuul;

  /** The process service */
  @Mock
  private ProcessService processService;

  /** The task service */
  @Mock
  private TaskService taskService;

  private TableSchemaVO table;

  private static MockedStatic<DriverManager> driverManager;

  @BeforeClass
  public static void init() {
    driverManager = Mockito.mockStatic(DriverManager.class);
  }

  @AfterClass
  public static void close() {
    driverManager.close();
  }

  @Before
  public void initMocks() {
    FieldSchemaVO field = new FieldSchemaVO();
    field.setType(DataType.TEXT);
    field.setId("id");
    FieldSchemaVO field2 = new FieldSchemaVO();
    field2.setType(DataType.DATE);
    field2.setId("id2");
    FieldSchemaVO field3 = new FieldSchemaVO();
    field3.setType(DataType.DATETIME);
    field3.setId("id3");
    FieldSchemaVO field4 = new FieldSchemaVO();
    field4.setType(DataType.NUMBER_INTEGER);
    field4.setId("id4");
    FieldSchemaVO field5 = new FieldSchemaVO();
    field5.setType(DataType.POINT);
    field5.setId("id5");

    RecordSchemaVO record = new RecordSchemaVO();
    List<FieldSchemaVO> listFields = new ArrayList<>();
    listFields.add(field);
    listFields.add(field2);
    listFields.add(field3);
    listFields.add(field4);
    listFields.add(field5);
    record.setFieldSchema(listFields);

    RecordSchemaVO record2 = new RecordSchemaVO();
    record2.setFieldSchema(listFields);
    table = new TableSchemaVO();
    table.setNameTableSchema("test");
    table.setRecordSchema(record);


    SecurityContextHolder.clearContext();
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("user", "password"));
    ThreadPropertiesManager.setVariable("user", "user");
    MockitoAnnotations.openMocks(this);

    ReflectionTestUtils.setField(jdbcRecordStoreService, "bufferFile", 1024);
    ReflectionTestUtils.setField(jdbcRecordStoreService, "resourceFile",
        new ClassPathResource("datasetInitCommands.txt"));
    ReflectionTestUtils.setField(jdbcRecordStoreService, "resourceCitusFile",
        new ClassPathResource("datasetInitCommandsCitus.txt"));
    ReflectionTestUtils.setField(jdbcRecordStoreService, "userPostgreDb", "root");

    ReflectionTestUtils.setField(jdbcRecordStoreService, "passPostgreDb", "root");
    ReflectionTestUtils.setField(jdbcRecordStoreService, "connStringPostgre",
        "jdbc:postgresql://localhost/datasets");
    ReflectionTestUtils.setField(jdbcRecordStoreService, "sqlGetDatasetsName",
        "select * from pg_namespace where nspname like 'dataset%'");
  }

  @Rule
  public TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void createEmptyDataSet() throws RecordStoreAccessException {
    jdbcRecordStoreService.createEmptyDataSet("dataset_1", "");
    Mockito.verify(jdbcTemplate, Mockito.times(94)).execute(Mockito.anyString());
  }

  @Test
  public void createEmptyDataSetInjectedNameThrowsTest() {
    assertCreateEmptyDataSetRejected("dataset_12; DROP SCHEMA public CASCADE");
  }

  @Test
  public void createEmptyDataSetNotDatasetPrefixThrowsTest() {
    assertCreateEmptyDataSetRejected("public");
    assertCreateEmptyDataSetRejected("DATASET_12");
  }

  @Test
  public void createEmptyDataSetEmptyNameThrowsTest() {
    assertCreateEmptyDataSetRejected("");
  }

  @Test
  public void createEmptyDataSetNullNameThrowsTest() {
    assertCreateEmptyDataSetRejected(null);
  }

  @Test
  public void createEmptyDataSetPrefixWithoutNumberThrowsTest() {
    assertCreateEmptyDataSetRejected("dataset_");
  }

  @Test
  public void createEmptyDataSetTrailingTextThrowsTest() {
    assertCreateEmptyDataSetRejected("dataset_12 ");
    assertCreateEmptyDataSetRejected("dataset_12abc");
  }

  @Test
  public void createEmptyDataSetGrantsUseValidNameTest() throws RecordStoreAccessException {
    jdbcRecordStoreService.createEmptyDataSet("dataset_7", "");
    Mockito.verify(jdbcTemplate, Mockito.times(3))
        .execute(Mockito.contains("schema dataset_7 to"));
  }

  /**
   * Calls createEmptyDataSet with an invalid name and checks that it is refused before any SQL
   * runs.
   */
  private void assertCreateEmptyDataSetRejected(String datasetName) {
    try {
      jdbcRecordStoreService.createEmptyDataSet(datasetName, "5cf0e9b3b793310e9ceca190");
      Assert.fail("Expected RecordStoreAccessException for dataset name: " + datasetName);
    } catch (RecordStoreAccessException e) {
      Mockito.verify(jdbcTemplate, Mockito.never()).execute(Mockito.anyString());
      Mockito.verify(jdbcTemplate, Mockito.never()).update(Mockito.anyString(),
          Mockito.<Object>any());
    }
  }

  @Test(expected = UnsupportedOperationException.class)
  public void createDataSetFromOther() {
    jdbcRecordStoreService.createDataSetFromOther("", "");
  }

  @Test
  public void getConnectionDataForDataset() throws RecordStoreAccessException {
    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    List<ConnectionDataVO> connections = jdbcRecordStoreService.getConnectionDataForDataset();
    Assert.assertNotNull("Error: Null connections", connections);
    Assert.assertEquals("Error: wrong number of connections", 1, connections.size());
    Assert.assertEquals("Error: wrong name of connection", "dataset_1",
        connections.get(0).getSchema());
  }

  @Test
  public void getConnectionDataForDataset1() throws RecordStoreAccessException {
    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    ConnectionDataVO connection = jdbcRecordStoreService.getConnectionDataForDataset("dataset_1");
    Assert.assertNotNull("Error: Null connections", connection);
    Assert.assertEquals("Error: wrong name of connection", "dataset_1", connection.getSchema());
  }


  @Test
  public void testCreateSnapshot() throws SQLException, IOException, EEAException {
    List<String> datasets = new ArrayList<>();
    // Mockito.when(documentControllerZuul.getSnapshotDocument(Mockito.any(), Mockito.any()))
    // .thenReturn(new byte[5]);
    Mockito.doReturn(new SnapshotVO()).when(dataSetSnapshotControllerZuul)
        .getSchemaById(Mockito.any());
    datasets.add("dataset_1");

    final Connection connection = Mockito.mock(BaseConnection.class);

    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyOut.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L))
        .thenReturn(datasetMetabaseVO);
    DataFlowVO dfVO = new DataFlowVO();
    dfVO.setName("dfName");
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dfVO);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    jdbcRecordStoreService.createDataSnapshot(1L, 1L, 1L, new Date().toString(), false, null);
    Mockito.verify(jdbcTemplate, Mockito.times(1)).query(Mockito.anyString(),
        Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class));
  }

  @Test
  public void testCreateSnapshot2() throws SQLException, IOException, EEAException {
    List<String> datasets = new ArrayList<>();
    // Mockito.when(documentControllerZuul.getSnapshotDocument(Mockito.any(), Mockito.any()))
    // .thenReturn(new byte[5]);
    datasets.add("dataset_1");
    Mockito.when(datasetControllerZuul.getDatasetType(Mockito.any()))
        .thenReturn(DatasetTypeEnum.COLLECTION);

    Mockito.when(datasetMetabaseControllerZuul.getType(Mockito.any()))
        .thenReturn(DatasetTypeEnum.COLLECTION);
    final Connection connection = Mockito.mock(BaseConnection.class);

    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyOut.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);


    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(0L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);

    jdbcRecordStoreService.createDataSnapshot(1L, 1L, 1L, new Date().toString(), false, null);
    Mockito.verify(jdbcTemplate, Mockito.times(1)).query(Mockito.anyString(),
        Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class));
  }

  @Test
  public void testCreateSnapshot3() throws SQLException, IOException, EEAException {
    List<String> datasets = new ArrayList<>();
    Mockito.when(documentControllerZuul.getSnapshotDocument(Mockito.any(), Mockito.any()))
        .thenReturn(new byte[5]);
    datasets.add("dataset_1");
    Mockito.when(datasetControllerZuul.getDatasetType(Mockito.any()))
        .thenReturn(DatasetTypeEnum.DESIGN);
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.any())).thenReturn(null);
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.any())).thenReturn(new SnapshotVO());
    Mockito.when(datasetMetabaseControllerZuul.getType(Mockito.any()))
        .thenReturn(DatasetTypeEnum.DESIGN);
    final Connection connection = Mockito.mock(BaseConnection.class);

    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyOut.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L))
        .thenReturn(datasetMetabaseVO);

    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    dataflow.setName("dfName");
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    jdbcRecordStoreService.createDataSnapshot(1L, 1L, 1L, new Date().toString(), false, null);
    Mockito.verify(jdbcTemplate, Mockito.times(1)).query(Mockito.anyString(),
        Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class));
  }

  @Test
  public void testCreateSnapshot4() throws SQLException, IOException, EEAException {
    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.any())).thenReturn(null);
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.any())).thenReturn(new SnapshotVO());
    Mockito.when(datasetMetabaseControllerZuul.getType(Mockito.any()))
        .thenReturn(DatasetTypeEnum.DESIGN);
    final Connection connection = Mockito.mock(BaseConnection.class);

    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyOut.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);
    doThrow(new NullPointerException("")).when(datasetControllerZuul).getDatasetType(Mockito.any());
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L))
        .thenReturn(datasetMetabaseVO);
    Mockito.doNothing().when(dataSetSnapshotControllerZuul).releaseLocksFromReleaseDatasets(1L, 1L);

    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    dataflow.setName("dfName");
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    jdbcRecordStoreService.createDataSnapshot(1L, 1L, 1L, new Date().toString(), false, null);
    Mockito.verify(jdbcTemplate, Mockito.times(1)).query(Mockito.anyString(),
        Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class));
  }

  @Test
  public void testCreateSnapshot5() throws SQLException, IOException, EEAException {
    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito.when(datasetMetabaseControllerZuul.getType(Mockito.any()))
        .thenReturn(DatasetTypeEnum.COLLECTION);
    List<ReportingDatasetVO> reportings = new ArrayList<>();
    ReportingDatasetVO reportingDatasetVO = new ReportingDatasetVO();
    reportingDatasetVO.setDataProviderId(1L);
    reportings.add(reportingDatasetVO);
    Mockito.when(datasetMetabaseControllerZuul.findReportingDataSetIdByDataflowId(Mockito.any(), Mockito.any()))
        .thenReturn(reportings);
    final Connection connection = Mockito.mock(BaseConnection.class);

    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyOut.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);
    doThrow(new NullPointerException("")).when(datasetControllerZuul).getDatasetType(Mockito.any());
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L))
        .thenReturn(datasetMetabaseVO);
    DataFlowVO dfVO = new DataFlowVO();
    dfVO.setName("dfName");
    dfVO.setBigData(false);
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dfVO);

    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    jdbcRecordStoreService.createDataSnapshot(1L, 1L, 1L, new Date().toString(), false, null);
    Mockito.verify(jdbcTemplate, Mockito.times(1)).query(Mockito.anyString(),
        Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class));
  }

  @Test
  @Ignore
  public void testRestoreSnapshot()
      throws SQLException, IOException, URISyntaxException, EEAException {

    final Connection connection = Mockito.mock(BaseConnection.class);



    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyIn.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);

    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    ReflectionTestUtils.setField(jdbcRecordStoreService, "pathSnapshot", "./src/test/resources/");
    SnapshotVO snap = new SnapshotVO();
    snap.setDatasetId(1L);
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.any())).thenReturn(snap);
    DataSetMetabaseVO datasetMetabase = new DataSetMetabaseVO();
    datasetMetabase.setDataflowId(1L);
    datasetMetabase.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(anyLong())).thenReturn(datasetMetabase);
    String processId = UUID.randomUUID().toString();
    when(jobProcessControllerZuul.findJobIdByProcessId(anyString())).thenReturn(null);
    ProcessVO processVO = new ProcessVO();
    processVO.setProcessId(processId);
    processVO.setDatasetId(1L);
    processVO.setProcessType(ProcessTypeEnum.RESTORE_REPORTING_DATASET.toString());
    Mockito.when(processService.getByProcessId(anyString())).thenReturn(processVO);
    jdbcRecordStoreService.restoreDataSnapshot(1L, 1L, 1L, DatasetTypeEnum.DESIGN, false, false,
        false, processId);
    Mockito.verify(kafkaSender, Mockito.times(0)).releaseNotificableKafkaEvent(Mockito.any(),
        Mockito.any(), Mockito.any());
  }

  @Test
  public void restoreSnapshotWithDeleteTest()
      throws SQLException, IOException, URISyntaxException, EEAException {

    final Connection connection = Mockito.mock(BaseConnection.class);

    Mockito.mock(QueryExecutor.class);
    Mockito.mock(CopyIn.class);

    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);

    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);

    ReflectionTestUtils.setField(jdbcRecordStoreService, "pathSnapshot", "./src/test/resources/");
    SnapshotVO snap = new SnapshotVO();
    snap.setDatasetId(1L);
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.any())).thenReturn(snap);
    DataSetMetabaseVO datasetMetabase = new DataSetMetabaseVO();
    datasetMetabase.setDataflowId(1L);
    datasetMetabase.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any()))
        .thenReturn(datasetMetabase);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setId(1L);
    dataflow.setBigData(Boolean.FALSE);
    //Mockito.when(datasetControllerZuul.getDataFlowIdById(Mockito.anyLong())).thenReturn(1L);
    Mockito.when(dataflowControllerZuul.getMetabaseById(any())).thenReturn(dataflow);

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(0L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);

    SnapshotVO snapshot = new SnapshotVO();
    snapshot.setRelease(true);
    Mockito.when(dataSetSnapshotControllerZuul.getById(Mockito.anyLong())).thenReturn(snapshot);


    jdbcRecordStoreService.restoreDataSnapshot(1L, 1L, 1L, DatasetTypeEnum.EUDATASET, false, true,
        false, null);
    Mockito.verify(lockService, Mockito.times(2)).removeLockByCriteria(Mockito.any());
  }

  @Test
  public void createUpdateQueryViewTest() {
    DataSetSchemaVO datasetSchemaVO = new DataSetSchemaVO();
    List<TableSchemaVO> tableSchemas = new ArrayList<>();
    tableSchemas.add(table);
    datasetSchemaVO.setTableSchemas(tableSchemas);
    Mockito.when(datasetSchemaControllerZuul.findDataSchemaByDatasetIdPrivate(Mockito.anyLong()))
        .thenReturn(datasetSchemaVO);

    DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
    dataSetMetabaseVO.setDataflowId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(anyLong())).thenReturn(dataSetMetabaseVO);
    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    jdbcRecordStoreService.createUpdateQueryView(1L, true);
    Mockito.verify(jdbcTemplate, Mockito.times(4)).execute(Mockito.anyString());
  }

  @Test
  public void createUpdateQueryViewNotMaterialTest() {
    DataSetSchemaVO datasetSchemaVO = new DataSetSchemaVO();
    List<TableSchemaVO> tableSchemas = new ArrayList<>();
    tableSchemas.add(table);
    datasetSchemaVO.setTableSchemas(tableSchemas);
    Mockito.when(datasetSchemaControllerZuul.findDataSchemaByDatasetIdPrivate(Mockito.anyLong()))
        .thenReturn(datasetSchemaVO);

    DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
    dataSetMetabaseVO.setDataflowId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(anyLong())).thenReturn(dataSetMetabaseVO);
    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    jdbcRecordStoreService.createUpdateQueryView(1L, false);
    Mockito.verify(jdbcTemplate, Mockito.times(4)).execute(Mockito.anyString());
  }

  @Test
  public void updateMaterializedQueryViewTest() {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(1L);
    dataset.setDatasetTypeEnum(DatasetTypeEnum.REPORTING);
    dataset.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);

    ReportingDatasetVO reportingDatasetVO = new ReportingDatasetVO();
    reportingDatasetVO.setId(1L);
    List<ReportingDatasetVO> reportings = new ArrayList<>();
    reportings.add(reportingDatasetVO);
    Mockito
        .when(datasetMetabaseControllerZuul
            .findReportingDataSetIdByDataflowIdAndProviderId(Mockito.any(), Mockito.any()))
        .thenReturn(reportings);

    jdbcRecordStoreService.updateMaterializedQueryView(1L, "user", true, "processId");
    Mockito.verify(kafkaSender, Mockito.times(1)).releaseKafkaEvent(Mockito.any(), Mockito.any());
  }

  @Test
  public void updateMaterializedQueryViewTestDatasetTest() {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(1L);
    dataset.setDatasetTypeEnum(DatasetTypeEnum.TEST);
    dataset.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);

    TestDatasetVO reportingDatasetVO = new TestDatasetVO();
    reportingDatasetVO.setId(1L);
    List<TestDatasetVO> reportings = new ArrayList<>();
    reportings.add(reportingDatasetVO);
    Mockito.when(testDatasetControllerZuul.findTestDatasetByDataflowId(Mockito.any()))
        .thenReturn(reportings);
    jdbcRecordStoreService.updateMaterializedQueryView(1L, "user", true, "processId");
    Mockito.verify(kafkaSender, Mockito.times(1)).releaseKafkaEvent(Mockito.any(), Mockito.any());
  }

  @Test
  public void updateMaterializedQueryViewCollectionTest() {
    DataCollectionVO reportingDatasetVO = new DataCollectionVO();
    reportingDatasetVO.setId(1L);
    List<DataCollectionVO> reportings = new ArrayList<>();
    reportings.add(reportingDatasetVO);
    Mockito.when(dataCollectionControllerZuul.findDataCollectionIdByDataflowId(Mockito.any()))
        .thenReturn(reportings);

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(1L);
    dataset.setDatasetTypeEnum(DatasetTypeEnum.COLLECTION);
    dataset.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);

    jdbcRecordStoreService.updateMaterializedQueryView(1L, "user", true, "processId");
    Mockito.verify(kafkaSender, Mockito.times(1)).releaseKafkaEvent(Mockito.any(), Mockito.any());
  }

  @Test
  public void updateMaterializedQueryViewEUTest() {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(1L);
    dataset.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    dataset.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);
    EUDatasetVO reportingDatasetVO = new EUDatasetVO();
    reportingDatasetVO.setId(1L);
    List<EUDatasetVO> reportings = new ArrayList<>();
    reportings.add(reportingDatasetVO);
    Mockito.when(euDatasetControllerZuul.findEUDatasetByDataflowId(Mockito.any()))
        .thenReturn(reportings);
    jdbcRecordStoreService.updateMaterializedQueryView(1L, "user", true, "processId");
    Mockito.verify(kafkaSender, Mockito.times(1)).releaseKafkaEvent(Mockito.any(), Mockito.any());
  }

  @Test
  public void updateMaterializedQueryViewReferenceTest() {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(1L);
    dataset.setDatasetTypeEnum(DatasetTypeEnum.REFERENCE);
    dataset.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dataset);
    ReferenceDatasetVO reportingDatasetVO = new ReferenceDatasetVO();
    reportingDatasetVO.setId(1L);
    List<ReferenceDatasetVO> reportings = new ArrayList<>();
    reportings.add(reportingDatasetVO);
    Mockito.when(referenceDatasetControllerZuul.findReferenceDatasetByDataflowId(Mockito.any()))
        .thenReturn(reportings);
    jdbcRecordStoreService.updateMaterializedQueryView(1L, "user", true, "processId");
    Mockito.verify(kafkaSender, Mockito.times(1)).releaseKafkaEvent(Mockito.any(), Mockito.any());
  }

  @Test
  public void deleteSnapshotTest() throws SQLException, IOException {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataflowId(1L);
    dataset.setDataProviderId(1L);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(anyLong())).thenReturn(dataset);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataflowControllerZuul.getMetabaseById(anyLong())).thenReturn(dataflow);

    jdbcRecordStoreService.deleteDataSnapshot(1L, 1L);
    File file = new File("./snapshot_" + 1L + "-dataset_" + 1L + "_table_DatasetValue.snap");
    assertFalse(file.exists());
  }



  @Test
  public void testDeleteDataset() throws SQLException, IOException {
    jdbcRecordStoreService.deleteDataset("schema");
    Mockito.verify(jdbcTemplate, times(1)).execute(Mockito.any(String.class));
  }

  @Test
  public void createSnapshotToCloneTest() throws SQLException {
    Map<String, String> dictionaryOriginTargetObjectId = new HashMap<>();
    List<String> datasets = new ArrayList<>();
    datasets.add("dataset_1");
    Mockito
        .lenient().when(jdbcTemplate.query(Mockito.anyString(),
            Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class)))
        .thenReturn(datasets);
    final Connection connection = Mockito.mock(BaseConnection.class);
    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    driverManager.when(() -> DriverManager.getConnection(Mockito.anyString(), Mockito.anyString(),
        Mockito.anyString())).thenReturn(connection);
    QueryExecutor queryExector = Mockito.mock(QueryExecutor.class);
    CopyOperation copyOut = Mockito.mock(CopyOut.class);
    Mockito.when(copyOut.isActive()).thenReturn(true);
    Mockito.when(queryExector.startCopy(Mockito.anyString(), Mockito.anyBoolean()))
        .thenReturn(copyOut);
    Mockito.when(((BaseConnection) connection).getQueryExecutor()).thenReturn(queryExector);
    Mockito.when(jdbcTemplate.query(Mockito.anyString(), Mockito.any(PreparedStatementSetter.class),
        Mockito.any(ResultSetExtractor.class))).thenReturn(datasets);
    Mockito.when(((BaseConnection) connection).getEncoding())
        .thenReturn(Encoding.defaultEncoding());
    Statement stmt = Mockito.mock(Statement.class);
    Mockito.when(connection.createStatement()).thenReturn(stmt);
    Mockito.when(stmt.executeUpdate(Mockito.anyString())).thenReturn(1);

    jdbcRecordStoreService.createSnapshotToClone(1L, 1L, dictionaryOriginTargetObjectId, 1L,
        datasets);
    Mockito.verify(jdbcTemplate, times(2)).query(Mockito.anyString(),
        Mockito.any(PreparedStatementSetter.class), Mockito.any(ResultSetExtractor.class));
  }

  @After
  public void afterTests() {
    File file = new File("./nullsnapshot_1_table_DatasetValue.snap");
    file.delete();
    file = new File("./nullsnapshot_1_table_FieldValue.snap");
    file.delete();
    file = new File("./nullsnapshot_1_table_RecordValue.snap");
    file.delete();
    file = new File("./nullsnapshot_1_table_TableValue.snap");
    file.delete();
    file = new File("./nullsnapshot_1_table_AttachmentValue.snap");
    file.delete();
    file = new File("./nullclone_1_to_1_table_TableValue.snap");
    file.delete();

  }

  /**
   * CWE-89 #22: the field ids are bound as parameters, so a quote in them cannot change the SQL.
   */
  @Test
  public void recoverCheckForStuckFileBindsFieldIdsTest() {
    String injected = "x') OR 1=1 --";
    when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(), any())).thenReturn(2);

    Assert.assertTrue(jdbcRecordStoreService.recoverCheckForStuckFile(1L, injected, "y"));

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).queryForObject(sql.capture(), eq(Integer.class), eq(injected), eq("y"));
    Assert.assertEquals("SELECT count(ID) FROM dataset_1.field_value fv where fv.ID in(?,?)",
        sql.getValue());
  }

  /**
   * CWE-400: a range that goes beyond the split files of the snapshot is refused before any copy.
   */
  @Test
  public void restoreSpecificFileSnapshotNoProcessHugeEndRefusedTest() throws Exception {
    BaseConnection connection = mockRestore(1, 2);
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 1L, 50L, false);
    verifyFieldCopies(connection, 0);
    verify(connection).close();
  }

  @Test
  public void restoreSpecificFileSnapshotNoProcessStartBelowOneRefusedTest() throws Exception {
    BaseConnection connection = mockRestore(1, 2);
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, -50L, 2L, false);
    verifyFieldCopies(connection, 0);
  }

  @Test
  public void restoreSpecificFileSnapshotNoProcessValidRangeTest() throws Exception {
    BaseConnection connection = mockRestore(1, 2, 3);
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 2L, 3L, false);
    verifyFieldCopies(connection, 2);
    verify(connection).close();
  }

  /** A copy that starts without its file would stay open and block the next one. */
  @Test
  public void restoreSpecificFileSnapshotNoProcessMissingFileStartsNoCopyTest() throws Exception {
    BaseConnection connection = mockRestore(1, 3);
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 1L, 3L, false);
    verifyFieldCopies(connection, 2);
  }

  /** The snapshot has one split file: a refused range must not leave the records already copied. */
  @Test
  public void restoreSpecificFileSnapshotForSplittingHugeEndCopiesNothingTest() throws Exception {
    BaseConnection connection = mockRestore();
    createSnapshotToSplit();
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 1L, 2L, true);
    verify(connection.getQueryExecutor(), never()).startCopy(anyString(), anyBoolean());
    verify(connection).close();
  }

  /** The field values reference the records, so the records are copied first. */
  @Test
  public void restoreSpecificFileSnapshotForSplittingCopiesRecordsBeforeFieldsTest()
      throws Exception {
    BaseConnection connection = mockRestore();
    createSnapshotToSplit();
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 1L, 1L, true);
    InOrder copies = inOrder(connection.getQueryExecutor());
    copies.verify(connection.getQueryExecutor()).startCopy(contains(".record_value("),
        anyBoolean());
    copies.verify(connection.getQueryExecutor()).startCopy(contains(".field_value("),
        anyBoolean());
  }

  @Test
  public void restoreSpecificFileSnapshotHugeEndRefusedTest() throws Exception {
    BaseConnection connection = mockRestore(1, 2);
    try {
      jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 1, 50, "process", null);
      Assert.fail("Expected IllegalArgumentException for a range beyond the split files");
    } catch (IllegalArgumentException e) {
      verify(taskService, never()).saveTask(any());
    }
    verifyFieldCopies(connection, 0);
    verify(connection).close();
  }

  @Test
  public void restoreSpecificFileSnapshotValidRangeTest() throws Exception {
    BaseConnection connection = mockRestore(2, 3);
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 2, 3, "process", null);
    verifyFieldCopies(connection, 2);
    verifyReleaseFinished();
    verify(connection).close();
  }

  /** The job that restarts releases sends start = end + 1 when the last file was already copied. */
  @Test
  public void restoreSpecificFileSnapshotStartAfterEndFinishesReleaseTest() throws Exception {
    BaseConnection connection = mockRestore();
    jdbcRecordStoreService.restoreSpecificFileSnapshot(1L, 7L, 4, 3, "process", null);
    verifyFieldCopies(connection, 0);
    verifyReleaseFinished();
  }

  /**
   * Prepares the restore of snapshot 7 into dataset 1, with the given split files on disk.
   */
  private BaseConnection mockRestore(int... splitFiles) throws Exception {
    ReflectionTestUtils.setField(jdbcRecordStoreService, "pathSnapshot",
        folder.getRoot().getPath() + File.separator);
    folder.newFile("snapshot_7_table_AttachmentValue.snap");
    for (int splitFile : splitFiles) {
      folder.newFile("snapshot_7_" + splitFile + "_table_FieldValue.snap");
    }

    when(jdbcTemplate.query(anyString(), any(PreparedStatementSetter.class),
        any(ResultSetExtractor.class))).thenReturn(Arrays.asList("dataset_1"));
    BaseConnection connection = mock(BaseConnection.class);
    QueryExecutor queryExecutor = mock(QueryExecutor.class);
    when(connection.getEncoding()).thenReturn(Encoding.defaultEncoding());
    when(connection.getQueryExecutor()).thenReturn(queryExecutor);
    lenient().when(queryExecutor.startCopy(anyString(), anyBoolean()))
        .thenReturn(mock(CopyIn.class));
    driverManager.when(() -> DriverManager.getConnection(anyString(), anyString(), anyString()))
        .thenReturn(connection);

    TaskVO task = new TaskVO();
    task.setId(1L);
    lenient().when(taskService.findReleaseTaskBySplitFileNameAndProcessId(any(), any()))
        .thenReturn(task);
    lenient().when(taskService.saveTask(any())).thenReturn(task);
    ProcessVO process = new ProcessVO();
    process.setProcessType(ProcessTypeEnum.RELEASE.toString());
    lenient().when(processService.getByProcessId("process")).thenReturn(process);
    lenient().when(jobProcessControllerZuul.findJobIdByProcessId("process")).thenReturn(null);
    return connection;
  }

  private void createSnapshotToSplit() throws IOException {
    folder.newFile("snapshot_7_table_RecordValue.snap");
    Files.write(folder.newFile("snapshot_7_table_FieldValue.snap").toPath(),
        "id\tTEXT\tvalue\n".getBytes());
  }

  private void verifyFieldCopies(BaseConnection connection, int copies) throws SQLException {
    verify(connection.getQueryExecutor(), times(copies)).startCopy(contains(".field_value("),
        anyBoolean());
  }

  private void verifyReleaseFinished() {
    verify(processService).updateProcess(any(), any(), eq(ProcessStatusEnum.FINISHED),
        eq(ProcessTypeEnum.RELEASE), eq("process"), any(), anyInt(), any());
  }
}
