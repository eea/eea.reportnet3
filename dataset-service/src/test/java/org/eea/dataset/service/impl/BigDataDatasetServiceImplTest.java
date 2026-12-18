package org.eea.dataset.service.impl;

import org.bson.types.ObjectId;
import org.eea.datalake.service.DremioHelperService;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.SpatialDataHandling;
import org.eea.dataset.persistence.schemas.domain.DataSetSchema;
import org.eea.dataset.persistence.schemas.domain.pkcatalogue.PkCatalogueSchema;
import org.eea.dataset.persistence.schemas.repository.PkCatalogueRepository;
import org.eea.dataset.persistence.schemas.repository.SchemasRepository;
import org.eea.dataset.service.*;
import org.eea.dataset.exception.ZipLimitExceededException;
import org.eea.dataset.service.file.FileCommonUtils;
import org.eea.dataset.service.model.ImportFileInDremioInfo;
import org.eea.exception.EEAErrorMessage;
import org.eea.interfaces.controller.communication.NotificationController;
import org.eea.interfaces.controller.dataflow.DataFlowController;
import org.eea.interfaces.controller.dataflow.RepresentativeController;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobProcessController;
import org.eea.interfaces.controller.recordstore.ProcessController;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.AttachmentDLVO;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.RecordSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaIdNameVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.interfaces.vo.orchestrator.enums.JobInfoEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.redis.RedisLockService;
import org.eea.dataset.mapper.HelperMultipartFileMapper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.exception.EEAException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.exception.EEAException;
import org.eea.exception.EEAIllegalArgumentException;
import org.springframework.web.multipart.MultipartFile;
import org.eea.interfaces.vo.dataset.schemas.DataSetSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.RecordSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Pattern;

import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

@RunWith(MockitoJUnitRunner.class)
public class BigDataDatasetServiceImplTest {

    @InjectMocks
    private BigDataDatasetServiceImpl bigDataDatasetService;

    // Required dependencies
    @Mock private S3Helper s3HelperPublic;
    @Mock private S3Helper s3HelperPrivate;
    @Mock private DremioHelperService dremioHelperService;
    @Mock private ParquetConverterService parquetConverterService;
    @Mock private JdbcTemplate dremioJdbcTemplate;
    @Mock private SchemasRepository schemasRepository;
    @Mock private DatasetSnapshotService datasetSnapshotService;
    @Mock private DatasetService datasetService;
    @Mock private JobControllerZuul jobControllerZuul;
    @Mock private JobProcessController.JobProcessControllerZuul jobProcessControllerZuul;
    @Mock private DatasetMetabaseService datasetMetabaseService;
    @Mock private ProcessController.ProcessControllerZuul processControllerZuul;
    @Mock private KafkaSenderUtils kafkaSenderUtils;
    @Mock private RepresentativeController.RepresentativeControllerZuul representativeControllerZuul;
    @Mock private FileCommonUtils fileCommonUtils;
    @Mock private DatasetSchemaService datasetSchemaService;
    @Mock private SpatialDataHandling spatialDataHandling;
    @Mock private DatasetTableService datasetTableService;
    @Mock private DataFlowController.DataFlowControllerZuul dataFlowControllerZuul;
    @Mock private CreateEmptyTables createEmptyTables;
    @Mock private PkCatalogueRepository pkCatalogueRepository;
    @Mock private TableDataRetriever tableDataRetriever;
    @Mock private EtlExportV5Service etlExportV5Service;
    @Mock private NotificationController.NotificationControllerZuul notificationControllerZuul;
    @Mock private RedisLockService redisLockService;
    @Mock private DremioAutoPromotionService dremioAutoPromotionService;

    @Mock
    private File mockFile;

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();


