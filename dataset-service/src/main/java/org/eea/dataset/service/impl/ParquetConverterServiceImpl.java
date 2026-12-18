package org.eea.dataset.service.impl;

import com.opencsv.CSVWriter;

import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.commons.lang.BooleanUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.eea.datalake.service.DremioHelperService;
import org.eea.datalake.service.S3ConvertService;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.SpatialDataHandling;
import org.eea.datalake.service.annotation.ImportDataLakeCommons;
import org.eea.datalake.service.impl.S3ServiceImpl;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.datalake.service.model.TextFieldLengthInfo;
import org.eea.dataset.configuration.util.CsvHeaderMapping;
import org.eea.dataset.exception.InvalidFileException;
import org.eea.dataset.mapper.DataSetMetabaseMapper;
import org.eea.dataset.mapper.TableSchemaMapper;
import org.eea.dataset.persistence.metabase.domain.DataSetMetabase;
import org.eea.dataset.persistence.metabase.domain.DatasetTable;
import org.eea.dataset.persistence.metabase.domain.DesignDataset;
import org.eea.dataset.persistence.metabase.domain.Statistics;
import org.eea.dataset.persistence.schemas.domain.DataSetSchema;
import org.eea.dataset.persistence.schemas.domain.FieldSchema;
import org.eea.dataset.persistence.schemas.domain.RecordSchema;
import org.eea.dataset.persistence.schemas.domain.TableSchema;
import org.eea.dataset.service.*;
import org.eea.dataset.service.file.FileCommonUtils;
import org.eea.dataset.service.helper.FileTreatmentHelper;
import org.eea.dataset.service.model.FileWithRecordNum;
import org.eea.dataset.service.model.ImportFileInDremioInfo;
import org.eea.datalake.service.model.SpatialFieldInfo;
import org.eea.exception.DremioApiException;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.exception.SRIDConversionException;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaIdNameVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.orchestrator.enums.JobInfoEnum;
import org.eea.utils.LiteralConstants;
import org.eea.utils.UtilityClass;
import org.locationtech.jts.io.ParseException;
import org.mozilla.universalchardet.UniversalDetector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.eea.utils.LiteralConstants.*;

@ImportDataLakeCommons
@Service
public class ParquetConverterServiceImpl implements ParquetConverterService {

  private static final Logger LOG = LoggerFactory.getLogger(ParquetConverterServiceImpl.class);

  private final static String MODIFIED_CSV_SUFFIX = "_%s.csv";
  private final static String CSV_EXTENSION = ".csv";
  private final static String PARQUET_EXTENSION = ".parquet";
  private final static String DEFAULT_PARQUET_NAME = "0_0_0.parquet";

  public static final String MEASUREMENTS = "MEASUREMENTS";

  @Value("${loadDataDelimiter}")
  private char defaultDelimiter;

  @Value("${dremio.parquetConverter.custom}")
  private Boolean convertParquetWithCustomWay;

  @Value("${dremio.parquetConverter.custom.maxCsvLinesPerFile}")
  private Integer maxCsvLinesPerFile;

  @Value("${dremio.spatialdata.batch.size}")
  private Integer spatialDataBatchSize;

  @Value("${dataset.fieldMaxLength}")
  private int fieldMaxLength;

  private final FileCommonUtils fileCommonUtils;
  private final FileTreatmentHelper fileTreatmentHelper;
  private final DremioHelperService dremioHelperService;
  private final S3ServiceImpl s3Service;
  private final S3Helper s3Helper;
  private final JobControllerZuul jobControllerZuul;
  private final DatasetMetabaseService datasetMetabaseService;
  private final DatasetSchemaService datasetSchemaService;
  private final SpatialDataHandling spatialDataHandling;
  private final BigDataDatasetService bigDataDatasetService;
  private final S3ConvertService s3ConvertService;
  private DataSetMetabaseMapper dataSetMetabaseMapper;
  private TableSchemaMapper tableSchemaMapper;
  private final StatisticsService statisticsService;
  private JdbcTemplate dremioJdbcTemplate;
  private final ReleaseFieldLimitWarningComponentImpl releaseFieldLimitWarningComponent;

  private DatasetTableService datasetTableService;

  private CreateEmptyTables createEmptyTables;

  public ParquetConverterServiceImpl(FileCommonUtils fileCommonUtils,
                                     DremioHelperService dremioHelperService,
                                     S3ServiceImpl s3Service,
                                     S3Helper s3Helper,
                                     JobControllerZuul jobControllerZuul,
                                     DatasetMetabaseService datasetMetabaseService,
                                     @Lazy DatasetSchemaService datasetSchemaService,
                                     SpatialDataHandling spatialDataHandling,
                                     @Lazy FileTreatmentHelper fileTreatmentHelper,
                                     JdbcTemplate dremioJdbcTemplate,
                                     @Lazy BigDataDatasetService bigDataDatasetService,
                                     S3ConvertService s3ConvertService,
                                     TableSchemaMapper tableSchemaMapper,
                                     DataSetMetabaseMapper dataSetMetabaseMapper,
                                     StatisticsService statisticsService,
                                     ReleaseFieldLimitWarningComponentImpl releaseFieldLimitWarningComponent,
                                     DatasetTableService datasetTableService, CreateEmptyTables createEmptyTables) {
    this.fileCommonUtils = fileCommonUtils;
    this.dremioHelperService = dremioHelperService;
    this.s3Service = s3Service;
    this.s3Helper = s3Helper;
    this.jobControllerZuul = jobControllerZuul;
    this.datasetMetabaseService = datasetMetabaseService;
    this.datasetSchemaService = datasetSchemaService;
    this.spatialDataHandling = spatialDataHandling;
    this.fileTreatmentHelper = fileTreatmentHelper;
    this.dremioJdbcTemplate = dremioJdbcTemplate;
    this.bigDataDatasetService = bigDataDatasetService;
    this.tableSchemaMapper = tableSchemaMapper;
    this.s3ConvertService = s3ConvertService;
    this.dataSetMetabaseMapper = dataSetMetabaseMapper;
    this.statisticsService = statisticsService;
    this.releaseFieldLimitWarningComponent = releaseFieldLimitWarningComponent;
    this.datasetTableService = datasetTableService;
    this.createEmptyTables = createEmptyTables;
  }