    @Test
    public void etlImportDatasetReportingDatasetReadOnlyTableTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String delimiter = ",";
        String filePathInS3 = "path";
        Long jobId = 1L;
        String datasetSchemaId = "abc";
        DatasetTypeEnum datasetType = DatasetTypeEnum.REPORTING;
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);
        TableSchemaVO tableSchemaVO = new TableSchemaVO();
        tableSchemaVO.setReadOnly(true);
        JobStatusEnum jobStatus = JobStatusEnum.FAILED;
        JobInfoEnum jobInfo = JobInfoEnum.ERROR_IMPORT_FAILED_READ_ONLY_TABLE;
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId)).thenReturn(tableSchemaVO);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);
        bigDataDatasetService.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);
        Mockito.verify(jobControllerZuul, Mockito.times(1)).updateJobStatusAndInfo(jobId, jobStatus, jobInfo, null);
    }

    @Test
    public void etlImportDatasetReportingDatasetReadOnlyTableMultipleTablesToImportsTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId1 = "abc1";
        String tableName1 = "name1";
        String tableSchemaId2 = "abc2";
        String tableName2 = "name2";
        String delimiter = ",";
        String filePathInS3 = "path";
        Long jobId = 1L;
        String datasetSchemaId = "abc";
        DatasetTypeEnum datasetType = DatasetTypeEnum.REPORTING;
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);
        TableSchemaIdNameVO tableSchemaIdNameVO1 = new TableSchemaIdNameVO();
        tableSchemaIdNameVO1.setIdTableSchema(tableSchemaId1);
        tableSchemaIdNameVO1.setNameTableSchema(tableName1);
        TableSchemaIdNameVO tableSchemaIdNameVO2 = new TableSchemaIdNameVO();
        tableSchemaIdNameVO2.setIdTableSchema(tableSchemaId2);
        tableSchemaIdNameVO2.setNameTableSchema(tableName2);
        List<TableSchemaIdNameVO> tableSchemaIdNameVOS = new ArrayList<>();
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO1);
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO2);

        FieldSchemaVO fieldSchemaVO = new FieldSchemaVO();
        fieldSchemaVO.setReadOnly(false);
        RecordSchemaVO recordSchemaVO = new RecordSchemaVO();
        recordSchemaVO.setFieldSchema(new ArrayList<>(Collections.singleton(fieldSchemaVO)));
        TableSchemaVO tableSchemaVO1 = new TableSchemaVO();
        tableSchemaVO1.setReadOnly(false);
        tableSchemaVO1.setFixedNumber(false);
        tableSchemaVO1.setRecordSchema(recordSchemaVO);


        TableSchemaVO tableSchemaVO2 = new TableSchemaVO();
        tableSchemaVO2.setReadOnly(true);

        JobStatusEnum jobStatus = JobStatusEnum.FAILED;
        JobInfoEnum jobInfo = JobInfoEnum.ERROR_IMPORT_FAILED_READ_ONLY_TABLE;
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(datasetSchemaService.getTableSchemasIds(datasetId)).thenReturn(tableSchemaIdNameVOS);
        Mockito.when(datasetSchemaService.getTableSchemaVO(tableSchemaId1, datasetSchemaId)).thenReturn(tableSchemaVO1);
        Mockito.when(datasetSchemaService.getTableSchemaVO(tableSchemaId2, datasetSchemaId)).thenReturn(tableSchemaVO2);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);
        bigDataDatasetService.etlImportDataset(datasetId, dataflowId, providerId, replaceData, null, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);
        Mockito.verify(jobControllerZuul, Mockito.times(1)).updateJobStatusAndInfo(jobId, jobStatus, jobInfo, null);
    }

    @Test
    public void etlImportDatasetReportingDatasetFixedNumberOfRecordsTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String delimiter = ",";
        String filePathInS3 = "path";
        Long jobId = 1L;
        String datasetSchemaId = "abc";
        DatasetTypeEnum datasetType = DatasetTypeEnum.REPORTING;
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);
        TableSchemaVO tableSchemaVO = new TableSchemaVO();
        tableSchemaVO.setReadOnly(false);
        tableSchemaVO.setFixedNumber(true);
        JobStatusEnum jobStatus = JobStatusEnum.FAILED;
        JobInfoEnum jobInfo = JobInfoEnum.ERROR_IMPORT_FAILED_FIXED_NUM;
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId)).thenReturn(tableSchemaVO);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);
        bigDataDatasetService.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);
        Mockito.verify(jobControllerZuul, Mockito.times(1)).updateJobStatusAndInfo(jobId, jobStatus, jobInfo, null);
    }

    @Test
    public void etlImportDatasetReportingDatasetReadOnlyFieldsTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String delimiter = ",";
        String filePathInS3 = "path";
        Long jobId = 1L;
        String datasetSchemaId = "abc";
        DatasetTypeEnum datasetType = DatasetTypeEnum.REPORTING;
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);
        FieldSchemaVO fieldSchemaVO = new FieldSchemaVO();
        fieldSchemaVO.setReadOnly(true);
        RecordSchemaVO recordSchemaVO = new RecordSchemaVO();
        recordSchemaVO.setFieldSchema(new ArrayList<>(Collections.singleton(fieldSchemaVO)));
        TableSchemaVO tableSchemaVO = new TableSchemaVO();
        tableSchemaVO.setReadOnly(false);
        tableSchemaVO.setFixedNumber(false);
        tableSchemaVO.setRecordSchema(recordSchemaVO);
        JobStatusEnum jobStatus = JobStatusEnum.FAILED;
        JobInfoEnum jobInfo = JobInfoEnum.ERROR_IMPORT_FAILED_READ_ONLY_FIELDS;
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);
        Mockito.when(datasetSchemaService.getTableSchemaVO(tableSchemaId, dataSetMetabaseVO.getDatasetSchema())).thenReturn(tableSchemaVO);
        bigDataDatasetService.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);
        Mockito.verify(jobControllerZuul, Mockito.times(1)).updateJobStatusAndInfo(jobId, jobStatus, jobInfo, null);
    }

    @Test
    public void etlImportDatasetDesignDatasetExtensionNoZipTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String delimiter = ",";
        String filePathInS3 = "path.csv";
        Long jobId = 1L;
        DatasetTypeEnum datasetType = DatasetTypeEnum.DESIGN;
        JobStatusEnum jobStatus = JobStatusEnum.FAILED;
        JobInfoEnum jobInfo = JobInfoEnum.ERROR_IMPORT_FAILED_FILE_NOT_ZIP;
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);
        bigDataDatasetService.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);
        Mockito.verify(jobControllerZuul, Mockito.times(1)).updateJobStatusAndInfo(jobId, jobStatus, jobInfo, null);
    }

    @Test
    public void etlImportDatasetDesignDatasetCanceledJobTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String tableName = "name";
        String delimiter = ",";
        String filePathInS3 = "path.zip";
        Long jobId = 1L;
        DatasetTypeEnum datasetType = DatasetTypeEnum.DESIGN;
        JobStatusEnum jobStatus = JobStatusEnum.CANCELED;
        JobInfoEnum jobInfoEnum = JobInfoEnum.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS;
        String fileExtension = ".zip";
        List<File> fileList = new ArrayList<>();
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        DataProviderVO dataProviderVO  = new DataProviderVO();
        Map<String, Boolean> attachmentsExistPerTableName = new HashMap<>();
        TableSchemaIdNameVO tableSchemaIdNameVO = new TableSchemaIdNameVO();
        tableSchemaIdNameVO.setIdTableSchema(tableSchemaId);
        tableSchemaIdNameVO.setNameTableSchema(tableName);
        List<TableSchemaIdNameVO> tableSchemaIdNameVOS = new ArrayList<>();
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO);
        Set<String> tableNamesSet = tableSchemaIdNameVOS.stream().map(vo -> vo.getNameTableSchema().toLowerCase()).collect(Collectors.toSet());
        String errorMessage = EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS;
        DataSetSchema datasetSchema = new DataSetSchema();
        String datasetSchemaId = new ObjectId().toHexString();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);

        // Use spy in order to mock protected methods
        BigDataDatasetServiceImpl bigDataDatasetServiceSpy = Mockito.spy(bigDataDatasetService);
        Mockito.when(datasetSchemaService.getTableSchemasIds(datasetId)).thenReturn(tableSchemaIdNameVOS);
        Mockito.when(schemasRepository.findByIdDataSetSchema(any())).thenReturn(datasetSchema);
        Mockito.doReturn(mockFile).when(bigDataDatasetServiceSpy).createEtlImportFolder(datasetId, jobId, null);
        Mockito.doReturn(fileList).when(bigDataDatasetServiceSpy).storeAndUnzipEtlImportZipFile(datasetId, filePathInS3, fileExtension, jobId, mockFile, tableNamesSet, attachmentsExistPerTableName, null);
        Mockito.when(representativeControllerZuul.findDataProviderById(providerId)).thenReturn(dataProviderVO);

        Mockito.doAnswer(invocation -> {
                    ImportFileInDremioInfo info = invocation.getArgument(0);
                    info.setErrorMessage(errorMessage);
                    throw new Exception(errorMessage);
                }).when(parquetConverterService).convertCsvFilesToParquetFiles(any(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));

        bigDataDatasetServiceSpy.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);

        ArgumentCaptor<ImportFileInDremioInfo> captor = ArgumentCaptor.forClass(ImportFileInDremioInfo.class);
        Mockito.verify(parquetConverterService).convertCsvFilesToParquetFiles(captor.capture(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));
        assertEquals(errorMessage, captor.getValue().getErrorMessage());
        Mockito.verify(jobControllerZuul).updateJobStatusAndInfo(jobId, jobStatus, jobInfoEnum, null);
    }

    @Test
    public void etlImportDatasetDesignDatasetFailedJobTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String tableName = "name";
        String delimiter = ",";
        String filePathInS3 = "path.zip";
        Long jobId = 1L;
        DatasetTypeEnum datasetType = DatasetTypeEnum.DESIGN;
        JobStatusEnum jobStatus = JobStatusEnum.FAILED;
        String fileExtension = ".zip";
        List<File> fileList = new ArrayList<>();
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        DataProviderVO dataProviderVO  = new DataProviderVO();
        Map<String, Boolean> attachmentsExistPerTableName = new HashMap<>();
        TableSchemaIdNameVO tableSchemaIdNameVO = new TableSchemaIdNameVO();
        tableSchemaIdNameVO.setIdTableSchema(tableSchemaId);
        tableSchemaIdNameVO.setNameTableSchema(tableName);
        List<TableSchemaIdNameVO> tableSchemaIdNameVOS = new ArrayList<>();
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO);
        Set<String> tableNamesSet = tableSchemaIdNameVOS.stream().map(vo -> vo.getNameTableSchema().toLowerCase()).collect(Collectors.toSet());
        String errorMessage = "non existing message";
        DataSetSchema datasetSchema = new DataSetSchema();
        String datasetSchemaId = new ObjectId().toHexString();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);

        // Use spy in order to mock protected methods
        BigDataDatasetServiceImpl bigDataDatasetServiceSpy = Mockito.spy(bigDataDatasetService);
        Mockito.when(datasetSchemaService.getTableSchemasIds(datasetId)).thenReturn(tableSchemaIdNameVOS);
        Mockito.when(schemasRepository.findByIdDataSetSchema(any())).thenReturn(datasetSchema);
        Mockito.doReturn(mockFile).when(bigDataDatasetServiceSpy).createEtlImportFolder(datasetId, jobId, null);
        Mockito.doReturn(fileList).when(bigDataDatasetServiceSpy).storeAndUnzipEtlImportZipFile(datasetId, filePathInS3, fileExtension, jobId, mockFile, tableNamesSet, attachmentsExistPerTableName, null);
        Mockito.when(representativeControllerZuul.findDataProviderById(providerId)).thenReturn(dataProviderVO);

        Mockito.doAnswer(invocation -> {
            ImportFileInDremioInfo info = invocation.getArgument(0);
            info.setErrorMessage(errorMessage);
            throw new RuntimeException(errorMessage);
        }).when(parquetConverterService).convertCsvFilesToParquetFiles(any(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));

        bigDataDatasetServiceSpy.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);

        ArgumentCaptor<ImportFileInDremioInfo> captor = ArgumentCaptor.forClass(ImportFileInDremioInfo.class);
        Mockito.verify(parquetConverterService).convertCsvFilesToParquetFiles(captor.capture(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));
        assertEquals(errorMessage, captor.getValue().getErrorMessage());
        Mockito.verify(jobControllerZuul).updateJobStatus(jobId, jobStatus);
    }

    @Test
    public void etlImportDatasetDesignDatasetFinishedJobTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String tableName = "name";
        String delimiter = ",";
        String filePathInS3 = "path.zip";
        Long jobId = 1L;
        DatasetTypeEnum datasetType = DatasetTypeEnum.DESIGN;
        JobStatusEnum jobStatus = JobStatusEnum.FINISHED;
        String fileExtension = ".zip";
        List<File> fileList = new ArrayList<>();
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        DataProviderVO dataProviderVO  = new DataProviderVO();
        Map<String, Boolean> attachmentsExistPerTableName = new HashMap<>();
        TableSchemaIdNameVO tableSchemaIdNameVO = new TableSchemaIdNameVO();
        tableSchemaIdNameVO.setIdTableSchema(tableSchemaId);
        tableSchemaIdNameVO.setNameTableSchema(tableName);
        List<TableSchemaIdNameVO> tableSchemaIdNameVOS = new ArrayList<>();
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO);
        Set<String> tableNamesSet = tableSchemaIdNameVOS.stream().map(vo -> vo.getNameTableSchema().toLowerCase()).collect(Collectors.toSet());
        DataSetSchema datasetSchema = new DataSetSchema();
        String datasetSchemaId = new ObjectId().toHexString();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);

        // Use spy in order to mock protected methods
        BigDataDatasetServiceImpl bigDataDatasetServiceSpy = Mockito.spy(bigDataDatasetService);
        Mockito.when(datasetSchemaService.getTableSchemasIds(datasetId)).thenReturn(tableSchemaIdNameVOS);
        Mockito.when(schemasRepository.findByIdDataSetSchema(any())).thenReturn(datasetSchema);
        Mockito.doReturn(mockFile).when(bigDataDatasetServiceSpy).createEtlImportFolder(datasetId, jobId, null);
        Mockito.doReturn(fileList).when(bigDataDatasetServiceSpy).storeAndUnzipEtlImportZipFile(datasetId, filePathInS3, fileExtension, jobId, mockFile, tableNamesSet, attachmentsExistPerTableName, null);
        Mockito.when(representativeControllerZuul.findDataProviderById(providerId)).thenReturn(dataProviderVO);

        bigDataDatasetServiceSpy.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);
        Mockito.verify(jobControllerZuul, Mockito.times(1)).updateJobStatus(jobId, jobStatus);
    }

    @Test
    public void etlImportDatasetDesignDatasetFinishedJobWithWarningTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String tableName = "name";
        String delimiter = ",";
        String filePathInS3 = "path.zip";
        Long jobId = 1L;
        DatasetTypeEnum datasetType = DatasetTypeEnum.DESIGN;
        JobStatusEnum jobStatus = JobStatusEnum.FINISHED;
        JobInfoEnum jobInfoEnum = JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS;
        String fileExtension = ".zip";
        List<File> fileList = new ArrayList<>();
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        DataProviderVO dataProviderVO  = new DataProviderVO();
        Map<String, Boolean> attachmentsExistPerTableName = new HashMap<>();
        TableSchemaIdNameVO tableSchemaIdNameVO = new TableSchemaIdNameVO();
        tableSchemaIdNameVO.setIdTableSchema(tableSchemaId);
        tableSchemaIdNameVO.setNameTableSchema(tableName);
        List<TableSchemaIdNameVO> tableSchemaIdNameVOS = new ArrayList<>();
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO);
        Set<String> tableNamesSet = tableSchemaIdNameVOS.stream().map(vo -> vo.getNameTableSchema().toLowerCase()).collect(Collectors.toSet());
        DataSetSchema datasetSchema = new DataSetSchema();
        List<String> warningMessages = new ArrayList<>();
        warningMessages.add(jobInfoEnum.getValue(null));
        warningMessages.add(JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY.getValue(null));
        String datasetSchemaId = new ObjectId().toHexString();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);

        // Use spy in order to mock protected methods
        BigDataDatasetServiceImpl bigDataDatasetServiceSpy = Mockito.spy(bigDataDatasetService);
        Mockito.when(datasetSchemaService.getTableSchemasIds(datasetId)).thenReturn(tableSchemaIdNameVOS);
        Mockito.when(schemasRepository.findByIdDataSetSchema(any())).thenReturn(datasetSchema);
        Mockito.doReturn(mockFile).when(bigDataDatasetServiceSpy).createEtlImportFolder(datasetId, jobId, null);
        Mockito.doReturn(fileList).when(bigDataDatasetServiceSpy).storeAndUnzipEtlImportZipFile(datasetId, filePathInS3, fileExtension, jobId, mockFile, tableNamesSet, attachmentsExistPerTableName, null);
        Mockito.when(representativeControllerZuul.findDataProviderById(providerId)).thenReturn(dataProviderVO);

        Mockito.doAnswer(invocation -> {
            ImportFileInDremioInfo info = invocation.getArgument(0);
            info.setWarningMessages(warningMessages);
            return null;
        }).when(parquetConverterService).convertCsvFilesToParquetFiles(any(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));

        bigDataDatasetServiceSpy.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);

        ArgumentCaptor<ImportFileInDremioInfo> captor = ArgumentCaptor.forClass(ImportFileInDremioInfo.class);
        Mockito.verify(parquetConverterService).convertCsvFilesToParquetFiles(captor.capture(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));
        Mockito.verify(jobControllerZuul).updateJobStatusAndInfo(jobId, jobStatus, jobInfoEnum, null);
    }

    @Test
    public void etlImportDatasetDesignDatasetFinishedJobWithNonExistingWarningTest() throws Exception {
        Long dataflowId = 1L;
        Long datasetId = 1L;
        Long providerId = 1L;
        Boolean replaceData = false;
        String tableSchemaId = "abc";
        String tableName = "name";
        String delimiter = ",";
        String filePathInS3 = "path.zip";
        Long jobId = 1L;
        DatasetTypeEnum datasetType = DatasetTypeEnum.DESIGN;
        JobStatusEnum jobStatus = JobStatusEnum.FINISHED;
        String fileExtension = ".zip";
        List<File> fileList = new ArrayList<>();
        JobVO jobVO = new JobVO();
        jobVO.setId(jobId);
        jobVO.setJobStatus(jobStatus);
        DataFlowVO dataFlowVO = new DataFlowVO();
        DataSetMetabaseVO dataSetMetabaseVO = new DataSetMetabaseVO();
        DataProviderVO dataProviderVO  = new DataProviderVO();
        Map<String, Boolean> attachmentsExistPerTableName = new HashMap<>();
        TableSchemaIdNameVO tableSchemaIdNameVO = new TableSchemaIdNameVO();
        tableSchemaIdNameVO.setIdTableSchema(tableSchemaId);
        tableSchemaIdNameVO.setNameTableSchema(tableName);
        List<TableSchemaIdNameVO> tableSchemaIdNameVOS = new ArrayList<>();
        tableSchemaIdNameVOS.add(tableSchemaIdNameVO);
        Set<String> tableNamesSet = tableSchemaIdNameVOS.stream().map(vo -> vo.getNameTableSchema().toLowerCase()).collect(Collectors.toSet());
        DataSetSchema datasetSchema = new DataSetSchema();
        List<String> warningMessages = new ArrayList<>();
        warningMessages.add("warning doesn't exist");
        warningMessages.add(JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY.getValue(null));
        String datasetSchemaId = new ObjectId().toHexString();
        dataSetMetabaseVO.setDatasetSchema(datasetSchemaId);

        Mockito.when(datasetService.getDatasetType(datasetId)).thenReturn(datasetType);
        Mockito.when(jobControllerZuul.findJobById(jobId)).thenReturn(jobVO);

        // Use spy in order to mock protected methods
        BigDataDatasetServiceImpl bigDataDatasetServiceSpy = Mockito.spy(bigDataDatasetService);
        Mockito.when(datasetSchemaService.getTableSchemasIds(datasetId)).thenReturn(tableSchemaIdNameVOS);
        Mockito.when(schemasRepository.findByIdDataSetSchema(any())).thenReturn(datasetSchema);
        Mockito.doReturn(mockFile).when(bigDataDatasetServiceSpy).createEtlImportFolder(datasetId, jobId, null);
        Mockito.doReturn(fileList).when(bigDataDatasetServiceSpy).storeAndUnzipEtlImportZipFile(datasetId, filePathInS3, fileExtension, jobId, mockFile, tableNamesSet, attachmentsExistPerTableName, null);
        Mockito.when(representativeControllerZuul.findDataProviderById(providerId)).thenReturn(dataProviderVO);

        Mockito.doAnswer(invocation -> {
            ImportFileInDremioInfo info = invocation.getArgument(0);
            info.setWarningMessages(warningMessages);
            return null;
        }).when(parquetConverterService).convertCsvFilesToParquetFiles(any(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));

        bigDataDatasetServiceSpy.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, null);

        ArgumentCaptor<ImportFileInDremioInfo> captor = ArgumentCaptor.forClass(ImportFileInDremioInfo.class);
        Mockito.verify(parquetConverterService).convertCsvFilesToParquetFiles(captor.capture(), eq(fileList), eq(datasetSchema), eq(dataSetMetabaseVO));
        Mockito.verify(jobControllerZuul).updateJobStatus(jobId, jobStatus);
    }

    @Test
    public void isValidAttachmentEntryTest() {
        assertTrue(bigDataDatasetService.isValidAttachmentEntry("attachments/tableName/file.pdf", false)); //correct use
        assertFalse(bigDataDatasetService.isValidAttachmentEntry("attachments/file.pdf", false)); //file inside attachments folder
        assertFalse(bigDataDatasetService.isValidAttachmentEntry("attachments/tableName/", true)); //empty table folder inside attachments folder
        assertFalse(bigDataDatasetService.isValidAttachmentEntry("attachments/tableName/dir/file.pdf", false)); //attachments folder with folder inside table folder
        assertFalse(bigDataDatasetService.isValidAttachmentEntry("attachments", true)); //empty attachments folder
        assertFalse(bigDataDatasetService.isValidAttachmentEntry("wrongName/tableName/file.pdf", true)); //parent folder is not named attachments
    }


    @Test
    public void getGeometryAsGeoJsonValidFieldAndRecordTest() throws EEAException {
        String sql = geometrySql("geom", "abc");
        assertTrue(sql, sql.contains("ST_AsGeoJSON(\"geom\")"));
        assertTrue(sql, sql.endsWith("= 'abc'"));
    }

    @Test
    public void getGeometryAsGeoJsonReturnsGeoJsonBytesTest() throws EEAException {
        S3Service s3Service = stubGeometryValidPath();
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class)))
            .thenReturn("{}");
        assertArrayEquals("{}".getBytes(),
            bigDataDatasetService.getGeometryAsGeoJson(geoDataset(), geoTable(), "geom", "abc"));
        Mockito.verify(s3Service).getS3PathResolverByDatasetType(any(), eq("GeoSites"), eq(false),
            Mockito.isNull());
    }

    @Test
    public void getGeometryAsGeoJsonRecordIdWithQuoteIsEscapedTest() throws EEAException {
        String sql = geometrySql("geom", "nothing' OR site_code = 'S3");
        assertTrue(sql, sql.endsWith("= 'nothing'' OR site_code = ''S3'"));
    }

    @Test
    public void getGeometryAsGeoJsonRecordIdUnionIsEscapedTest() throws EEAException {
        String sql = geometrySql("geom", "x' UNION SELECT 1 --");
        assertTrue(sql, sql.endsWith("= 'x'' UNION SELECT 1 --'"));
    }

    @Test
    public void getGeometryAsGeoJsonUnknownFieldReturnsBadRequestTest() throws EEAException {
        assertGeometryFieldRejected(geoTable(), "notAField");
    }

    @Test
    public void getGeometryAsGeoJsonInjectedFieldReturnsBadRequestTest() throws EEAException {
        assertGeometryFieldRejected(geoTable(), "geom), (SELECT 1");
    }

    @Test
    public void getGeometryAsGeoJsonNullFieldReturnsBadRequestTest() throws EEAException {
        assertGeometryFieldRejected(geoTable(), null);
    }

    @Test
    public void getGeometryAsGeoJsonTableWithoutRecordSchemaReturnsBadRequestTest()
        throws EEAException {
        TableSchemaVO table = geoTable();
        table.setRecordSchema(null);
        assertGeometryFieldRejected(table, "geom");
    }

    @Test(expected = EEAException.class)
    public void getGeometryAsGeoJsonNoRowStillNotFoundTest() throws EEAException {
        stubGeometryValidPath();
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class)))
            .thenThrow(new EmptyResultDataAccessException(1));
        bigDataDatasetService.getGeometryAsGeoJson(geoDataset(), geoTable(), "geom", "abc");
    }

    /** Runs getGeometryAsGeoJson on the valid path and returns the SQL sent to Dremio. */
    private String geometrySql(String fieldName, String recordId) throws EEAException {
        stubGeometryValidPath();
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class)))
            .thenReturn("{}");
        bigDataDatasetService.getGeometryAsGeoJson(geoDataset(), geoTable(), fieldName, recordId);
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioJdbcTemplate).queryForObject(sqlCaptor.capture(), eq(String.class));
        return sqlCaptor.getValue();
    }

    /** Checks that the field is refused with a 400 before any S3 or Dremio call. */
    private void assertGeometryFieldRejected(TableSchemaVO table, String fieldName)
        throws EEAException {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        try {
            bigDataDatasetService.getGeometryAsGeoJson(geoDataset(), table, fieldName, "abc");
            fail("Expected a 400 for the field name: " + fieldName);
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
            assertEquals(EEAErrorMessage.FIELD_NOT_FOUND, e.getReason());
        }
        Mockito.verifyNoInteractions(s3Service, dremioJdbcTemplate);
    }

    /**
     * The S3 service is read from the S3 helper in the constructor, so it is set on the field.
     * The private S3 helper is set too: the constructor takes two S3Helper mocks, which Mockito can
     * only match by type, so either one may end up in that field.
     */
    private S3Service stubGeometryValidPath() {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3HelperPrivate", s3HelperPrivate);
        S3PathResolver resolver = new S3PathResolver(2L, 1L, 13L, "GeoSites");
        Mockito.when(s3Service.getS3PathResolverByDatasetType(any(), Mockito.anyString(),
            Mockito.anyBoolean(), Mockito.isNull())).thenReturn(resolver);
        Mockito.when(s3HelperPrivate.checkTableNameDCFolderExist(resolver)).thenReturn(true);
        Mockito.when(dremioHelperService.checkFolderPromoted(eq(resolver), Mockito.any()))
            .thenReturn(true);
        Mockito.when(s3Service.getTableAsFolderQueryPath(eq(resolver), Mockito.anyString()))
            .thenReturn("\"rn3-dataset\".\"geosites\"");
        return s3Service;
    }

    @Test
    public void getLinkValuesSearchValueQuoteIsEscapedTest() {
        String sql = linkValuesSql("", "x' OR '1'='1", null);
        String escaped = "'x'' OR ''1''=''1'";
        assertEquals(sql, 3, sql.split(Pattern.quote(escaped), -1).length - 1);
        assertFalse(sql, sql.contains("'x' OR"));
    }

    @Test
    public void getLinkValuesConditionalValueQuoteIsEscapedTest() {
        String sql = linkValuesSql("a'b;c", "", "cond");
        assertTrue(sql, sql.contains("\"cond\" IN ('a''b', 'c')"));
    }

    @Test
    public void getLinkValuesPlainSearchUnchangedTest() {
        String sql = linkValuesSql("", "abc", null);
        assertTrue(sql, sql.contains("LIKE LOWER(CONCAT('%', 'abc', '%'))"));
    }

    /**
     * Runs the private query builder of the link values (finding #4) and returns the SQL sent to
     * Dremio. Called directly to avoid mocking the whole MongoDB schema lookup of its caller.
     */
    private String linkValuesSql(String conditionalValue, String searchValue,
        String conditionalFieldName) {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        DataSetMetabaseVO dataset = new DataSetMetabaseVO();
        dataset.setId(30L);
        dataset.setDataflowId(4L);
        dataset.setDataProviderId(1L);
        dataset.setDatasetTypeEnum(DatasetTypeEnum.REPORTING);
        Mockito.when(datasetMetabaseService.findDatasetMetabase(30L)).thenReturn(dataset);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
            .thenReturn("\"rn3-dataset\".\"limits\"");
        ReflectionTestUtils.invokeMethod(bigDataDatasetService,
            "getLinkValuesWithLabelsFromReferencedDataset", 30L, "tableId", "Limits", "code",
            "label", conditionalValue, DataType.TEXT, searchValue, conditionalFieldName);
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioJdbcTemplate).queryForList(sqlCaptor.capture());
        return sqlCaptor.getValue();
    }

    private static DataSetMetabaseVO geoDataset() {
        DataSetMetabaseVO dataset = new DataSetMetabaseVO();
        dataset.setId(13L);
        return dataset;
    }

    private static TableSchemaVO geoTable() {
        FieldSchemaVO code = new FieldSchemaVO();
        code.setName("site_code");
        FieldSchemaVO geom = new FieldSchemaVO();
        geom.setName("geom");
        RecordSchemaVO record = new RecordSchemaVO();
        record.setFieldSchema(new ArrayList<>(Arrays.asList(code, geom)));
        TableSchemaVO table = new TableSchemaVO();
        table.setNameTableSchema("GeoSites");
        table.setIdTableSchema("tableId");
        table.setRecordSchema(record);
        return table;
    }

    /**
     * CWE-89 #20: a quote in the value checked for duplicates is doubled, so it stays inside the
     * text value.
     */
    @Test
    public void duplicateFieldValueExistsValueQuoteIsEscapedTest() {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3HelperPrivate", s3HelperPrivate);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
            .thenReturn("\"rn3-dataset\".\"t\"");
        Mockito.when(s3HelperPrivate.checkFolderExist(any(), Mockito.anyString())).thenReturn(true);
        Mockito.when(dremioHelperService.checkFolderPromoted(any(), Mockito.any())).thenReturn(true);
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class)))
            .thenReturn("rec1");
        org.eea.interfaces.vo.dataset.FieldVO fieldVO = new org.eea.interfaces.vo.dataset.FieldVO();
        fieldVO.setName("code");
        fieldVO.setValue("x' OR '1'='1");

        assertTrue(bigDataDatasetService.duplicateFieldValueExists(13L, 2L, 1L, "t", fieldVO));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioJdbcTemplate).queryForObject(sql.capture(), eq(String.class));
        assertTrue(sql.getValue(), sql.getValue().endsWith("WHERE \"code\" = 'x'' OR ''1''=''1' LIMIT 1"));
    }

    /**
     * CWE-89 #20: an ordinary value without quotes gives the same duplicate query as before.
     */
    @Test
    public void duplicateFieldValueExistsPlainValueUnchangedTest() {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3HelperPrivate", s3HelperPrivate);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
            .thenReturn("\"rn3-dataset\".\"t\"");
        Mockito.when(s3HelperPrivate.checkFolderExist(any(), Mockito.anyString())).thenReturn(true);
        Mockito.when(dremioHelperService.checkFolderPromoted(any(), Mockito.any())).thenReturn(true);
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class)))
            .thenReturn("rec1");
        org.eea.interfaces.vo.dataset.FieldVO fieldVO = new org.eea.interfaces.vo.dataset.FieldVO();
        fieldVO.setName("code");
        fieldVO.setValue("AT001");

        assertTrue(bigDataDatasetService.duplicateFieldValueExists(13L, 2L, 1L, "t", fieldVO));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioJdbcTemplate).queryForObject(sql.capture(), eq(String.class));
        assertTrue(sql.getValue(), sql.getValue().endsWith("WHERE \"code\" = 'AT001' LIMIT 1"));
    }

    /** CWE-22 (VG-048): an upload name with directory parts is stored under its own name, inside the import folder. */
    @Test
    public void storeImportFilesCsvNameWithParentSegmentsStaysInImportFolderTest() throws Exception {
        File importRoot = importRoot();

        List<File> files = storeImportFiles(importRoot, "sub/../../evil.csv", null, "csv", csvUpload("sub/../../evil.csv"));

        assertEquals(Collections.singletonList(new File(importRoot, "1/evil.csv")), files);
        assertEquals("a,b", new String(Files.readAllBytes(files.get(0).toPath())));
        assertFalse(new File(importRoot, "evil.csv").exists());
    }

    @Test
    public void storeImportFilesCsvNameWithWindowsSeparatorsStaysInImportFolderTest() throws Exception {
        File importRoot = importRoot();

        List<File> files = storeImportFiles(importRoot, "..\\..\\evil.csv", null, "csv", csvUpload("..\\..\\evil.csv"));

        assertEquals(Collections.singletonList(new File(importRoot, "1/evil.csv")), files);
        assertFalse(new File(importRoot.getParentFile(), "evil.csv").exists());
    }

    @Test
    public void storeImportFilesPlainCsvNameUnchangedTest() throws Exception {
        File importRoot = importRoot();

        List<File> files = storeImportFiles(importRoot, "data.csv", null, "csv", csvUpload("data.csv"));

        assertEquals(Collections.singletonList(new File(importRoot, "1/data.csv")), files);
        assertEquals("a,b", new String(Files.readAllBytes(files.get(0).toPath())));
    }

    /** The ZIP itself is stored first under the upload name: it must land inside the import folder too. */
    @Test
    public void storeImportFilesZipNameWithParentSegmentsStoresZipInImportFolderTest() throws Exception {
        File importRoot = importRoot();
        Mockito.when(datasetService.getMimetype("t.csv")).thenReturn("csv");
        HelperMultipartFileMapper upload = new HelperMultipartFileMapper();
        upload.setOriginalFilename("../../evil.zip");
        upload.setInputStream(new ByteArrayInputStream(zipWithEntry("t.csv", "a,b")));
        upload.setFileNull(false);

        List<File> files = storeImportFiles(importRoot, "../../evil.zip", null, "zip", upload);

        assertTrue(new File(importRoot, "1/evil.zip").exists());
        assertFalse(new File(importRoot, "evil.zip").exists());
        assertFalse(new File(importRoot.getParentFile(), "evil.zip").exists());
        assertEquals(Collections.singletonList(new File(importRoot, "1/t.csv")), files);
    }

    @Test
    public void storeImportFilesWithPreparationCodeStaysInPreparationFolderTest() throws Exception {
        File importRoot = importRoot();
        assertTrue(new File(importRoot, "1").mkdir());

        List<File> files = storeImportFiles(importRoot, "../evil.csv", "sv-1", "csv", csvUpload("../evil.csv"));

        assertEquals(Collections.singletonList(new File(importRoot, "1/sv-1/evil.csv")), files);
        assertFalse(new File(importRoot, "1/evil.csv").exists());
    }

    /** VG-050: a ZIP that unzips over the limit fails and leaves no unzipped CSV on the import disk. */
    @Test
    public void storeImportFilesZipOverLimitDeletesUnzippedFilesTest() throws Exception {
        File importRoot = importRoot();
        ReflectionTestUtils.setField(bigDataDatasetService, "zipMaxTotalBytes", 1000L);
        Mockito.when(datasetService.getMimetype("t1.csv")).thenReturn("csv");
        Mockito.when(datasetService.getMimetype("t2.csv")).thenReturn("csv");
        HelperMultipartFileMapper upload = new HelperMultipartFileMapper();
        upload.setOriginalFilename("bomb.zip");
        upload.setInputStream(new ByteArrayInputStream(zipWithEntries("t1.csv", 600, "t2.csv", 600)));
        upload.setFileNull(false);

        try {
            storeImportFiles(importRoot, "bomb.zip", null, "zip", upload);
            fail("ZIP limit not applied");
        } catch (UndeclaredThrowableException e) {
            assertTrue(e.getCause() instanceof ZipLimitExceededException);
        }

        assertFalse(new File(importRoot, "1/t1.csv").exists());
        assertFalse(new File(importRoot, "1/t2.csv").exists());
    }

    /** VG-031: a valid preparation code gets its ETL folder under the dataset import folder. */
    @Test
    public void createEtlImportFolderWithPreparationCodeTest() throws Exception {
        File importRoot = importRoot();

        File etlImportFolder = bigDataDatasetService.createEtlImportFolder(1L, 5L, "sv-1");

        assertEquals(new File(importRoot, "1/sv-1/etlImport_5").getCanonicalFile(), etlImportFolder);
        assertTrue(etlImportFolder.isDirectory());
    }

    /** VG-031: a preparation code cannot move the ETL folder to another dataset or outside the import root. */
    @Test
    public void createEtlImportFolderRejectsPreparationCodeOutsideDatasetTest() throws Exception {
        File importRoot = importRoot();

        for (String code : Arrays.asList("../2", "../../outside", "..", ".", "a/b", "a\\b",
            importRoot.getParentFile().getAbsolutePath())) {
            try {
                bigDataDatasetService.createEtlImportFolder(1L, 5L, code);
                fail("Preparation code accepted: " + code);
            } catch (IllegalArgumentException e) {
                // expected
            }
        }

        assertFalse(new File(importRoot, "2").exists());
        assertFalse(new File(importRoot.getParentFile(), "outside").exists());
        assertFalse(new File(importRoot, "etlImport_5").exists());
        assertFalse(new File(importRoot, "1/etlImport_5").exists());
    }

    /** VG-031: the UI import resolves the same preparation folder and rejects the same codes. */
    @Test
    public void storeImportFilesRejectsPreparationCodeOutsideDatasetTest() throws Exception {
        File importRoot = importRoot();
        assertTrue(new File(importRoot, "1").mkdir());

        try {
            storeImportFiles(importRoot, "data.csv", "../2", "csv", csvUpload("data.csv"));
            fail("Preparation code accepted");
        } catch (IllegalArgumentException e) {
            // expected
        }

        assertFalse(new File(importRoot, "2").exists());
    }

    /** A ZIP file with two entries of highly compressible content of the given sizes. */
    private static byte[] zipWithEntries(String name1, int size1, String name2, int size2) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name1));
            zip.write(new byte[size1]);
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(name2));
            zip.write(new byte[size2]);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    /** A fresh import root (importPath) inside the test's temporary folder, so no write can leave the sandbox. */
    private File importRoot() throws IOException {
        File importRoot = temporaryFolder.newFolder("sandbox", "import");
        ReflectionTestUtils.setField(bigDataDatasetService, "importPath", importRoot.getPath());
        return importRoot;
    }

    @SuppressWarnings("unchecked")
    private List<File> storeImportFiles(File importRoot, String fileName, String preparationCode, String mimeType,
                                        HelperMultipartFileMapper upload) {
        ImportFileInDremioInfo info = new ImportFileInDremioInfo(1L, 1L, 1L, 1L, null, fileName, false, ",", null, null,
            preparationCode);
        return (List<File>) ReflectionTestUtils.invokeMethod(bigDataDatasetService, "storeImportFiles", info, null,
            mimeType, upload);
    }

    private static HelperMultipartFileMapper csvUpload(String originalFilename) {
        HelperMultipartFileMapper upload = new HelperMultipartFileMapper();
        upload.setOriginalFilename(originalFilename);
        upload.setInputStream(new ByteArrayInputStream("a,b".getBytes(StandardCharsets.UTF_8)));
        upload.setFileNull(false);
        return upload;
    }

    /**
     * A canonical UUID, the only shape a stored big-data record_id ever has.
     */
    private static final String VALID_RECORD_ID = "1ae19988-c9b9-4ec1-8cd3-8cc00ca0e25e";
    
    // ---------------------------------------------------------------------------------------------
    // CWE-89 (recordId / attachment file name): a recordId must be a UUID before it is written into a
    // Dremio statement, and the uploaded file name is written as a quote-escaped text value.
    // ---------------------------------------------------------------------------------------------
    /**
     * The record-delete payload from the finding: as an id list it turns "in (...)" into OR ('1'='1).
     */
    private static final String INJECTED_RECORD_ID = "x') OR ('1'='1";
    private static final String CASCADE_NAME_FIELD_ID = "5f0000000000000000000001";
    private static final String CASCADE_KEY_FIELD_ID = "5f0000000000000000000002";
    private static final String CASCADE_LINK_FIELD_ID = "5f0000000000000000000003";
    private static final String CASCADE_SECOND_LINK_FIELD_ID = "5f0000000000000000000004";

    private static byte[] zipWithEntry(String entryName, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
        
    }
    
    @Test
    public void deleteRecordInjectedRecordIdIsRejectedBeforeAnySqlTest() {
        try {
            bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, new TableSchemaVO(),
                    new ArrayList<>(Collections.singletonList(INJECTED_RECORD_ID)), false);
            fail("Expected the injected record id to be rejected");
        } catch (Exception e) {
            assertTrue(e.getClass().getName(), e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void deleteRecordNullRecordIdIsRejectedTest() {
        try {
            bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, new TableSchemaVO(),
                    new ArrayList<>(Collections.singletonList((String) null)), false);
            fail("Expected the null record id to be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void updateFieldInjectedRecordIdIsRejectedBeforeAnySqlTest() {
        try {
            bigDataDatasetService.updateField(2L, 1L, 13L,
                    new org.eea.interfaces.vo.dataset.FieldVO(), INJECTED_RECORD_ID, new TableSchemaVO(), false);
            fail("Expected the injected record id to be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void updateRecordsInjectedRecordIdIsRejectedBeforeAnySqlTest() {
        // a valid record first: it must not be updated either, so the whole batch is checked before any UPDATE
        org.eea.interfaces.vo.dataset.RecordVO validRecord = new org.eea.interfaces.vo.dataset.RecordVO();
        validRecord.setId(VALID_RECORD_ID);
        org.eea.interfaces.vo.dataset.RecordVO injectedRecord = new org.eea.interfaces.vo.dataset.RecordVO();
        injectedRecord.setId(INJECTED_RECORD_ID);
        TableSchemaVO table = new TableSchemaVO();
        table.setNameTableSchema("t");
        try {
            bigDataDatasetService.updateRecords(2L, 1L, 13L, null, table,
                    new ArrayList<>(Arrays.asList(validRecord, injectedRecord)), false);
            fail("Expected the injected record id to be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void getAttachmentDLInjectedRecordIdIsRejectedBeforeAnySqlTest() {
        try {
            bigDataDatasetService.getAttachmentDL(13L, null, 2L, 1L, "t", "attach", "f.txt", INJECTED_RECORD_ID, null);
            fail("Expected the injected record id to be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void deleteAttachmentDLInjectedRecordIdIsRejectedBeforeAnySqlTest() {
        try {
            bigDataDatasetService.deleteAttachmentDL(13L, null, 2L, 1L, "t", "attach", "f.txt", INJECTED_RECORD_ID);
            fail("Expected the injected record id to be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void updateAttachmentDLInjectedRecordIdIsRejectedBeforeAnySqlTest() {
        try {
            bigDataDatasetService.updateAttachmentDL(13L, null, 2L, 1L, "t", "attach", null, INJECTED_RECORD_ID, null);
            fail("Expected the injected record id to be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof EEAIllegalArgumentException);
            assertEquals("record_id", e.getMessage());
        }
        Mockito.verifyNoInteractions(dremioHelperService, dremioJdbcTemplate);
    }
    
    @Test
    public void updateFieldsValidRecordIdBuildsWhereClauseTest() throws Exception {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
                .thenReturn("\"rn3-dataset\".\"t\"");
        Mockito.when(spatialDataHandling.geoJsonHeadersAreNotEmpty(any())).thenReturn(false);
        Mockito.when(dremioHelperService.executeSqlStatement(Mockito.anyString())).thenReturn("pid");
        org.eea.interfaces.vo.dataset.FieldVO field = new org.eea.interfaces.vo.dataset.FieldVO();
        field.setName("col");
        field.setValue("v");
        
        bigDataDatasetService.updateFields(2L, 1L, 13L,
                new ArrayList<>(Collections.singletonList(field)), VALID_RECORD_ID, new TableSchemaVO(), false);
        
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService).executeSqlStatement(sql.capture());
        assertTrue(sql.getValue(), sql.getValue().endsWith("WHERE \"record_id\" = '" + VALID_RECORD_ID + "'"));
    }
    
    @Test
    public void updateRecordsValidRecordIdsUpdateEachRecordTest() throws Exception {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
                .thenReturn("\"rn3-dataset\".\"t\"");
        final String secondRecordId = VALID_RECORD_ID.toUpperCase();
        List<org.eea.interfaces.vo.dataset.RecordVO> records = new ArrayList<>();
        for (String id : Arrays.asList(VALID_RECORD_ID, secondRecordId)) {
            org.eea.interfaces.vo.dataset.FieldVO field = new org.eea.interfaces.vo.dataset.FieldVO();
            field.setName("col");
            field.setValue("v");
            org.eea.interfaces.vo.dataset.RecordVO record = new org.eea.interfaces.vo.dataset.RecordVO();
            record.setId(id);
            record.setFields(new ArrayList<>(Collections.singletonList(field)));
            records.add(record);
        }
        TableSchemaVO table = new TableSchemaVO();
        table.setNameTableSchema("t");
        
        bigDataDatasetService.updateRecords(2L, 1L, 13L, null, table, records, false);
        
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService, Mockito.times(2)).executeSqlStatement(sql.capture());
        assertTrue(sql.getAllValues().get(0).endsWith("WHERE \"record_id\" = '" + VALID_RECORD_ID + "'"));
        assertTrue(sql.getAllValues().get(1).endsWith("WHERE \"record_id\" = '" + secondRecordId + "'"));
    }
    
    @Test
    public void deleteRecordValidRecordIdsBuildDeleteStatementTest() throws Exception {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
                .thenReturn("\"rn3-dataset\".\"t\"");
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(Long.class))).thenReturn(3L);
        final String secondRecordId = "0b7c4d4e-2f5a-4c1b-9d3e-5a6b7c8d9e0f";
        RecordSchemaVO recordSchema = new RecordSchemaVO();
        recordSchema.setFieldSchema(new ArrayList<>());
        TableSchemaVO table = new TableSchemaVO();
        table.setNameTableSchema("t");
        table.setRecordSchema(recordSchema);
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, table,
                new ArrayList<>(Arrays.asList(VALID_RECORD_ID, secondRecordId)), false);
        
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService).executeSqlStatement(sql.capture());
        assertTrue(sql.getValue(), sql.getValue().endsWith(
                "WHERE record_id in ('" + VALID_RECORD_ID + "', '" + secondRecordId + "')"));
    }
    
    @Test
    public void deleteRecordCascadeWithoutReferencedKeyDeletesOnlyTheRecordTest() throws Exception {
        stubCascadeTablePaths();
        TableSchemaVO table = cascadeTable("Parent", cascadeField(CASCADE_NAME_FIELD_ID, "name", false));
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, table,
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        Mockito.verify(dremioJdbcTemplate, Mockito.never()).queryForObject(Mockito.anyString(), eq(String.class));
        Mockito.verifyNoInteractions(pkCatalogueRepository, datasetSchemaService);
        assertOnlyParentRecordDeleted();
    }
    
    @Test
    public void deleteRecordCascadeKeyMissingFromCatalogueDeletesOnlyTheRecordTest() throws Exception {
        stubCascadeTablePaths();
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class))).thenReturn("K1");
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, cascadeParentTable(),
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        Mockito.verify(pkCatalogueRepository).findByIdPk(new ObjectId(CASCADE_KEY_FIELD_ID));
        Mockito.verifyNoInteractions(datasetSchemaService);
        assertOnlyParentRecordDeleted();
    }
    
    @Test
    public void deleteRecordCascadeKeyNotReferencedDeletesOnlyTheRecordTest() throws Exception {
        stubCascadeTablePaths();
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(String.class))).thenReturn("K1");
        Mockito.when(pkCatalogueRepository.findByIdPk(new ObjectId(CASCADE_KEY_FIELD_ID)))
                .thenReturn(new PkCatalogueSchema());
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, cascadeParentTable(),
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        Mockito.verifyNoInteractions(datasetSchemaService);
        assertOnlyParentRecordDeleted();
    }
    
    @Test
    public void deleteRecordCascadeKeyWithQuoteIsEscapedAndLinkedRecordDeletedTest() throws Exception {
        stubCascadeTablePaths();
        final String childRecordId = "0b7c4d4e-2f5a-4c1b-9d3e-5a6b7c8d9e0f";
        TableSchemaVO parent = stubCascadeLinkedTables("O'Brien",
                cascadeTable("Child", cascadeField(CASCADE_LINK_FIELD_ID, "parent_code", null)));
        Mockito.when(s3HelperPrivate.checkFolderExist(any(), Mockito.anyString())).thenReturn(true);
        Mockito.when(dremioHelperService.checkFolderPromoted(any(), eq("Child"))).thenReturn(true);
        Mockito.when(dremioJdbcTemplate.queryForList(Mockito.anyString(), eq(String.class)))
                .thenReturn(new ArrayList<>(Collections.singletonList(childRecordId)));
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, parent,
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        assertEquals("SELECT record_id FROM \"Child\" WHERE parent_code = 'O''Brien'", captureLinkedLookup());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService, Mockito.times(2)).executeSqlStatement(sql.capture());
        assertEquals("DELETE FROM \"Child\"  WHERE record_id in ('" + childRecordId + "')", sql.getAllValues().get(0));
        assertEquals("DELETE FROM \"Parent\"  WHERE record_id in ('" + VALID_RECORD_ID + "')", sql.getAllValues().get(1));
    }
    
    @Test
    public void deleteRecordCascadeInjectedKeyStaysOneTextValueTest() throws Exception {
        stubCascadeTablePaths();
        TableSchemaVO parent = stubCascadeLinkedTables("x' OR '1'='1",
                cascadeTable("Child", cascadeField(CASCADE_LINK_FIELD_ID, "parent_code", null)));
        Mockito.when(s3HelperPrivate.checkFolderExist(any(), Mockito.anyString())).thenReturn(true);
        Mockito.when(dremioHelperService.checkFolderPromoted(any(), eq("Child"))).thenReturn(true);
        Mockito.when(dremioJdbcTemplate.queryForList(Mockito.anyString(), eq(String.class))).thenReturn(new ArrayList<>());
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, parent,
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        assertEquals("SELECT record_id FROM \"Child\" WHERE parent_code = 'x'' OR ''1''=''1'", captureLinkedLookup());
        assertOnlyParentRecordDeleted();
    }
    
    @Test
    public void deleteRecordCascadeNullKeyKeepsNullLookupTest() throws Exception {
        stubCascadeTablePaths();
        TableSchemaVO parent = stubCascadeLinkedTables(null,
                cascadeTable("Child", cascadeField(CASCADE_LINK_FIELD_ID, "parent_code", null)));
        Mockito.when(s3HelperPrivate.checkFolderExist(any(), Mockito.anyString())).thenReturn(true);
        Mockito.when(dremioHelperService.checkFolderPromoted(any(), eq("Child"))).thenReturn(true);
        Mockito.when(dremioJdbcTemplate.queryForList(Mockito.anyString(), eq(String.class))).thenReturn(null);
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, parent,
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        // as before the fix: a missing key is looked up as the text 'null', not as an empty value
        assertEquals("SELECT record_id FROM \"Child\" WHERE parent_code = 'null'", captureLinkedLookup());
        assertOnlyParentRecordDeleted();
    }
    
    @Test
    public void deleteRecordCascadeSkipsLinkedTablesNotInDremioTest() throws Exception {
        stubCascadeTablePaths();
        TableSchemaVO parent = stubCascadeLinkedTables("K1",
                cascadeTable("ChildWithoutFolder", cascadeField(CASCADE_LINK_FIELD_ID, "parent_code", null)),
                cascadeTable("ChildNotPromoted", cascadeField(CASCADE_SECOND_LINK_FIELD_ID, "parent_code", null)));
        Mockito.when(s3HelperPrivate.checkFolderExist(any(), Mockito.anyString())).thenAnswer(invocation ->
                "ChildNotPromoted".equals(invocation.<S3PathResolver>getArgument(0).getTableName()));
        Mockito.when(dremioHelperService.checkFolderPromoted(any(), eq("ChildNotPromoted"))).thenReturn(false);
        
        bigDataDatasetService.deleteRecord(2L, 1L, 13L, null, parent,
                new ArrayList<>(Collections.singletonList(VALID_RECORD_ID)), true);
        
        Mockito.verify(s3HelperPrivate, Mockito.times(2)).checkFolderExist(any(), Mockito.anyString());
        Mockito.verify(dremioJdbcTemplate, Mockito.never()).queryForList(Mockito.anyString(), eq(String.class));
        assertOnlyParentRecordDeleted();
    }

    @Test
    public void getAttachmentDLValidRecordIdReadsItsS3FileTest() throws Exception {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3HelperPrivate", s3HelperPrivate);
        Mockito.when(datasetMetabaseService.getDatasetType(13L)).thenReturn(DatasetTypeEnum.REPORTING);
        Mockito.when(s3Service.getS3Path(any(S3PathResolver.class))).thenReturn("s3/path");
        File stored = Files.createTempFile("attachment", ".txt").toFile();
        stored.deleteOnExit();
        Files.write(stored.toPath(), "x".getBytes());
        Mockito.when(s3HelperPrivate.getFileFromS3(eq("s3/path"), eq("f.txt"), any(), any())).thenReturn(stored);
        
        AttachmentDLVO attachment = bigDataDatasetService.getAttachmentDL(13L, null, 2L, 1L, "t", "attach", "f.txt",
                VALID_RECORD_ID, null);
        
        assertEquals("f.txt", attachment.getFileName());
        ArgumentCaptor<S3PathResolver> resolver = ArgumentCaptor.forClass(S3PathResolver.class);
        Mockito.verify(s3Service).getS3Path(resolver.capture());
        assertEquals("attach_" + VALID_RECORD_ID + ".txt", resolver.getValue().getFilename());
    }
    
    @Test
    public void deleteAttachmentDLValidRecordIdClearsFieldAndFileTest() throws Exception {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
                .thenReturn("\"rn3-dataset\".\"t\"");
        
        bigDataDatasetService.deleteAttachmentDL(13L, null, 2L, 1L, "t", "attach", "f.txt", VALID_RECORD_ID);
        
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService).executeSqlStatement(sql.capture());
        assertTrue(sql.getValue(), sql.getValue().endsWith("SET attach='' WHERE record_id='" + VALID_RECORD_ID + "'"));
        ArgumentCaptor<S3PathResolver> resolver = ArgumentCaptor.forClass(S3PathResolver.class);
        Mockito.verify(s3Service).getS3Path(resolver.capture());
        assertEquals("attach_" + VALID_RECORD_ID + ".txt", resolver.getValue().getFilename());
    }
    
    @Test
    public void updateAttachmentDLFileNameQuoteIsEscapedTest() throws EEAException {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString()))
                .thenReturn("\"rn3-dataset\".\"t\"");
        MultipartFile upload = Mockito.mock(MultipartFile.class);
        Mockito.when(upload.getOriginalFilename()).thenReturn("a' , \"attach\"='b.txt");
        // stop after the attachment-name UPDATE is built, before the file is written to disk
        Mockito.when(dremioHelperService.executeSqlStatement(Mockito.anyString()))
                .thenThrow(new RuntimeException("stop before file IO"));
        
        try {
            bigDataDatasetService.updateAttachmentDL(13L, null, 2L, 1L, "t", "attach", upload, VALID_RECORD_ID, null);
            fail("Expected the stubbed Dremio call to stop execution");
        } catch (RuntimeException e) {
            assertEquals("stop before file IO", e.getMessage());
        }
        
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService).executeSqlStatement(sql.capture());
        assertTrue(sql.getValue(), sql.getValue().contains(
                "SET attach='a'' , \"attach\"=''b.txt' WHERE record_id='" + VALID_RECORD_ID + "'"));
    }
    
    private static TableSchemaVO cascadeParentTable() {
        return cascadeTable("Parent", cascadeField(CASCADE_NAME_FIELD_ID, "name", false),
                cascadeField(CASCADE_KEY_FIELD_ID, "code", true));
    }
    
    private static TableSchemaVO cascadeTable(String name, FieldSchemaVO... fields) {
        RecordSchemaVO recordSchema = new RecordSchemaVO();
        recordSchema.setFieldSchema(new ArrayList<>(Arrays.asList(fields)));
        TableSchemaVO table = new TableSchemaVO();
        table.setNameTableSchema(name);
        table.setRecordSchema(recordSchema);
        return table;
    }
    
    private static FieldSchemaVO cascadeField(String id, String name, Boolean pkReferenced) {
        FieldSchemaVO field = new FieldSchemaVO();
        field.setId(id);
        field.setName(name);
        field.setPkReferenced(pkReferenced);
        return field;
    }
    
    /**
     * Table paths named after their table, and a table that keeps rows after the delete (no folder removal).
     */
    private void stubCascadeTablePaths() {
        S3Service s3Service = Mockito.mock(S3Service.class);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3ServicePrivate", s3Service);
        ReflectionTestUtils.setField(bigDataDatasetService, "s3HelperPrivate", s3HelperPrivate);
        Mockito.when(s3Service.getTableAsFolderQueryPath(any(), Mockito.anyString())).thenAnswer(invocation ->
                "\"" + invocation.<S3PathResolver>getArgument(0).getTableName() + "\"");
        Mockito.when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), eq(Long.class))).thenReturn(3L);
    }
    
    /**
     * Parent table whose key field (read as {@code keyValue}) is referenced by the first field of each linked table.
     */
    private TableSchemaVO stubCascadeLinkedTables(String keyValue, TableSchemaVO... linkedTables) throws EEAException {
        TableSchemaVO parent = cascadeParentTable();
        Mockito.when(dremioJdbcTemplate.queryForObject(
                "SELECT code FROM \"Parent\" WHERE record_id = '" + VALID_RECORD_ID + "'", String.class)).thenReturn(keyValue);
        PkCatalogueSchema catalogue = new PkCatalogueSchema();
        catalogue.setReferenced(Arrays.stream(linkedTables)
                .map(table -> new ObjectId(table.getRecordSchema().getFieldSchema().get(0).getId()))
                .collect(Collectors.toList()));
        Mockito.when(pkCatalogueRepository.findByIdPk(new ObjectId(CASCADE_KEY_FIELD_ID))).thenReturn(catalogue);
        List<TableSchemaVO> tables = new ArrayList<>(Collections.singletonList(parent));
        tables.addAll(Arrays.asList(linkedTables));
        DataSetSchemaVO schema = new DataSetSchemaVO();
        schema.setTableSchemas(tables);
        Mockito.when(datasetSchemaService.getDataSchemaByDatasetId(false, 13L)).thenReturn(schema);
        return parent;
    }
    
    private String captureLinkedLookup() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioJdbcTemplate).queryForList(sql.capture(), eq(String.class));
        return sql.getValue();
    }
    
    private void assertOnlyParentRecordDeleted() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(dremioHelperService).executeSqlStatement(sql.capture());
        assertEquals("DELETE FROM \"Parent\"  WHERE record_id in ('" + VALID_RECORD_ID + "')", sql.getValue());
    }
}