  @Override
  public void convertCsvFilesToParquetFiles(ImportFileInDremioInfo importFileInDremioInfo, List<File> csvFiles, DataSetSchema dataSetSchema, DataSetMetabaseVO dataSetMetabaseVO) throws Exception {
    boolean isPreparationDataset = StringUtils.isNotBlank(importFileInDremioInfo.getPreparationCode());
    int numberOfEmptyFiles = 0;
    int numberOfFailedImportsForFixedNumberOfRecordsWithoutReplace = 0;
    int numberOfFailedImportsForWrongNumberOfRecords = 0;
    int numberOfFailedImportsForOnlyReadOnlyFields = 0;
    int numberOfFailedImportsForReadOnlyTables = 0;
    int numberOfImportsForMismatchOfData = 0;
    int numberOfImportsForWrongHeaders = 0;
    String fileExtension = StringUtils.isNotBlank(importFileInDremioInfo.getTableSchemaId()) ? CSV : ZIP;
    DataSetMetabase dataSetMetabase = dataSetMetabaseMapper.classToEntity(datasetMetabaseService.findDatasetMetabase(importFileInDremioInfo.getDatasetId()));
    if(importFileInDremioInfo.getReplaceData()) {
      deleteAllDataBeforeImport(importFileInDremioInfo, String.valueOf(dataSetSchema.getIdDataSetSchema()), dataSetMetabaseVO); // delete also happens for preparation data
    }
    if (importFileInDremioInfo.getWarningMessages() == null) {
      importFileInDremioInfo.setWarningMessages(new ArrayList<>());
    }
    for (File csvFile : csvFiles) {
      TableSchemaVO tableSchemaVO = null;
      if (StringUtils.isNotBlank(importFileInDremioInfo.getTableSchemaId())) {
        tableSchemaVO = datasetSchemaService.getTableSchemaVO(importFileInDremioInfo.getTableSchemaId(), String.valueOf(dataSetSchema.getIdDataSetSchema()));
      } else {
        tableSchemaVO = getTableSchemaVO(csvFile.getName(), dataSetSchema, importFileInDremioInfo);
      }
      Long numberOfRecordsToBeInserted = convertCsvToParquet(csvFile, dataSetSchema, importFileInDremioInfo, tableSchemaVO, dataSetMetabaseVO);

      if(!isPreparationDataset){
      //update statistics
      updateImportStatistics(tableSchemaVO.getIdTableSchema(), numberOfRecordsToBeInserted.toString(), dataSetMetabase, fileExtension);
      }
    }

    // In #297461 empty tables in parquet bucket should always exist so recreating it
    if(StringUtils.isNotBlank(importFileInDremioInfo.getTableSchemaId())){
      createEmptyTables.runCreationForSpecificTableSchema(dataSetMetabaseVO, importFileInDremioInfo.getTableSchemaId());
    }
    else{
      createEmptyTables.runCreationForOneDataset(dataSetMetabaseVO);
    }

    //handle warnings
    if(importFileInDremioInfo.getWarningMessages() != null && !importFileInDremioInfo.getWarningMessages().isEmpty()) {
      for(String warningMessage : importFileInDremioInfo.getWarningMessages()) {
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY.getValue(null))) {
          numberOfEmptyFiles++;
        }
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_FIXED_NUM_WITHOUT_REPLACE_DATA.getValue(null))){
          numberOfFailedImportsForFixedNumberOfRecordsWithoutReplace++;
        }
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_WRONG_NUM_OF_RECORDS.getValue(null))){
          numberOfFailedImportsForWrongNumberOfRecords++;
        }
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_ONLY_READ_ONLY_FIELDS.getValue(null))){
          numberOfFailedImportsForOnlyReadOnlyFields++;
        }
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_READ_ONLY_TABLES.getValue(null))){
          numberOfFailedImportsForReadOnlyTables++;
        }
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_IMPORT_MISMATCH_OF_DATA.getValue(null))){
          numberOfImportsForMismatchOfData++;
        }
        if (warningMessage.equals(JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS.getValue(null))){
          numberOfImportsForWrongHeaders++;
        }
      }
    }

    //check if all imports failed and an error (instead of a warning) must be thrown
    if (numberOfEmptyFiles != 0) {
      if (numberOfEmptyFiles == csvFiles.size()) {
        importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_IMPORT_EMPTY_FILES);
        throw new Exception(EEAErrorMessage.ERROR_IMPORT_EMPTY_FILES);
      }
    }
    if (numberOfFailedImportsForFixedNumberOfRecordsWithoutReplace != 0) {
      if (numberOfFailedImportsForFixedNumberOfRecordsWithoutReplace == csvFiles.size()) {
        //all imports failed and an error (instead of a warning) must be thrown
        importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_IMPORT_FAILED_FIXED_NUM_WITHOUT_REPLACE_DATA);
        throw new Exception(EEAErrorMessage.ERROR_IMPORT_FAILED_FIXED_NUM_WITHOUT_REPLACE_DATA);
      }
    }

    if (numberOfFailedImportsForWrongNumberOfRecords != 0) {
      if (numberOfFailedImportsForWrongNumberOfRecords == csvFiles.size()) {
        //all imports failed and an error (instead of a warning) must be thrown
        importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_IMPORT_FAILED_WRONG_NUM_OF_RECORDS);
        throw new Exception(EEAErrorMessage.ERROR_IMPORT_FAILED_WRONG_NUM_OF_RECORDS);
      }
    }

    if (numberOfFailedImportsForOnlyReadOnlyFields != 0) {
      if (numberOfFailedImportsForOnlyReadOnlyFields == csvFiles.size()) {
        importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_IMPORT_FAILED_ONLY_READ_ONLY_FIELDS);
        throw new Exception(EEAErrorMessage.ERROR_IMPORT_FAILED_ONLY_READ_ONLY_FIELDS);
      }
    }

    if (numberOfFailedImportsForReadOnlyTables != 0) {
      if (numberOfFailedImportsForReadOnlyTables == csvFiles.size()) {
        importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_IMPORT_FAILED_READ_ONLY_TABLES);
        throw new Exception(EEAErrorMessage.ERROR_IMPORT_FAILED_READ_ONLY_TABLES);
      }
    }

    if (numberOfImportsForWrongHeaders != 0) {
      if (numberOfImportsForWrongHeaders == csvFiles.size()) {
        importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS);
        throw new Exception(EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS);
      }
    }
  }

  //returns the number of records that were inserted for a table
  private Long convertCsvToParquet(File csvFile, DataSetSchema dataSetSchema, ImportFileInDremioInfo importFileInDremioInfo, TableSchemaVO tableSchemaVO, DataSetMetabaseVO dataSetMetabaseVO) throws Exception {
    LOG.info("For job {} converting csv file {} to parquet file", importFileInDremioInfo, csvFile.getPath());
    final String preparationCode = importFileInDremioInfo.getPreparationCode();
    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);
    Long numberOfRecordsToBeInserted = 0L;
    try {
      String user =  SecurityContextHolder.getContext().getAuthentication().getName();

      DatasetTypeEnum datasetType = datasetMetabaseService.getDatasetType(importFileInDremioInfo.getDatasetId());
      //create a new csv file that contains records ids and data provider code as extra information
      List<FileWithRecordNum> csvFilesWithAddedColumns;
      String tableSchemaName = tableSchemaVO.getNameTableSchema();
      S3PathResolver s3ImportPathResolver;
      S3PathResolver s3TablePathResolver;

      String dremioPathForParquetFolder;
      if (isPreparationDataset){
         s3ImportPathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchemaName, tableSchemaName, S3_PREPARATION_IMPORT_FILE_PATH);
         s3TablePathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchemaName, tableSchemaName, S3_PREPARATION_TABLE_NAME_FOLDER_PATH);
         dremioPathForParquetFolder = getImportQueryPathForFolder(importFileInDremioInfo, tableSchemaName, tableSchemaName, LiteralConstants.S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH);

      }else {
        s3ImportPathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchemaName, tableSchemaName, S3_IMPORT_FILE_PATH);
        s3TablePathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchemaName, tableSchemaName, S3_TABLE_NAME_FOLDER_PATH);
        //path in dremio for the folder in current that represents the table of the dataset
        dremioPathForParquetFolder = getImportQueryPathForFolder(importFileInDremioInfo, tableSchemaName, tableSchemaName, LiteralConstants.S3_TABLE_AS_FOLDER_QUERY_PATH);

      }

      if (!DatasetTypeEnum.DESIGN.equals(datasetType) && !datasetType.equals(DatasetTypeEnum.REFERENCE) && tableSchemaVO.getRecordSchema().getFieldSchema().stream().allMatch(FieldSchemaVO::getReadOnly)) {
        importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_ONLY_READ_ONLY_FIELDS.getValue(null));
        return 0L;
      }

      if (!DatasetTypeEnum.DESIGN.equals(datasetType) && !datasetType.equals(DatasetTypeEnum.REFERENCE) && BooleanUtils.isTrue(tableSchemaVO.getReadOnly())) {
        importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_READ_ONLY_TABLES.getValue(null));
        return 0L;
      }
     //TODO FOR CODE TO HANDLE READ ONLY DIFFERENT FOR PREPARATIONS START - WHEN iceberg for preparations is ready to revisit
      Boolean readOnlyFieldsExist = tableSchemaVO.getRecordSchema().getFieldSchema().stream().anyMatch(FieldSchemaVO::getReadOnly);
      if (!DatasetTypeEnum.DESIGN.equals(datasetType) && !DatasetTypeEnum.REFERENCE.equals(datasetType) && readOnlyFieldsExist && importFileInDremioInfo.getReplaceData()  && StringUtils.isBlank(importFileInDremioInfo.getPreparationCode())) {
        //convert old table to iceberg
        Long providerId = (importFileInDremioInfo.getProviderId() != null) ? importFileInDremioInfo.getProviderId() : 0L;
        bigDataDatasetService.convertParquetToIcebergTable(importFileInDremioInfo.getDatasetId(), preparationCode, importFileInDremioInfo.getDataflowId(), providerId, tableSchemaVO, dataSetSchema.getIdDataSetSchema().toString(), null);
        DatasetTable datasetTableEntry = new DatasetTable(importFileInDremioInfo.getDatasetId(), preparationCode, dataSetSchema.getIdDataSetSchema().toString(), tableSchemaVO.getIdTableSchema(), true, user, null);
        datasetTableService.saveOrUpdateDatasetTableEntry(datasetTableEntry);
        S3PathResolver s3IcebergTablePathResolver = new S3PathResolver(importFileInDremioInfo.getDataflowId(), providerId, importFileInDremioInfo.getDatasetId(), tableSchemaVO.getNameTableSchema(), tableSchemaVO.getNameTableSchema(), S3_TABLE_AS_FOLDER_QUERY_PATH);
        s3IcebergTablePathResolver.setIsIcebergTable(true);
        s3IcebergTablePathResolver.setPreparationCode(preparationCode);
        try {
          Long numberOfRecordsUpdated = updatePrefilledDataBasedOnReadOnlyData(importFileInDremioInfo, csvFile, s3IcebergTablePathResolver, dataSetSchema, tableSchemaVO);
          return numberOfRecordsUpdated;
        }
        finally {
          //after all updates convert iceberg to parquet
          bigDataDatasetService.convertIcebergToParquetTable(importFileInDremioInfo.getDatasetId(), preparationCode, importFileInDremioInfo.getDataflowId(), providerId, tableSchemaVO, dataSetSchema.getIdDataSetSchema().toString(), null);
          datasetTableEntry.setIsIcebergTableCreated(false);
          datasetTableService.saveOrUpdateDatasetTableEntry(datasetTableEntry);
        }
      }
      //TODO FOR CODE TO HANDLE READ ONLY DIFFERENT FOR PREPARATIONS END

      importFileInDremioInfo.setHasCorrectHeaders(false);

      if (convertParquetWithCustomWay) {
        csvFilesWithAddedColumns = modifyAndSplitCsvFile(csvFile, dataSetSchema, importFileInDremioInfo, maxCsvLinesPerFile, datasetType);
      } else {
        if (spatialDataHandling.geoJsonHeadersAreNotEmpty(tableSchemaVO)) {
          csvFilesWithAddedColumns = modifyAndSplitCsvFile(csvFile, dataSetSchema, importFileInDremioInfo, spatialDataBatchSize, datasetType);
        } else {
          csvFilesWithAddedColumns = modifyCsvFile(csvFile, dataSetSchema, importFileInDremioInfo, datasetType);
        }
      }

      if (importFileInDremioInfo.getHasCorrectHeaders()) {
        importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS.getValue(null));
        return 0L;
      }

      if (csvFilesWithAddedColumns == null) {
        importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY.getValue(null));
        return 0L;
      }

      numberOfRecordsToBeInserted = csvFilesWithAddedColumns.stream().mapToLong(FileWithRecordNum::getNumberOfRecords).sum();

      if (!DatasetTypeEnum.DESIGN.equals(datasetType) && Boolean.TRUE.equals(tableSchemaVO.getFixedNumber())) {
        DesignDataset designDataset = datasetMetabaseService.getDesignDatasetByDataflowIdAndDatasetSchemaId(importFileInDremioInfo.getDataflowId(), String.valueOf(dataSetSchema.getIdDataSetSchema()));
        ImportFileInDremioInfo designImportInfo = new ImportFileInDremioInfo(importFileInDremioInfo.getJobId(), importFileInDremioInfo.getDataflowId(), 0L, designDataset.getId());
        S3PathResolver s3DesignTablePathResolver = constructS3PathResolver(designImportInfo, tableSchemaName, tableSchemaName, S3_TABLE_NAME_FOLDER_PATH);
        //path in dremio for the folder in current that represents the table of the design dataset
        String designTableQueryPath = getImportQueryPathForFolder(designImportInfo, tableSchemaName, tableSchemaName, LiteralConstants.S3_TABLE_AS_FOLDER_QUERY_PATH);
        //remove data for table
        TableSchema tableSchema = tableSchemaMapper.classToEntity(tableSchemaVO);
        deleteTableDataBeforeImport(importFileInDremioInfo, String.valueOf(dataSetSchema.getIdDataSetSchema()), tableSchema, datasetType, true, dataSetMetabaseVO);
        if (!canImportForFixedNumberOfRecords(importFileInDremioInfo, numberOfRecordsToBeInserted, designTableQueryPath, s3DesignTablePathResolver)) {
          if (importFileInDremioInfo.getReplaceData()) {
            //restore old data from design dataset
            bigDataDatasetService.createPrefilledTables(designDataset.getId(), String.valueOf(dataSetSchema.getIdDataSetSchema()), importFileInDremioInfo.getDatasetId(), importFileInDremioInfo.getProviderId(), String.valueOf(tableSchemaVO.getIdTableSchema()));
          }
          return 0L;
        }
      }

      boolean needToDemoteTable = true;
      if (datasetType.equals(DatasetTypeEnum.DESIGN)) {
        createEmptyTables.deleteTableIfEmpty(tableSchemaName, s3TablePathResolver);
      }


      for (FileWithRecordNum entry : csvFilesWithAddedColumns) {
        File csvFileWithAddedColumns = entry.getFile();
        String csvFileName = csvFileWithAddedColumns.getName().replace(CSV_EXTENSION, "");

        //path in s3 for the stored csv file
        String s3PathForModifiedCsv = getImportPathForCsv(importFileInDremioInfo, csvFileWithAddedColumns.getName(), tableSchemaName);
        String dremioPathForCsvFile;
        if (isPreparationDataset){
          dremioPathForCsvFile = getImportQueryPathForFolder(importFileInDremioInfo, csvFileWithAddedColumns.getName(), tableSchemaName, LiteralConstants.S3_PREPARATION_IMPORT_CSV_FILE_QUERY_PATH);

        }else {
          //path in dremio for the stored csv file
          dremioPathForCsvFile = getImportQueryPathForFolder(importFileInDremioInfo, csvFileWithAddedColumns.getName(), tableSchemaName, LiteralConstants.S3_IMPORT_CSV_FILE_QUERY_PATH);
        }
        //path in dremio for the folder that contains the created parquet file
        String parquetInnerFolderPath = dremioPathForParquetFolder + ".\"" + csvFileName + "\"";

        //upload csv file
        uploadCsvFileAndPromoteIt(s3ImportPathResolver, tableSchemaName, s3PathForModifiedCsv, csvFileWithAddedColumns.getPath(), csvFileWithAddedColumns.getName(), dremioPathForCsvFile);

        if (needToDemoteTable) {
          String tableNameFolderPath = S3_TABLE_NAME_FOLDER_PATH;
          if (isPreparationDataset){tableNameFolderPath=S3_PREPARATION_TABLE_NAME_FOLDER_PATH;}
          //demote table folder
          if (s3Helper.checkFolderExist(s3TablePathResolver, tableNameFolderPath)) {
            dremioHelperService.demoteFolderOrFile(s3TablePathResolver, tableSchemaName);
            needToDemoteTable = false;
          }
        }

        //create parquet file
        if (convertParquetWithCustomWay) {
          LOG.info("For import job {} the conversion of the csv to parquet will use the custom implementation", importFileInDremioInfo);
          String parquetFilePathInReportNet = csvFileWithAddedColumns.getPath().replace(CSV_EXTENSION, PARQUET_EXTENSION);
          convertCsvToParquetCustom(csvFileWithAddedColumns, parquetFilePathInReportNet, importFileInDremioInfo);
          //upload parquet file
          String parquetFileName = csvFileName + "/" + DEFAULT_PARQUET_NAME;
          String importPathForParquet = getImportS3PathForParquet(importFileInDremioInfo, parquetFileName, tableSchemaName);
          s3Helper.uploadFileToBucket(importPathForParquet, parquetFilePathInReportNet);
        } else {
          LOG.info("For import job {} " +
                  "the conversion of the csv to parquet will use a dremio query", importFileInDremioInfo);
          String createTableQuery = getTableQuery(importFileInDremioInfo, parquetInnerFolderPath, dremioPathForCsvFile, csvFile.getName(), dataSetSchema);
          String processId = dremioHelperService.executeSqlStatement(createTableQuery);
          dremioHelperService.checkIfDremioProcessFinishedSuccessfully(createTableQuery, processId, null);
        }
      }
      //refresh the metadata
      dremioHelperService.refreshTableMetadataAndPromote(importFileInDremioInfo.getJobId(), dremioPathForParquetFolder, s3TablePathResolver, tableSchemaName);

      if (importFileInDremioInfo.getUpdateReferenceFolder() && !isPreparationDataset) {
        LOG.info("For job {} the REFERENCE dataset files must be copied to reference folder", importFileInDremioInfo);
        handleReferenceDataset(importFileInDremioInfo, s3TablePathResolver);
      }
      LOG.info("For job {} the import for table {} has been completed", importFileInDremioInfo, tableSchemaName);
    }
    catch (DremioApiException dae){
      LOG.error("Error during import for job {} Error: {}", importFileInDremioInfo, dae.getMessage());
      importFileInDremioInfo.setErrorMessage(EEAErrorMessage.DREMIO_ENDPOINT_ERROR_RESPONSE);
      throw new Exception(EEAErrorMessage.DREMIO_ENDPOINT_ERROR_RESPONSE);
    }

    return numberOfRecordsToBeInserted;
  }

  private TableSchemaVO getTableSchemaVO(String csvFileName, DataSetSchema dataSetSchema, ImportFileInDremioInfo importFileInDremioInfo) throws EEAException {
    String tableSchemaId = importFileInDremioInfo.getTableSchemaId();
    if (StringUtils.isBlank(tableSchemaId)) {
      tableSchemaId = fileTreatmentHelper.getTableSchemaIdFromFileName(dataSetSchema, csvFileName, false);
    }
    String datasetSchemaId = String.valueOf(dataSetSchema.getIdDataSetSchema());
    return datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
  }

  private String getTableQuery(ImportFileInDremioInfo importFileInDremioInfo, String parquetInnerFolderPath, String dremioPathForCsvFile, String csvFileName, DataSetSchema dataSetSchema) throws EEAException {
    TableSchemaVO tableSchemaVO = getTableSchemaVO(csvFileName, dataSetSchema, importFileInDremioInfo);
    String createTableQuery;
    if (spatialDataHandling.geoJsonHeadersAreNotEmpty(tableSchemaVO)) {
      // Fixed template: the paths are passed as arguments, so a '%' in them is never read as a format instruction
      createTableQuery = String.format("CREATE TABLE %s AS SELECT %s FROM %s",
          parquetInnerFolderPath, spatialDataHandling.getHeaders(tableSchemaVO), dremioPathForCsvFile);
    } else {
      createTableQuery = "CREATE TABLE " + parquetInnerFolderPath + " AS SELECT * FROM " + dremioPathForCsvFile;
    }
    return createTableQuery;
  }

  private void handleReferenceDataset(ImportFileInDremioInfo importFileInDremioInfo, S3PathResolver s3TablePathResolver) throws Exception {
    String tableSchemaName = s3TablePathResolver.getTableName();
    //setting path with / at the end
    s3TablePathResolver.setPath(S3_TABLE_NAME_FOLDER_PATH_FOR_VALID_PREFIX);
    List<S3Object> tableNameFilenames = s3Helper.getFilenamesFromTableNames(s3TablePathResolver);
    //setting previous path
    s3TablePathResolver.setPath(S3_TABLE_NAME_FOLDER_PATH);
    AtomicInteger fileCounter = new AtomicInteger();

    //demote reference table folder
    S3PathResolver s3ReferenceTablePathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchemaName, tableSchemaName, S3_DATAFLOW_REFERENCE_FOLDER_PATH);
    if (s3Helper.checkFolderExist(s3ReferenceTablePathResolver, S3_DATAFLOW_REFERENCE_FOLDER_PATH)) {
      dremioHelperService.demoteFolderOrFile(s3ReferenceTablePathResolver, tableSchemaName);
      if (importFileInDremioInfo.getReplaceData()) {
        //remove folders that contain the previous parquet files because data will be replaced
        s3Helper.deleteFolder(s3ReferenceTablePathResolver, S3_DATAFLOW_REFERENCE_FOLDER_PATH);
      }
    }

    tableNameFilenames.forEach(file -> {
      String key = file.key();
      String filename = new File(key).getName();
      S3PathResolver s3ReferenceParquetPathResolver = constructS3PathResolver(importFileInDremioInfo, filename, tableSchemaName, S3_DATAFLOW_REFERENCE_PATH);
      s3ReferenceParquetPathResolver.setFilename(filename);
      s3ReferenceParquetPathResolver.setParquetFolder(key.split("/")[5]);
      try {
        String referenceParquetPath = s3Service.getS3Path(s3ReferenceParquetPathResolver);
        //copy file to reference folder
        s3Helper.copyFileToAnotherDestination(key, referenceParquetPath);

        //path in dremio for the reference folder that represents the table of the dataset
        String dremioPathForReferenceParquetFolder = getImportQueryPathForFolder(importFileInDremioInfo, tableSchemaName, tableSchemaName, LiteralConstants.S3_DATAFLOW_REFERENCE_QUERY_PATH);

        //refresh the metadata
        dremioHelperService.refreshTableMetadataAndPromote(importFileInDremioInfo.getJobId(), dremioPathForReferenceParquetFolder, s3ReferenceTablePathResolver, tableSchemaName);
        fileCounter.incrementAndGet();
      } catch (Exception e) {
        LOG.error("Error copying items to reference folder for import job {} ", importFileInDremioInfo, e);
      }
    });

    if (fileCounter.get() != tableNameFilenames.size()) {
      throw new Exception("Error copying items to reference folder for import job " + importFileInDremioInfo.getJobId());
    }
    LOG.info("For job {} the REFERENCE dataset files have been successfully copied to the reference folder", importFileInDremioInfo);

  }

  private String getImportS3PathForParquet(ImportFileInDremioInfo importFileInDremioInfo, String fileName, String tableSchemaName) throws Exception {
    S3PathResolver s3PathResolver = constructS3PathResolver(importFileInDremioInfo, fileName, tableSchemaName, S3_TABLE_NAME_PATH);
    String pathToS3ForImport = s3Service.getS3Path(s3PathResolver);
    if (StringUtils.isBlank(pathToS3ForImport)) {
      LOG.error("Could not resolve path to s3 for import for job {}", importFileInDremioInfo);
      throw new Exception("Could not resolve path to s3 for import");
    }
    return pathToS3ForImport;
  }

  private void uploadCsvFileAndPromoteIt(S3PathResolver s3PathResolver, String tableSchemaName, String s3PathForModifiedCsv, String csvFilePath, String csvFileName, String dremioPathForCsvFile) {
    //upload modified csv file to s3
    s3Helper.uploadFileToBucket(s3PathForModifiedCsv, csvFilePath);
    //set up temporary s3PathResolver fileName so that the csv file will be promoted
    s3PathResolver.setFilename(csvFileName);
    dremioHelperService.promoteFolderOrFile(s3PathResolver, csvFileName);
    //revert s3PathResolver fileName
    s3PathResolver.setFilename(tableSchemaName);
    //refresh the metadata for the csv table
    String refreshImportTableQuery = "ALTER TABLE " + dremioPathForCsvFile + " REFRESH METADATA";
    dremioHelperService.executeSqlStatement(refreshImportTableQuery);
  }

  @Override
  public void removeCsvFilesThatWillBeReplaced(S3PathResolver s3PathResolver, String tableSchemaName, String s3PathForCsvFolder, Long datasetId, DataSetMetabaseVO dataSetMetabaseVO) {
    List<ObjectIdentifier> csvFilesInS3 = s3Helper.listObjectsInBucket(s3PathForCsvFolder);
    for (ObjectIdentifier csvFileInS3 : csvFilesInS3) {
      if (s3ConvertService.containsPath(tableSchemaName, csvFileInS3.key(), dataSetMetabaseVO.getDatasetTypeEnum())) {
        String[] csvFileNameSplit = csvFileInS3.key().split("/");
        String csvFileName = csvFileNameSplit[csvFileNameSplit.length - 1];
        //set up temporary s3PathResolver fileName so that the csv file will be demoted
        s3PathResolver.setFilename(csvFileName);
        dremioHelperService.demoteFolderOrFile(s3PathResolver, csvFileName);
        //revert s3PathResolver fileName
        s3PathResolver.setFilename(tableSchemaName);
      }
    }
    if (s3Helper.checkFolderExist(s3PathResolver, S3_IMPORT_TABLE_NAME_FOLDER_PATH)) {
      s3Helper.deleteFolder(s3PathResolver, S3_IMPORT_TABLE_NAME_FOLDER_PATH);
    }
  }

  private List<FileWithRecordNum> modifyCsvFile(File csvFile, DataSetSchema dataSetSchema,
                                                ImportFileInDremioInfo importFileInDremioInfo, DatasetTypeEnum datasetType) throws Exception {
    LOG.info(MEASUREMENTS + " with job {} modifyCsvFile started", importFileInDremioInfo);
    char delimiterChar = !StringUtils.isBlank(importFileInDremioInfo.getDelimiter()) ?
        importFileInDremioInfo.getDelimiter().charAt(0) : defaultDelimiter;

    File csvFileWithAddedColumns = createNewFilePath(csvFile);
    List<FileWithRecordNum> modifiedCsvFiles = new ArrayList<>();
    long recordCounter = 0;

    String detectedCharset = detectEncoding(csvFile.getPath());
    if (detectedCharset != null && !hasZeroRows(csvFile.getPath())) {
      try (Reader reader = new InputStreamReader(new BOMInputStream(new FileInputStream(csvFile)), Charset.forName(detectedCharset));
           CSVParser csvParser = new CSVParser(reader, CSVFormat.DEFAULT.builder()
               .setHeader()
               .setSkipHeaderRecord(false)
               .setDelimiter(delimiterChar)
               .setIgnoreHeaderCase(true)
               .setIgnoreEmptyLines(false)
               .setTrim(true).build());
           CSVWriter csvWriter = new CSVWriter(new FileWriter(csvFileWithAddedColumns),
               CSVWriter.DEFAULT_SEPARATOR, CSVWriter.DEFAULT_QUOTE_CHARACTER,
               CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {

        CsvHeaderMapping typeMapping = getHeaderTypeMapping(csvFile, dataSetSchema, importFileInDremioInfo, csvParser);
        String tableSchemaId = importFileInDremioInfo.getTableSchemaId() != null ? importFileInDremioInfo.getTableSchemaId() : fileTreatmentHelper.getTableSchemaIdFromFileName(dataSetSchema, csvFile.getName(), false);
        String tableName = datasetSchemaService.getTableSchemaName(String.valueOf(dataSetSchema.getIdDataSetSchema()), tableSchemaId);

        importFileInDremioInfo.setHasCorrectHeaders(checkHeaders(importFileInDremioInfo, tableSchemaId, tableName, dataSetSchema, csvParser));
        if (importFileInDremioInfo.getHasCorrectHeaders()) {
          return null;
        }

        SpatialFieldInfo spatialFieldInfo = new SpatialFieldInfo();
        spatialFieldInfo.setTableName(tableName);
        TextFieldLengthInfo textFieldLengthInfo = new TextFieldLengthInfo();
        textFieldLengthInfo.setTableName(tableName);
        for (CSVRecord csvRecord : csvParser) {
          checkForEmptyValues(csvRecord, "Empty first line in CSV file {}. {}", csvFile, importFileInDremioInfo);
          recordCounter++;
          if (recordCounter == 1) {
            String[] headersArray = typeMapping.getExpectedHeaders().stream().map(FieldSchema::getHeaderName).toArray(String[]::new);
            csvWriter.writeNext(headersArray);
          }

          //compare with the number of headers
          if (csvRecord.size() > csvParser.getHeaderMap().size()) {
            importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_MISMATCH_OF_DATA.getValue(null));
          }

          List<String> row = generateRow(csvRecord, typeMapping.getExpectedHeaders(), typeMapping.getFieldNameAndTypeMap(), importFileInDremioInfo, datasetType, recordCounter, spatialFieldInfo, textFieldLengthInfo, tableName);
          String[] rowArray = row.toArray(new String[0]);
          csvWriter.writeNext(rowArray);
        }
        releaseFieldLimitWarningComponent.releaseFieldSizeNotification(spatialFieldInfo, importFileInDremioInfo.getDataflowId(), importFileInDremioInfo.getDatasetId());
        releaseFieldLimitWarningComponent.releaseMultilineTextCharLimitWarning(textFieldLengthInfo, importFileInDremioInfo.getDataflowId(), importFileInDremioInfo.getDatasetId());
        csvWriter.flush();
        modifiedCsvFiles.add(new FileWithRecordNum(csvFileWithAddedColumns, recordCounter));
      } catch (IOException | UncheckedIOException e) {
        handleCsvProcessingError(e, csvFile, importFileInDremioInfo);
      }
    }

    if (recordCounter == 0) {
      LOG.info("For job {} file {} contains only headers", importFileInDremioInfo, csvFile.getName());
      return null;
    }
    LOG.info(MEASUREMENTS + " with job {} modifyCsvFile finished", importFileInDremioInfo);
    return modifiedCsvFiles;
  }

  private static Boolean checkHeaders(ImportFileInDremioInfo importFileInDremioInfo, String tableSchemaId, String tableName, DataSetSchema dataSetSchema, CSVParser csvParser) {
    RecordSchema recordSchema = getRecordSchema(tableSchemaId, dataSetSchema);


    // Schema header list.
    List<String> schemaHeaders = recordSchema.getFieldSchema()
            .stream()
            .map(FieldSchema::getHeaderName)
            .collect(Collectors.toList());

    if (csvParser.getHeaderNames().size() != recordSchema.getFieldSchema().size()) {
      LOG.info("Wrong number of headers. For Job ID:{}, Dataset ID:{} and Table name:{}. Schema headers are:{}, csv headers are:{}.",importFileInDremioInfo.getJobId(), importFileInDremioInfo.getDatasetId(), tableName, schemaHeaders, csvParser.getHeaderNames());
      return true;
    }

    // Csv header list to lower case.
    List<String> csvHeaders = csvParser.getHeaderNames()
            .stream()
            .map(String::toLowerCase)
            .collect(Collectors.toList());

    for (FieldSchema fieldSchema : recordSchema.getFieldSchema()) {
      if (!csvHeaders.contains(fieldSchema.getHeaderName().toLowerCase())) {
        LOG.info("Mismatch with header:{}. For Job ID:{}, Dataset ID:{} and Table name:{}. Schema headers are:{}, csv headers are:{}.",fieldSchema.getHeaderName(), importFileInDremioInfo.getJobId(), importFileInDremioInfo.getDatasetId(), tableName, schemaHeaders, csvParser.getHeaderNames());
        return true;
      }
    }
    return false;
  }

  private static RecordSchema getRecordSchema(String tableSchemaId, DataSetSchema schema) {
    List<TableSchema> tablesSchema = schema.getTableSchemas();
    TableSchema recordSchemas = null;

    for (TableSchema tableSchema : tablesSchema) {
      if (tableSchema.getIdTableSchema().toString().equalsIgnoreCase(tableSchemaId)) {
        recordSchemas = tableSchema;
      }
    }
    RecordSchema recordSchema = null != recordSchemas ? recordSchemas.getRecordSchema() : null;
    return recordSchema;
  }

  /**
   * Detect the encoding of the provided file
   *
   * @param filePath The path of the file
   * @return The current file encoding
   *
   * @throws IOException ioException
   */
  private String detectEncoding(String filePath) throws IOException {
    return UniversalDetector.detectCharset(new File(filePath));
  }


  private List<FileWithRecordNum> modifyAndSplitCsvFile(File csvFile, DataSetSchema dataSetSchema,
                                                        ImportFileInDremioInfo importFileInDremioInfo, Integer batchSize, DatasetTypeEnum datasetType) throws Exception {
    LOG.info(MEASUREMENTS + " with job {} modifyAndSplitCsvFile started", importFileInDremioInfo);
    char delimiterChar = !StringUtils.isBlank(importFileInDremioInfo.getDelimiter()) ?
        importFileInDremioInfo.getDelimiter().charAt(0) : defaultDelimiter;

    List<FileWithRecordNum> modifiedCsvFiles = new ArrayList<>();
    long recordCounter = 0;
    boolean fileIsEmpty = true;

    CSVWriter csvWriter = null;
    File csvFileWithAddedColumns = null;

    String detectedCharset = detectEncoding(csvFile.getPath());
    if (detectedCharset != null && !hasZeroRows(csvFile.getPath())) {
      try (Reader reader = new InputStreamReader(new BOMInputStream(new FileInputStream(csvFile)), Charset.forName(detectedCharset));
           CSVParser csvParser = new CSVParser(reader, CSVFormat.DEFAULT.builder()
               .setHeader()
               .setSkipHeaderRecord(false)
               .setDelimiter(delimiterChar)
               .setIgnoreHeaderCase(true)
               .setIgnoreEmptyLines(false)
               .setTrim(true).build())) {

        CsvHeaderMapping typeMapping = getHeaderTypeMapping(csvFile, dataSetSchema, importFileInDremioInfo, csvParser);
        String tableSchemaId = importFileInDremioInfo.getTableSchemaId() != null ? importFileInDremioInfo.getTableSchemaId() : fileTreatmentHelper.getTableSchemaIdFromFileName(dataSetSchema, csvFile.getName(), false);
        String tableName = datasetSchemaService.getTableSchemaName(String.valueOf(dataSetSchema.getIdDataSetSchema()), tableSchemaId);

        importFileInDremioInfo.setHasCorrectHeaders(checkHeaders(importFileInDremioInfo, tableSchemaId, tableName, dataSetSchema, csvParser));
        if (importFileInDremioInfo.getHasCorrectHeaders()) {
          return null;
        }

        SpatialFieldInfo spatialFieldInfo = new SpatialFieldInfo();
        spatialFieldInfo.setTableName(tableName);
        TextFieldLengthInfo textFieldLengthInfo = new TextFieldLengthInfo();
        textFieldLengthInfo.setTableName(tableName);
        for (CSVRecord csvRecord : csvParser) {
          fileIsEmpty = false;
          checkForEmptyValues(csvRecord, "Empty first line in csv file {}. {}", csvFile, importFileInDremioInfo);

          if (recordCounter == 0) {
            csvFileWithAddedColumns = createNewFilePath(csvFile);
            csvWriter = new CSVWriter(new FileWriter(csvFileWithAddedColumns),
                CSVWriter.DEFAULT_SEPARATOR, CSVWriter.DEFAULT_QUOTE_CHARACTER,
                CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END);
            String[] headersArray = typeMapping.getExpectedHeaders().stream().map(FieldSchema::getHeaderName).toArray(String[]::new);
            csvWriter.writeNext(headersArray);
          }

          if (csvRecord.size() > csvParser.getHeaderMap().size()) {
            importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_MISMATCH_OF_DATA.getValue(null));
          }

          List<String> row = generateRow(csvRecord, typeMapping.getExpectedHeaders(), typeMapping.getFieldNameAndTypeMap(), importFileInDremioInfo, datasetType, recordCounter, spatialFieldInfo, textFieldLengthInfo, tableName);
          String[] rowArray = row.toArray(new String[0]);
          csvWriter.writeNext(rowArray);
          row.clear();
          row = null;
          rowArray = null;
          recordCounter++;

          if (recordCounter % 100 == 0) {
            System.gc();
          }

          if (recordCounter == batchSize) {
            csvWriter.flush();
            csvWriter.close();
            System.gc();
            modifiedCsvFiles.add(new FileWithRecordNum(csvFileWithAddedColumns, recordCounter));
            recordCounter = 0;
          }
        }

        releaseFieldLimitWarningComponent.releaseFieldSizeNotification(spatialFieldInfo, importFileInDremioInfo.getDataflowId(), importFileInDremioInfo.getDatasetId());
        releaseFieldLimitWarningComponent.releaseMultilineTextCharLimitWarning(textFieldLengthInfo, importFileInDremioInfo.getDataflowId(), importFileInDremioInfo.getDatasetId());

        if (fileIsEmpty) {
          LOG.info("For job {} file {} contains only headers", importFileInDremioInfo, csvFile.getName());
          return null;
        }
      } catch (IOException | UncheckedIOException e) {
        handleCsvProcessingError(e, csvFile, importFileInDremioInfo);
      } finally {
        if (recordCounter != 0) {
          if (csvWriter != null) {
            csvWriter.flush();
            csvWriter.close();
          }
          modifiedCsvFiles.add(new FileWithRecordNum(csvFileWithAddedColumns, recordCounter));

        }
        System.gc();
      }
    }

    LOG.info(MEASUREMENTS + " with job {} modifyCsvFile finished", importFileInDremioInfo);
    return modifiedCsvFiles;
  }

  private void checkForEmptyValues(CSVRecord csvRecord, String s, File csvFile, ImportFileInDremioInfo importFileInDremioInfo) throws InvalidFileException {
    if (csvRecord.values().length == 0) {
      LOG.error(s, csvFile.getPath(), importFileInDremioInfo);
      throw new InvalidFileException(InvalidFileException.ERROR_MESSAGE);
    }
  }

  private CsvHeaderMapping getHeaderTypeMapping(File csvFile, DataSetSchema dataSetSchema, ImportFileInDremioInfo importFileInDremioInfo, CSVParser csvParser) throws EEAException {
    List<String> csvHeaders = getCsvHeaders(csvParser);
    String tableSchemaId = importFileInDremioInfo.getTableSchemaId();
    if (StringUtils.isBlank(tableSchemaId)) {
      tableSchemaId = fileTreatmentHelper.getTableSchemaIdFromFileName(dataSetSchema, csvFile.getName(), false);
    }
    List<FieldSchema> expectedHeaders = checkIfCSVHeadersAreCorrect(csvHeaders, dataSetSchema, importFileInDremioInfo, csvFile.getName(), tableSchemaId);
    Map<String, DataType> fieldNameAndTypeMap = getFieldNameAndTypeMap(tableSchemaId, dataSetSchema);
    return new CsvHeaderMapping(expectedHeaders, fieldNameAndTypeMap);
  }

  private List<String> getCsvHeaders(CSVParser csvParser) {
    List<String> csvHeaders = new ArrayList<>();
    csvHeaders.add(LiteralConstants.PARQUET_RECORD_ID_COLUMN_HEADER);
    csvHeaders.addAll(csvParser.getHeaderMap().keySet());
    csvHeaders.add(LiteralConstants.PARQUET_PROVIDER_CODE_COLUMN_HEADER);
    return csvHeaders;
  }

  private void handleCsvProcessingError(Exception e, File csvFile, ImportFileInDremioInfo importFileInDremioInfo) throws Exception {
    if (e.getClass().equals(UncheckedIOException.class) && e.getMessage().contains("invalid char between encapsulated token and delimiter")) {
      Integer lineNumber = extractCsvErrorLineNumber(e.getMessage());
      if (lineNumber != -1) {
        jobControllerZuul.updateJobInfo(importFileInDremioInfo.getJobId(), JobInfoEnum.ERROR_CSV_MULTIPLE_QUOTES_WITH_LINE_NUM, lineNumber);
      } else {
        jobControllerZuul.updateJobInfo(importFileInDremioInfo.getJobId(), JobInfoEnum.ERROR_CSV_MULTIPLE_QUOTES, null);
      }
    } else if (e.getClass().equals(MalformedInputException.class)) {
      jobControllerZuul.updateJobInfo(importFileInDremioInfo.getJobId(), JobInfoEnum.ERROR_CSV_ILLEGAL_CHARACTERS, null);
    }
    LOG.error("Could not read CSV file {}. {}", csvFile.getPath(), importFileInDremioInfo);
    throw new Exception("Could not read CSV file " + csvFile.getPath(), e);
  }

  private void closeResources(BufferedWriter writer, CSVPrinter csvPrinter) throws IOException {
    if (csvPrinter != null) {
      csvPrinter.flush();
      csvPrinter.close();
    }
    if (writer != null) {
      writer.close();
    }
  }

  private File createNewFilePath(File csvFile) {
    String randomStrForNewFolderSuffix = UUID.randomUUID().toString();
    String modifiedFilePath = csvFile.getPath().replace(".csv", "") + String.format(MODIFIED_CSV_SUFFIX, randomStrForNewFolderSuffix);
    return new File(modifiedFilePath);
  }

  private List<String> generateRow(CSVRecord csvRecord, List<FieldSchema> expectedHeaders, Map<String, DataType> fieldNameAndTypeMap,
                                   ImportFileInDremioInfo importFileInDremioInfo, DatasetTypeEnum datasetType, long lineNumber, SpatialFieldInfo spatialFieldInfo, TextFieldLengthInfo textFieldLengthInfo, String tableName) {
    List<String> row = new ArrayList<>();
    String recordIdValue = UUID.randomUUID().toString();

    for (FieldSchema expectedHeader : expectedHeaders) {
      String expectedHeaderName = expectedHeader.getHeaderName();
      DataType fieldType = fieldNameAndTypeMap.get(expectedHeaderName);
      if (!DatasetTypeEnum.DESIGN.equals(datasetType) && BooleanUtils.isTrue(expectedHeader.getReadOnly())
          && !BooleanUtils.isTrue(importFileInDremioInfo.getReplaceData())) {
        //if replace data is not selected and the field is read only, no value should be inserted
        row.add("");
      }
      else if (fieldType == DataType.ATTACHMENT) {
        //if the field is attachment handle it if import is etl
        if (!importFileInDremioInfo.getIsEtlImport()
            || importFileInDremioInfo.getAttachmentsExistPerTableName() == null
            || importFileInDremioInfo.getAttachmentsExistPerTableName().isEmpty()
            || importFileInDremioInfo.getAttachmentsExistPerTableName().get(tableName.toLowerCase()) == null
            || importFileInDremioInfo.getAttachmentsExistPerTableName().get(tableName.toLowerCase()) == false) {
          row.add("");
        }
        else {
          row.add(addRecordAttachmentAndValue(importFileInDremioInfo, tableName, expectedHeaderName, csvRecord, recordIdValue));
        }

      }
      else if (fieldType == DataType.TEXTAREA) {
        // Resolve the value safely for normal header and then BOM header.
        String value = null;
        if (csvRecord.isMapped(expectedHeaderName)) {
          value = csvRecord.get(expectedHeaderName);
        }
        else {
          String headerWithBom = "\uFEFF" + expectedHeaderName;
          if (csvRecord.isMapped(headerWithBom)) {
            value = csvRecord.get(headerWithBom);
          }
        }

        if (value != null && value.length() > fieldMaxLength) {
          // Record warning info.
          if (textFieldLengthInfo.getFieldName() == null) {
            textFieldLengthInfo.setFieldName(expectedHeaderName);
          }

          List<Long> rl = textFieldLengthInfo.getRecordLines();
          if (rl == null) {
            rl = new ArrayList<>();
          }

          rl.add(lineNumber);
          textFieldLengthInfo.setRecordLines(rl);
          row.add("");
        }
        else {
          row.add(value != null ? value : "");
        }
      }
      else if (expectedHeaderName.equals(LiteralConstants.PARQUET_RECORD_ID_COLUMN_HEADER)) {
        row.add(recordIdValue);
      }
      else if (expectedHeaderName.equals(LiteralConstants.PARQUET_PROVIDER_CODE_COLUMN_HEADER)) {
        row.add(importFileInDremioInfo.getDataProviderCode() != null ? importFileInDremioInfo.getDataProviderCode() : "");
      }
      else if (csvRecord.isMapped(expectedHeaderName)) {

        if (spatialDataHandling.getGeoJsonEnums().contains(fieldType)) {
          String hexGeoJsonValue = "";
          try {
            hexGeoJsonValue = spatialDataHandling.convertToHexWithSRidCheck(
                    csvRecord.get(expectedHeaderName),
                    lineNumber,
                    spatialFieldInfo,
                    expectedHeaderName);
          }
          catch (SRIDConversionException e) {
            LOG.error("SRid failed to be converted during the conversion of GeoJson to hex at line {}", lineNumber);
            importFileInDremioInfo.addDistinctWarningMessage(JobInfoEnum.WARNING_SRID_FAILED_TO_BE_CONVERTED.getValue(null));
          }
          catch (IOException | ParseException e ) {
            LOG.error("SpatialDataHandlingImpl.convertToHEX() Invalid GeoJson!! Tried to convert the geoJson , to HEX but failed at line {}, with message: {}", lineNumber, e.getMessage());
            importFileInDremioInfo.addDistinctWarningMessage(JobInfoEnum.WARNING_GEOSPATIAL_DATA_FAILED_TO_BE_CONVERTED.getValue(null));
          }
          row.add(hexGeoJsonValue);
        }
        else {
          row.add(csvRecord.get(expectedHeaderName));
        }
      }
      else {
        String headerWithBom = "\uFEFF" + expectedHeaderName;
        if (csvRecord.isMapped(headerWithBom)) {
          String hexGeoJsonValue = "";
          try {
            if (spatialDataHandling.getGeoJsonEnums().contains(fieldType)) {
              hexGeoJsonValue = spatialDataHandling.convertToHexWithSRidCheck(
                      csvRecord.get(headerWithBom),
                      lineNumber,
                      spatialFieldInfo,
                      expectedHeaderName);
            }
            else {
              hexGeoJsonValue = csvRecord.get(headerWithBom);
            }
          }
          catch (SRIDConversionException e) {
            LOG.error("SRid failed to be converted during the conversion of GeoJson to hex at line {}", lineNumber);
            importFileInDremioInfo.addDistinctWarningMessage(JobInfoEnum.WARNING_SRID_FAILED_TO_BE_CONVERTED.getValue(null));
          }
          catch (IOException | ParseException e ) {
            LOG.error("SpatialDataHandlingImpl.convertToHEX() Invalid GeoJson!! Tried to convert the geoJson , to HEX but failed at line {}, with message: {}", lineNumber, e.getMessage());
            importFileInDremioInfo.addDistinctWarningMessage(JobInfoEnum.WARNING_GEOSPATIAL_DATA_FAILED_TO_BE_CONVERTED.getValue(null));
          }
          row.add(hexGeoJsonValue);
        }
        else {
          row.add("");
        }
      }
    }

    return row;
  }

  private String addRecordAttachmentAndValue(ImportFileInDremioInfo importFileInDremioInfo, String tableName, String expectedHeaderName, CSVRecord csvRecord, String recordIdValue){
    String valueToBeAdded = "";
    String attachmentFileName = csvRecord.get(expectedHeaderName);
    if(StringUtils.isBlank(attachmentFileName)){
      return valueToBeAdded;
    }
    //search for attachment with name csvRecord.get(expectedHeaderName);
    File attachmentsTableFolder = new File(importFileInDremioInfo.getEtlImportFolderPath(), ETL_IMPORT_ATTACHMENTS_FOLDER + "/" + tableName);
    File attachment = new File(attachmentsTableFolder, attachmentFileName);
    if(attachment.exists() && attachment.isFile()){
      //found attachment, get naming convention and add it in s3. DO NOT REMOVE attachment because attachment might be added to another record as well
      String attachmentFileNameInS3 = expectedHeaderName + "_" + recordIdValue + "." + FilenameUtils.getExtension(attachment.getName());
      S3PathResolver s3AttachmentsPathResolver = new S3PathResolver(importFileInDremioInfo.getDataflowId(), importFileInDremioInfo.getProviderId(), importFileInDremioInfo.getDatasetId(),
              tableName, attachmentFileNameInS3, S3_ATTACHMENTS_PATH);
      String attachmentPathInS3 = s3Service.getS3Path(s3AttachmentsPathResolver);
      s3Helper.uploadFileToBucket(attachmentPathInS3, attachment.getAbsolutePath());
      valueToBeAdded = attachmentFileName;
    }

    return valueToBeAdded;
  }

  static String escapeSqlValue(String value) {
    return value == null ? "" : value.replace("'", "''");
  }


  private S3PathResolver constructS3PathResolver(ImportFileInDremioInfo importFileInDremioInfo, String fileName, String tableSchemaName, String path) {
    long providerId = importFileInDremioInfo.getProviderId() != null ? importFileInDremioInfo.getProviderId() : 0L;
    S3PathResolver s3PathResolver = new S3PathResolver(importFileInDremioInfo.getDataflowId(), providerId, importFileInDremioInfo.getDatasetId(), tableSchemaName, fileName, path);
    s3PathResolver.setPreparationCode(importFileInDremioInfo.getPreparationCode());
    return s3PathResolver;
  }

  private String getImportPathForCsv(ImportFileInDremioInfo importFileInDremioInfo, String fileName, String tableSchemaName) throws Exception {
    String s3ImportFilePath = S3_IMPORT_FILE_PATH;

    if (StringUtils.isNotBlank(importFileInDremioInfo.getPreparationCode())){
      s3ImportFilePath = S3_PREPARATION_IMPORT_FILE_PATH;
    }

    S3PathResolver s3PathResolver = constructS3PathResolver(importFileInDremioInfo, fileName, tableSchemaName, s3ImportFilePath);
    s3PathResolver.setPreparationCode(importFileInDremioInfo.getPreparationCode());

    String pathToS3ForImport;
    pathToS3ForImport = s3Service.getS3Path(s3PathResolver);
    if (StringUtils.isBlank(pathToS3ForImport)) {
      LOG.error("Could not resolve path to s3 for import {}", importFileInDremioInfo);
      throw new Exception("Could not resolve path to s3 for import");
    }
    return pathToS3ForImport;
  }

  private String getImportQueryPathForFolder(ImportFileInDremioInfo importFileInDremioInfo, String fileName, String tableSchemaName, String pathConstant) throws Exception {
    S3PathResolver s3PathResolver = constructS3PathResolver(importFileInDremioInfo, fileName, tableSchemaName, pathConstant);
    s3PathResolver.setPreparationCode(importFileInDremioInfo.getPreparationCode());
    String pathToS3ForImport;
    if (pathConstant.equals(LiteralConstants.S3_TABLE_NAME_QUERY_PATH) || pathConstant.equals(LiteralConstants.S3_IMPORT_CSV_FILE_QUERY_PATH)
    || pathConstant.equals((LiteralConstants.S3_PREPARATION_IMPORT_CSV_FILE_QUERY_PATH))) {
      pathToS3ForImport = s3Service.getS3Path(s3PathResolver);
    } else {
      pathToS3ForImport = s3Service.getTableAsFolderQueryPath(s3PathResolver, pathConstant);
    }
    if (StringUtils.isBlank(pathToS3ForImport)) {
      LOG.error("Could not resolve path to s3 for import for job {}", importFileInDremioInfo);
      throw new Exception("Could not resolve path to s3 for import");
    }
    return pathToS3ForImport;
  }

  private void convertCsvToParquetCustom(File csvFile, String parquetFilePath, ImportFileInDremioInfo importFileInDremioInfo) throws Exception {

    LOG.info("For job {} converting csv file {} to parquet file {}", importFileInDremioInfo, csvFile.getPath(), parquetFilePath);
    char delimiterChar = LiteralConstants.COMMA.charAt(0);

    // Check that the parquet file exists, if so delete it
    java.nio.file.Path path = Paths.get(parquetFilePath);
    if (Files.exists(path)) {
      try {
        Files.delete(path);
      } catch (IOException e) {
        LOG.error("Could not delete folder for file {}. {}", parquetFilePath, importFileInDremioInfo);
        throw new Exception("Could not delete folder for file " + parquetFilePath);
      }
    }

    List<String> csvHeaders;
    List<List<String>> data = new ArrayList<>();
    //Reading csv file
    try (
        Reader reader = Files.newBufferedReader(Paths.get(csvFile.getPath()));
        CSVParser csvParser = new CSVParser(reader, CSVFormat.DEFAULT.builder()
            .setHeader()
            .setSkipHeaderRecord(false)
            .setDelimiter(delimiterChar)
            .setIgnoreHeaderCase(true)
            .setTrim(true).build())) {
      csvHeaders = new ArrayList<>(csvParser.getHeaderMap().keySet());

      for (CSVRecord csvRecord : csvParser) {
        checkForEmptyValues(csvRecord, "Empty first line in csv file {}. {}", csvFile, importFileInDremioInfo);
        List<String> row = new ArrayList<>();
        for (String csvHeader : csvHeaders) {
          row.add(csvRecord.get(csvHeader));
        }
        data.add(row);
      }
    } catch (IOException e) {
      LOG.error("Could not read csv file {}. {}", csvFile.getPath(), importFileInDremioInfo);
      throw new Exception("Could not read csv file " + csvFile.getPath());
    }
    //Defining schema
    List<Schema.Field> fields = new ArrayList<>();
    for (String csvHeader : csvHeaders) {
      fields.add(new Schema.Field(csvHeader, Schema.create(Schema.Type.STRING), null, null));
    }
    Schema schema = Schema.createRecord("Data", null, null, false, fields);

    // Write all data to a single Parquet file
    try (ParquetWriter<GenericRecord> writer = AvroParquetWriter
        .<GenericRecord>builder(new Path(parquetFilePath))
        .withSchema(schema)
        .withCompressionCodec(CompressionCodecName.SNAPPY)
        .withPageSize(4 * 1024)
        .withRowGroupSize(16 * 1024L)
        .build()) {
      for (List<String> row : data) {
        GenericRecord record = new GenericData.Record(schema);
        for (int i = 0; i < csvHeaders.size(); i++) {
          record.put(csvHeaders.get(i), row.get(i));
        }
        writer.write(record);
      }
    } catch (IOException e) {
      LOG.error("Could not write in parquet file {}. {}", parquetFilePath, importFileInDremioInfo);
      throw new Exception("Could not write in parquet file " + parquetFilePath);
    }
    LOG.info("Finished writing to Parquet file: {}. {}", parquetFilePath, importFileInDremioInfo);
  }

  private List<FieldSchema> checkIfCSVHeadersAreCorrect(List<String> csvHeaders, DataSetSchema dataSetSchema, ImportFileInDremioInfo importFileInDremioInfo, String csvFileName, String tableSchemaId) throws EEAException {
    boolean atLeastOneFieldSchema = false;

    for (String csvHeader : csvHeaders) {
      if (csvHeader.startsWith("\uFEFF")) {
        //remove BOM
        csvHeader = csvHeader.replace("\uFEFF", "");
      }
      if (tableSchemaId != null) {
        final FieldSchema fieldSchema = fileCommonUtils.findIdFieldSchema(csvHeader, tableSchemaId, dataSetSchema);
        if (fieldSchema != null) {
          atLeastOneFieldSchema = true;
          break;
        }
      }
    }

    List<FieldSchema> expectedFields = getExpectedFields(tableSchemaId, dataSetSchema, csvFileName);

    if (!atLeastOneFieldSchema) {
      List<String> expectedHeaders = expectedFields.stream().map(FieldSchema::getHeaderName).collect(Collectors.toList());
      LOG.error("Error parsing CSV file. No headers matching FieldSchemas: {}. expectedHeaders={}, actualHeaders={}",
          importFileInDremioInfo, expectedHeaders, csvHeaders);
      importFileInDremioInfo.setErrorMessage(EEAErrorMessage.ERROR_FILE_NO_HEADERS_MATCHING);
      throw new EEAException(EEAErrorMessage.ERROR_FILE_NO_HEADERS_MATCHING);
    }

    return expectedFields;
  }

  /**
   * Gets the fields.
   *
   * @param tableSchemaId the table schema id
   * @param dataSetSchema the data set schema
   * @param fileName      the fileName
   * @return the fields
   */
  private List<FieldSchema> getExpectedFields(String tableSchemaId, DataSetSchema dataSetSchema, String fileName) throws EEAException {
    if (StringUtils.isBlank(tableSchemaId)) {
      tableSchemaId = fileTreatmentHelper.getTableSchemaIdFromFileName(dataSetSchema, fileName, false);
    }
    List<FieldSchema> fields = new ArrayList<>();
    FieldSchema recordIdField = new FieldSchema();
    recordIdField.setHeaderName(PARQUET_RECORD_ID_COLUMN_HEADER);
    recordIdField.setReadOnly(false);
    FieldSchema providerCodeField = new FieldSchema();
    providerCodeField.setHeaderName(PARQUET_PROVIDER_CODE_COLUMN_HEADER);
    providerCodeField.setReadOnly(false);
    fields.add(recordIdField);
    fields.add(providerCodeField);

    if (null != tableSchemaId) {
      for (TableSchema tableSchema : dataSetSchema.getTableSchemas()) {
        if (tableSchemaId.equals(tableSchema.getIdTableSchema().toString())) {
          for (FieldSchema fieldSchema : tableSchema.getRecordSchema().getFieldSchema()) {
            fields.add(fieldSchema);
          }
          break;
        }
      }
    }

    return fields;
  }

  private Map<String, DataType> getFieldNameAndTypeMap(String tableSchemaId, DataSetSchema dataSetSchema) {
    Map<String, DataType> fieldNameAndType = new HashMap<>();
    fieldNameAndType.put(PARQUET_RECORD_ID_COLUMN_HEADER, DataType.TEXT);
    fieldNameAndType.put(PARQUET_PROVIDER_CODE_COLUMN_HEADER, DataType.TEXT);
    for (TableSchema tableSchema : dataSetSchema.getTableSchemas()) {
      if (tableSchemaId.equals(tableSchema.getIdTableSchema().toString())) {
        for (FieldSchema fieldSchema : tableSchema.getRecordSchema().getFieldSchema()) {
          fieldNameAndType.put(fieldSchema.getHeaderName(), fieldSchema.getType());
        }
        break;
      }
    }
    return fieldNameAndType;
  }

  @Override
  public FileTreatmentHelper getFileTreatmentHelper() {
    return this.fileTreatmentHelper;
  }

  private static Integer extractCsvErrorLineNumber(String errorMessage) {
    Pattern pattern = Pattern.compile("\\(line (\\d+)\\)");
    Matcher matcher = pattern.matcher(errorMessage);

    if (matcher.find()) {
      return Integer.parseInt(matcher.group(1));
    } else {
      return -1;
    }
  }

  private Boolean canImportForFixedNumberOfRecords(ImportFileInDremioInfo importFileInDremioInfo, Long numberOfRecordsToBeInserted, String designTableQueryPath, S3PathResolver s3DesignPathResolver){
    Long numberOfExistingRecords = 0L;
    if (s3Helper.checkFolderExist(s3DesignPathResolver, S3_TABLE_NAME_FOLDER_PATH) && dremioHelperService.checkFolderPromoted(s3DesignPathResolver, s3DesignPathResolver.getTableName())) {
      String recordsCountQuery = "SELECT COUNT (record_id) FROM " + designTableQueryPath;
      numberOfExistingRecords = dremioJdbcTemplate.queryForObject(recordsCountQuery, Long.class);
    }

    if(importFileInDremioInfo.getReplaceData() == false){
      importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_FIXED_NUM_WITHOUT_REPLACE_DATA.getValue(null));
      return false;
    }
    if(numberOfExistingRecords != numberOfRecordsToBeInserted){
      importFileInDremioInfo.getWarningMessages().add(JobInfoEnum.WARNING_SOME_IMPORT_FAILED_WRONG_NUM_OF_RECORDS.getValue(null));
      LOG.info("For job {} for fixed number of records table, existing records are {} and records to be inserted are {}", importFileInDremioInfo, numberOfExistingRecords, numberOfRecordsToBeInserted);
      return false;
    }
    return true;
  }

  @Override
  public File exportParquetToCsvFile(String existingTableQueryPath, String exportTableQueryPath, String exportTableS3Path, String exportedFileName, String exportedFilePath, S3PathResolver s3ExportPathResolver) throws Exception {
    try {
      String createCsvQuery = "CREATE TABLE " + exportTableQueryPath + " STORE AS (type => 'text', fieldDelimiter => ',', lineDelimiter => '\r\n') " +
              " WITH SINGLE WRITER AS SELECT * FROM " + existingTableQueryPath;
      String processId = dremioHelperService.executeSqlStatement(createCsvQuery);
      dremioHelperService.checkIfDremioProcessFinishedSuccessfully(createCsvQuery, processId, null);

      File exportedFile = s3Helper.getFileFromS3(exportTableS3Path, exportedFileName, exportedFilePath, CSV_TYPE);
      return exportedFile;
    }
    finally {
      //remove newly created file from s3
      if(s3Helper.checkFolderExist(s3ExportPathResolver)){
        s3Helper.deleteFileFromS3(exportTableS3Path);
      }
    }
  }

  //returns the number of records of the csv
  private Long updatePrefilledDataBasedOnReadOnlyData(ImportFileInDremioInfo importFileInDremioInfo, File inputFile,
                                                      S3PathResolver s3IcebergTablePathResolver, DataSetSchema dataSetSchema, TableSchemaVO tableSchemaVO) throws Exception {

    String icebergTablePath = s3Service.getTableAsFolderQueryPath(s3IcebergTablePathResolver, S3_TABLE_AS_FOLDER_QUERY_PATH);
    //parse csv and for each record of the input csv
    //do an update query with read only fields in where statement
    //if columns are geometry execute the to_hex command
    char delimiterChar = !StringUtils.isBlank(importFileInDremioInfo.getDelimiter()) ?
            importFileInDremioInfo.getDelimiter().charAt(0) : defaultDelimiter;

    long recordCounter = 0;

    try (Reader reader = Files.newBufferedReader(Paths.get(inputFile.getPath()));
         CSVParser csvParser = new CSVParser(reader, CSVFormat.DEFAULT.builder()
                 .setHeader()
                 .setSkipHeaderRecord(false)
                 .setDelimiter(delimiterChar)
                 .setIgnoreHeaderCase(true)
                 .setIgnoreEmptyLines(false)
                 .setTrim(true).build())) {

      CsvHeaderMapping typeMapping = getHeaderTypeMapping(inputFile, dataSetSchema, importFileInDremioInfo, csvParser);
      for (CSVRecord csvRecord : csvParser) {
        checkForEmptyValues(csvRecord, "Empty first line in CSV file {}. {}", inputFile, importFileInDremioInfo);


        StringBuilder updateQueryBuilder = new StringBuilder().append("UPDATE ").append(icebergTablePath).append(" SET ");
        StringBuilder whereStatementBuilder = new StringBuilder().append(" WHERE ");

        for (FieldSchema field : typeMapping.getExpectedHeaders()) {
          String expectedHeaderName = field.getHeaderName();
          DataType fieldType = typeMapping.getFieldNameAndTypeMap().get(expectedHeaderName);
          if(BooleanUtils.isTrue(field.getReadOnly())){
            //construct where statement
            String value = csvRecord.get(expectedHeaderName);
            whereStatementBuilder.append(" " + UtilityClass.addQuotesToFieldNames(expectedHeaderName) + " = '" + value + "' AND");
          }
          else if (expectedHeaderName.equals(LiteralConstants.PARQUET_RECORD_ID_COLUMN_HEADER) || expectedHeaderName.equals(LiteralConstants.PARQUET_PROVIDER_CODE_COLUMN_HEADER) ||
                    fieldType == DataType.ATTACHMENT){
            //we will not update these values
            //todo for future handling when read only fields are allowed in etlImport
              continue;
          } else if (csvRecord.isMapped(expectedHeaderName)) {
            String value = csvRecord.get(expectedHeaderName);
            updateQueryBuilder.append(" " + UtilityClass.addQuotesToFieldNames(expectedHeaderName) + " = '" + value + "' ,");

          } else {
            String headerWithBom = "\uFEFF" + expectedHeaderName;
            String value = csvRecord.isMapped(headerWithBom) ? csvRecord.get(headerWithBom) : "";
            updateQueryBuilder.append(" " + UtilityClass.addQuotesToFieldNames(expectedHeaderName) + " = '" + value + "' ,");
          }
        }

        //remove last character if it is comma
        if(updateQueryBuilder.toString().endsWith(" ,")){
          updateQueryBuilder.deleteCharAt(updateQueryBuilder.length() - 1);
        }
        if(whereStatementBuilder.toString().endsWith("AND")) {
          // Find the last occurrence of "AND" and remove it
          int lastIndex = whereStatementBuilder.lastIndexOf("AND");
          whereStatementBuilder.delete(lastIndex, lastIndex + 3); // 3 is the length of "AND"
        }

        updateQueryBuilder.append(whereStatementBuilder);
        if (spatialDataHandling.geoJsonHeadersAreNotEmpty(tableSchemaVO)) {
          updateQueryBuilder = spatialDataHandling.fixQueryForUpdateSpatialData(updateQueryBuilder.toString(), true, tableSchemaVO, 0);
        }
        String processId = dremioHelperService.executeSqlStatement(updateQueryBuilder.toString());
        dremioHelperService.checkIfDremioProcessFinishedSuccessfully(updateQueryBuilder.toString(), processId, 2000L);
        recordCounter++;
      }
    } catch (IOException | UncheckedIOException e) {
      handleCsvProcessingError(e, inputFile, importFileInDremioInfo);
    }

    if (recordCounter == 0) {
      LOG.info("For job {} file {} contains only headers", importFileInDremioInfo, inputFile.getName());
    }
    return recordCounter;
  }

  @Override
  public void deleteAllDataBeforeImport (ImportFileInDremioInfo importFileInDremioInfo, String datasetSchemaId, DataSetMetabaseVO dataSetMetabaseVO) throws Exception {
    DatasetTypeEnum datasetType = datasetMetabaseService.getDatasetType(importFileInDremioInfo.getDatasetId());
    if(StringUtils.isNotBlank(importFileInDremioInfo.getTableSchemaId())){
      TableSchema tableSchema = datasetSchemaService.getTableSchema(importFileInDremioInfo.getTableSchemaId(), datasetSchemaId);
      deleteTableDataBeforeImport(importFileInDremioInfo, datasetSchemaId, tableSchema, datasetType, false, dataSetMetabaseVO);
    }
    else{
      List<TableSchemaIdNameVO> tableSchemaIdNameVOS = datasetSchemaService.getTableSchemasIds(importFileInDremioInfo.getDatasetId());
      for(TableSchemaIdNameVO tableInfo: tableSchemaIdNameVOS){
        TableSchema tableSchema = datasetSchemaService.getTableSchema(tableInfo.getIdTableSchema(), datasetSchemaId);
        deleteTableDataBeforeImport(importFileInDremioInfo, datasetSchemaId, tableSchema, datasetType, false, dataSetMetabaseVO);
      }
    }
  }

  private void deleteTableDataBeforeImport(ImportFileInDremioInfo importFileInDremioInfo, String datasetSchemaId, TableSchema tableSchema, DatasetTypeEnum datasetType, Boolean removeFixedNumberData, DataSetMetabaseVO dataSetMetabaseVO) throws Exception {
    boolean allReadOnlyFields = tableSchema.getRecordSchema().getFieldSchema().stream().allMatch(FieldSchema::getReadOnly);
    boolean isPreparationDataset =
            StringUtils.isNotBlank(importFileInDremioInfo.getPreparationCode());

    String importFilePath = isPreparationDataset
            ? S3_PREPARATION_IMPORT_FILE_PATH
            : S3_IMPORT_FILE_PATH;

    String tableFolderPath = isPreparationDataset
            ? S3_PREPARATION_TABLE_NAME_FOLDER_PATH
            : S3_TABLE_NAME_FOLDER_PATH;

    String importTableFolderPath = isPreparationDataset
            ? S3_PREPARATION_TABLE_NAME_FOLDER_PATH
            : S3_IMPORT_TABLE_NAME_FOLDER_PATH;
    if(!datasetType.equals(DatasetTypeEnum.DESIGN) && !datasetType.equals(DatasetTypeEnum.REFERENCE) && (allReadOnlyFields || (tableSchema.getFixedNumber() && !removeFixedNumberData))){
      //we shouldn't remove data from tables that have all of their fields read only or are fixed number of records
      return;
    }

    if(!datasetType.equals(DatasetTypeEnum.DESIGN) && !datasetType.equals(DatasetTypeEnum.REFERENCE) && Boolean.TRUE.equals(tableSchema.getReadOnly())){
      //we shouldn't remove data from tables that are not reference and are read only
      return;
    }

    S3PathResolver s3ImportPathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchema.getNameTableSchema(), tableSchema.getNameTableSchema(), importFilePath);
    S3PathResolver s3TablePathResolver = constructS3PathResolver(importFileInDremioInfo, tableSchema.getNameTableSchema(), tableSchema.getNameTableSchema(), tableFolderPath);
    //path in s3 for the folder that contains the stored csv files
    String s3PathForCsvFolder = s3Service.getTableAsFolderQueryPath(s3ImportPathResolver, importTableFolderPath);

    //remove tables and folders that contain the previous csv files because data will be replaced
    LOG.info("Removing csv files for job {}", importFileInDremioInfo);
    removeCsvFilesThatWillBeReplaced(s3ImportPathResolver, tableSchema.getNameTableSchema(), s3PathForCsvFolder, importFileInDremioInfo.getDatasetId(), dataSetMetabaseVO);

    boolean readOnlyFieldsExist = tableSchema.getRecordSchema().getFieldSchema().stream().anyMatch(FieldSchema::getReadOnly);
    if(!datasetType.equals(DatasetTypeEnum.DESIGN) && !datasetType.equals(DatasetTypeEnum.REFERENCE) && BooleanUtils.isTrue(tableSchema.getToPrefill()) && readOnlyFieldsExist){
      //restore prefilled data
      DesignDataset designDataset = datasetMetabaseService.getDesignDatasetByDataflowIdAndDatasetSchemaId(importFileInDremioInfo.getDataflowId(), datasetSchemaId);
      bigDataDatasetService.createPrefilledTables(designDataset.getId(), datasetSchemaId, importFileInDremioInfo.getDatasetId(), importFileInDremioInfo.getProviderId(), String.valueOf(tableSchema.getIdTableSchema()));
      return;
    }

    //delete attachments if they exist
    if (s3Helper.checkFolderExist(s3TablePathResolver, S3_ATTACHMENTS_TABLE_PATH)) {
      s3Helper.deleteFolder(s3TablePathResolver, S3_ATTACHMENTS_TABLE_PATH);
    }

    //demote table folder
    if (Boolean.TRUE.equals(importFileInDremioInfo.getReplaceData())) {

      LOG.info("Removing parquet files for job {}", importFileInDremioInfo);

      if (s3Helper.checkFolderExist(s3TablePathResolver, tableFolderPath)) {
        dremioHelperService.demoteFolderOrFile(
                s3TablePathResolver,
                tableSchema.getNameTableSchema()
        );

        s3Helper.deleteFolder(s3TablePathResolver, tableFolderPath);
      }
    }
  }

  @Override
  public void updateImportStatistics(String tableSchemaId, String numberOfRecordsToBeInserted, DataSetMetabase dataSetMetabase, String fileExtension){
    Statistics totalRecordsImportedStat = new Statistics();
    totalRecordsImportedStat.setDataset(dataSetMetabase);
    totalRecordsImportedStat.setIdTableSchema(tableSchemaId);
    totalRecordsImportedStat.setStatName(TOTAL_RECORDS_IMPORTED);
    totalRecordsImportedStat.setValue(numberOfRecordsToBeInserted);
    statisticsService.saveOrUpdateStatistics(totalRecordsImportedStat);

    Statistics lastImportDateStat = new Statistics();
    lastImportDateStat.setDataset(dataSetMetabase);
    lastImportDateStat.setIdTableSchema(tableSchemaId);
    lastImportDateStat.setStatName(LAST_IMPORT_DATE);
    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    dateFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
    lastImportDateStat.setValue(dateFormat.format(new Date()));
    statisticsService.saveOrUpdateStatistics(lastImportDateStat);

    Statistics lastImportFileExtensionStat = new Statistics();
    lastImportFileExtensionStat.setDataset(dataSetMetabase);
    lastImportFileExtensionStat.setIdTableSchema(tableSchemaId);
    lastImportFileExtensionStat.setStatName(LAST_IMPORT_FILE_EXTENSION);
    lastImportFileExtensionStat.setValue(fileExtension);
    statisticsService.saveOrUpdateStatistics(lastImportFileExtensionStat);
  }

  /**
   * Checks if the given file has 0 rows
   *
   * @param filePath The file path
   * @return True, if it has 0 rows
   */
  private boolean hasZeroRows(String filePath) {
    try (Stream<String> lines = Files.lines(Paths.get(filePath))) {  // Try-with-resources ensures closure
      return lines.noneMatch(line -> !line.trim().isEmpty()); // No non-empty lines
    } catch (Exception e) {
      return false; // Handle error gracefully
    }
  }
}
