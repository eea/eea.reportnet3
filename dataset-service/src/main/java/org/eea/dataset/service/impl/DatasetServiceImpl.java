package org.eea.dataset.service.impl;

import org.apache.commons.beanutils.BeanUtils;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.SpatialDataHandling;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.dataset.mapper.*;
import org.eea.dataset.persistence.data.domain.*;
import org.eea.dataset.persistence.data.repository.*;
import org.eea.dataset.persistence.data.repository.RecordValidationRepository.IDError;
import org.eea.dataset.persistence.data.sequence.FieldValueIdGenerator;
import org.eea.dataset.persistence.data.sequence.RecordValueIdGenerator;
import org.eea.dataset.persistence.data.util.SortField;
import org.eea.dataset.persistence.metabase.domain.*;
import org.eea.dataset.persistence.metabase.repository.*;
import org.eea.dataset.persistence.schemas.domain.DataSetSchema;
import org.eea.dataset.persistence.schemas.domain.FieldSchema;
import org.eea.dataset.persistence.schemas.domain.TableSchema;
import org.eea.dataset.persistence.schemas.domain.pkcatalogue.PkCatalogueSchema;
import org.eea.dataset.persistence.schemas.repository.PkCatalogueRepository;
import org.eea.dataset.persistence.schemas.repository.SchemasRepository;
import org.eea.dataset.service.*;
import org.eea.dataset.service.helper.FileTreatmentHelper;
import org.eea.dataset.service.helper.PostgresBulkImporter;
import org.eea.dataset.service.model.TruncateDataset;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataflow.IntegrationController.IntegrationControllerZuul;
import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobProcessController.JobProcessControllerZuul;
import org.eea.interfaces.controller.recordstore.ProcessController.ProcessControllerZuul;
import org.eea.interfaces.controller.recordstore.RecordStoreController.RecordStoreControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataflow.RepresentativeVO;
import org.eea.interfaces.vo.dataflow.enums.IntegrationOperationTypeEnum;
import org.eea.interfaces.vo.dataflow.enums.IntegrationToolTypeEnum;
import org.eea.interfaces.vo.dataflow.enums.TypeStatusEnum;
import org.eea.interfaces.vo.dataset.*;
import org.eea.interfaces.vo.dataset.enums.*;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.integration.IntegrationVO;
import org.eea.interfaces.vo.lock.LockVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.lock.enums.LockType;
import org.eea.interfaces.vo.metabase.ReleaseVO;
import org.eea.interfaces.vo.orchestrator.enums.JobInfoEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.recordstore.ConnectionDataVO;
import org.eea.interfaces.vo.recordstore.ProcessVO;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessTypeEnum;
import org.eea.interfaces.vo.validation.TaskVO;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.domain.NotificationVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.service.LockService;
import org.eea.multitenancy.DatasetId;
import org.eea.multitenancy.TenantResolver;
import org.eea.utils.LiteralConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;

import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import javax.transaction.Transactional;
import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;

import static org.eea.utils.LiteralConstants.*;

/**
 * The Class DatasetServiceImpl.
 */
@Import(org.eea.datalake.service.impl.S3ServiceImpl.class)
@Service("datasetService")
public class DatasetServiceImpl implements DatasetService {

  /**
   * The connection url.
   */
  @Value("${spring.datasource.url}")
  private String connectionUrl;

  /**
   * The connection username.
   */
  @Value("${spring.datasource.dataset.username}")
  private String connectionUsername;

  /**
   * The connection password.
   */
  @Value("${spring.datasource.dataset.password}")
  private String connectionPassword;

  /**
   * The connection driver.
   */
  @Value("${spring.datasource.driverClassName}")
  private String connectionDriver;

  /** The Constant LOG. */
  private static final Logger LOG = LoggerFactory.getLogger(DatasetServiceImpl.class);

  /** The Constant USER: {@value}. */
  private static final String USER = "root";

  /** The Constant HEADER_NAME: {@value}. */
  private static final String HEADER_NAME = "headerName";

  /** The Constant DATASET_ID: {@value}. */
  private static final String DATASET_ID = "dataset_%s";

  public static final String DATA_PROVIDER_CODE = "data_provider_code";

  /** The Constant NUMBER_ERROR_RETRIEVING_STATS. */
  private static final Integer NUMBER_ERROR_RETRIEVING_STATS = 100000;

  private int defaultFileExportProcessPriority = 20;

  /** The field max length. */
  @Value("${dataset.fieldMaxLength}")
  private int fieldMaxLength;

  /** The path public file. */
  @Value("${pathPublicFile}")
  private String pathPublicFile;

  /** The dataset repository. */
  @Autowired
  private DatasetRepository datasetRepository;

  /** The data set metabase repository. */
  @Autowired
  private DataSetMetabaseRepository dataSetMetabaseRepository;

  /** The partition data set metabase repository. */
  @Autowired
  private PartitionDataSetMetabaseRepository partitionDataSetMetabaseRepository;

  /** The design dataset repository. */
  @Autowired
  private DesignDatasetRepository designDatasetRepository;

  /** The reporting dataset repository. */
  @Autowired
  private ReportingDatasetRepository reportingDatasetRepository;

  /** The dataflow controller zull. */
  @Autowired
  private DataFlowControllerZuul dataflowControllerZuul;

  /** The table repository. */
  @Autowired
  private TableRepository tableRepository;

  /** The record repository. */
  @Autowired
  private RecordRepository recordRepository;

  /** The record validation repository. */
  @Autowired
  private RecordValidationRepository recordValidationRepository;

  /** The field repository. */
  @Autowired
  private FieldRepository fieldRepository;

  /** The field validation repository. */
  @Autowired
  private FieldValidationRepository fieldValidationRepository;

  /** The schemas repository. */
  @Autowired
  private SchemasRepository schemasRepository;

  /** The data set mapper. */
  @Autowired
  private DataSetMapper dataSetMapper;

  /** The record mapper. */
  @Autowired
  private RecordMapper recordMapper;

  /** The record value id generator. */
  @Autowired
  private RecordValueIdGenerator recordValueIdGenerator;

  /** The field value id generator. */
  @Autowired
  private FieldValueIdGenerator fieldValueIdGenerator;


  /** The record no validation mapper. */
  @Autowired
  private RecordNoValidationMapper recordNoValidationMapper;

  /** The field validation mapper. */
  @Autowired
  private FieldValidationMapper fieldValidationMapper;

  /** The record validation mapper. */
  @Autowired
  private RecordValidationMapper recordValidationMapper;

  /** The kafka sender utils. */
  @Autowired
  private KafkaSenderUtils kafkaSenderUtils;

  /** The dataset metabase service. */
  @Autowired
  private DatasetMetabaseService datasetMetabaseService;

  /** The representative controller zuul. */
  @Autowired
  private RepresentativeControllerZuul representativeControllerZuul;

  /** The field no validation mapper. */
  @Autowired
  private FieldNoValidationMapper fieldNoValidationMapper;

  /** The lock service. */
  @Autowired
  private LockService lockService;

  /** The integration controller. */
  @Autowired
  private IntegrationControllerZuul integrationController;

  /** The pa M service. */
  @Autowired
  private PaMService paMService;

  /** The attachment repository. */
  @Autowired
  private AttachmentRepository attachmentRepository;

  /** The data collection repository. */
  @Autowired
  private DataCollectionRepository dataCollectionRepository;

  /** The pk catalogue repository. */
  @Autowired
  private PkCatalogueRepository pkCatalogueRepository;

  /** The Test dataset repository. */
  @Autowired
  private TestDatasetRepository testDatasetRepository;


  /** The reference dataset repository. */
  @Autowired
  private ReferenceDatasetRepository referenceDatasetRepository;

  /** The record store controller. */
  @Autowired
  private RecordStoreControllerZuul recordStoreControllerZuul;

  /** The validation repository. */
  @Autowired
  private ValidationRepository validationRepository;

  /** The dataset snapshot service. */
  @Lazy
  @Autowired
  private DatasetSnapshotService datasetSnapshotService;

  /** The file treatment helper. */
  @Lazy
  @Autowired
  private FileTreatmentHelper fileTreatmentHelper;

  /** The process controller zuul */
  @Autowired
  private ProcessControllerZuul processControllerZuul;

  /** The job controller zuul */
  @Autowired
  private JobControllerZuul jobControllerZuul;

  /** The job process controller zuul */
  @Autowired
  private JobProcessControllerZuul jobProcessControllerZuul;

  @Autowired
  private TaskRepository taskRepository;

  @Autowired
  private TaskMapper taskMapper;

  @Autowired
  private S3Helper s3Helper;

  @Autowired
  private S3Service s3Service;

  @Autowired
  @Qualifier("dremioJdbcTemplate")
  JdbcTemplate dremioJdbcTemplate;

  @Autowired
  private StatisticsService statisticsService;

  /** The import path. */
  @Value("${importPath}")
  private String importPath;

  @PersistenceContext
  private EntityManager entityManager;

  /**
   * The default process priority
   */
  private int defaultProcessPriority = 20;

  /**
   * The path export DL.
   */
  @Value("${exportDLPath}")
  private String exportDLPath;

  @Autowired
  private SpatialDataHandling spatialDataHandling;

  /**
   * Save all records.
   *
   * @param datasetId the dataset id
   * @param recordValues the record values
   */
  @Override
  @Transactional
  public void saveAllRecords(Long datasetId, List<RecordValue> recordValues) {
    recordRepository.saveAll(recordValues);
  }

  /**
   * Save table.
   *
   * @param datasetId the dataset id
   * @param tableValue the table value
   */
  @Override
  @Transactional
  public void saveTable(@DatasetId Long datasetId, TableValue tableValue) {
    TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
    Optional<DatasetValue> datasetValue = datasetRepository.findById(datasetId);
    if (datasetValue.isPresent()) {
      tableValue.setDatasetId(datasetValue.get());
      tableRepository.saveAndFlush(tableValue);
    }
  }

  /**
   * Gets the mimetype.
   *
   * @param file the file
   *
   * @return the mimetype
   *
   * @throws EEAException the EEA exception
   */
  @Override
  public String getMimetype(final String file) throws EEAException {
    String mimeType = null;
    final int location = file.lastIndexOf('.');
    if (location == -1) {
      throw new EEAException(EEAErrorMessage.FILE_EXTENSION);
    }
    mimeType = file.substring(location + 1);
    return mimeType;
  }

  /**
   * Get the file's extension
   *
   * @param file the filename
   * @return the extension (with the dot)
   * @throws EEAException the EEA exception
   */
  @Override
  public String getExtension(final String file) throws EEAException {
    String extension = null;
    final int location = file.lastIndexOf('.');
    if (location == -1) {
      throw new EEAException(EEAErrorMessage.FILE_EXTENSION);
    }
    extension = file.substring(location+1);
    return extension;
  }

  /**
   * Delete data schema.
   *
   * @param datasetId the dataset id
   */
  @Override
  @CacheEvict(value = "dataFlowId", key = "#datasetId")
  public void deleteDataSchema(final String datasetId) {
    schemasRepository.deleteById(new ObjectId(datasetId));
  }

  /**
   * Delete table by schema.
   *
   * @param tableSchemaId the id table schema
   * @param datasetId the dataset id
   * @param deleteReferenceTables the deleteReferenceTables
   */
  @Override
  @Transactional
  public void deleteTableBySchema(final String tableSchemaId, final Long datasetId, Boolean deleteReferenceTables) {
    deleteRecords(datasetId, tableSchemaId, true, deleteReferenceTables);
  }

  /**
   * Delete records.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param deletePrefilledTables the delete prefilled tables
   * @param deleteReferenceTables the delete reference tables
   */
  private void deleteRecords(Long datasetId, String tableSchemaId, Boolean deletePrefilledTables, Boolean deleteReferenceTables) {

    boolean singleTable = null != tableSchemaId;
    boolean bigData = false;
    Long dataflowId = getDataFlowIdById(datasetId);
    DataFlowVO dataflow = dataflowControllerZuul.getMetabaseById(dataflowId);
    TypeStatusEnum dataflowStatus = dataflow.getStatus();
    if (dataflow.getBigData()!=null && dataflow.getBigData()) {
      bigData = true;
    }
    DataSetSchema schema = schemasRepository.findByIdDataSetSchema(
        new ObjectId(datasetMetabaseService.findDatasetSchemaIdById(datasetId)));
    DatasetTypeEnum datasetType = getDatasetType(datasetId);
    Boolean referenceUpdateable = Boolean.TRUE.equals(referenceDatasetRepository.findById(datasetId)
        .orElse(new ReferenceDataset()).getUpdatable());

    for (TableSchema tableSchema : schema.getTableSchemas()) {

      String loopTableSchemaId = tableSchema.getIdTableSchema().toString();

      if (singleTable && !tableSchemaId.equals(loopTableSchemaId)) {
        continue;
      }

      if (TypeStatusEnum.DESIGN.equals(dataflowStatus)) {
        if (Boolean.TRUE.equals(deletePrefilledTables) || (Boolean.FALSE
            .equals(tableSchema.getToPrefill() && Boolean.FALSE.equals(deletePrefilledTables)))) {
          deleteRecordsFromIdTableSchema(datasetId, loopTableSchemaId);
        }
      } else if (Boolean.TRUE.equals(tableSchema.getReadOnly())
          && !(DatasetTypeEnum.REFERENCE.equals(datasetType)
              && (Boolean.TRUE.equals(referenceUpdateable) || Boolean.TRUE.equals(deleteReferenceTables)))) {
        LOG.info("Skipped deleteRecords: datasetId={}, tableSchemaId={}, tableSchema.readOnly={}",
            datasetId, loopTableSchemaId, tableSchema.getReadOnly());
      } else if (Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
        List<String> fieldSchemasToClear = tableSchema.getRecordSchema().getFieldSchema().stream()
            .filter(fieldSchema -> Boolean.FALSE.equals(fieldSchema.getReadOnly()))
            .map(fieldSchema -> fieldSchema.getIdFieldSchema().toString())
            .collect(Collectors.toList());
        List<FieldValue> fieldValuesToClear =
            fieldRepository.findAllByIdFieldSchemaIn(fieldSchemasToClear);
        fieldValuesToClear.stream().forEach(fieldVal -> fieldVal.setValue(""));
        fieldRepository.saveAll(fieldValuesToClear);
        LOG.info("Overwritting fieldValues to blank: datasetId={}, tableSchemaId={}", datasetId,
            loopTableSchemaId);
      } else {
        deleteRecordsFromIdTableSchema(datasetId, loopTableSchemaId);
      }

      if (singleTable) {
        return;
      }
    }

    try {
      saveStatistics(datasetId, bigData);
    } catch (EEAException e) {
      LOG.error(
          "Error saving statistics after deleting all the dataset values. Error message: {}",
          e.getMessage(), e);
    }
  }


  /**
   * Delete import data.
   *
   * @param datasetId the data set id
   * @param deletePrefilledTables the delete prefilled tables
   */
  @Override
  @Transactional
  public void deleteImportData(final Long datasetId, Boolean deletePrefilledTables) {
    deleteRecords(datasetId, null, deletePrefilledTables, false);
  }

  /**
   * Gets the table values by id.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @param pageable the pageable
   * @param fields the fields
   * @param levelError the level error
   * @param idRules the id rules
   * @param fieldSchema the field schema
   * @param fieldValue the field value
   *
   * @return the table values by id
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public TableVO getTableValuesById(final Long datasetId, final String idTableSchema,
      Pageable pageable, final String fields, ErrorTypeEnum[] levelError, String[] idRules,
      String fieldSchema, String fieldValue) throws EEAException {
    List<String> commonShortFields = new ArrayList<>();
    Map<String, Integer> mapFields = new HashMap<>();
    List<SortField> sortFieldsArray = new ArrayList<>();
    SortField[] newFields = null;
    TableVO result = new TableVO();
    Long totalRecords = tableRepository.countRecordsByIdTableSchema(idTableSchema);
    if (totalRecords == 0) {
      result.setTotalFilteredRecords(0L);
      result.setTableValidations(new ArrayList<>());
      result.setTotalRecords(0L);
      result.setRecords(new ArrayList<>());
    } else {
      // Check if we need to put all the records without pagination
      pageable = calculatePageable(pageable, totalRecords);

      result = calculatedErrorsAndRecordsToSee(datasetId, idTableSchema, pageable, fields,
          levelError, commonShortFields, mapFields, sortFieldsArray, newFields, result, idRules,
          fieldSchema, fieldValue);

      // Table with out values
      if (null == result.getRecords() || result.getRecords().isEmpty()) {
        result.setRecords(new ArrayList<>());
        LOG.info("No records found in datasetId {}, idTableSchema {}", datasetId, idTableSchema);

      } else {
        List<RecordVO> recordVOs = result.getRecords();

        LOG.info(
            "Total records found in datasetId {} idTableSchema {}: {}. Now in page {}, {} records by page",
            datasetId, idTableSchema, recordVOs.size(),
            pageable != null ? pageable.getPageNumber() : null,
            pageable != null ? pageable.getPageSize() : null);
        if (null != fields) {
          LOG.info("Ordered by idFieldSchema {}", commonShortFields);
        }

        // Retrieve validations to set them into the final result
        retrieveValidations(recordVOs);
      }
    }
    result.setTotalRecords(totalRecords);
    return result;
  }

  /**
   * Update dataset.
   *
   * @param datasetId the dataset id
   * @param dataset the dataset
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void updateDataset(Long datasetId, DataSetVO dataset) throws EEAException {
    if (dataset == null) {
      throw new EEAException(EEAErrorMessage.DATASET_NOTFOUND);
    }
    DatasetValue datasetValue = dataSetMapper.classToEntity(dataset);
    datasetRepository.saveAndFlush(datasetValue);
  }

  /**
   * Gets the data flow id by id.
   *
   * @param datasetId the dataset id
   *
   * @return the data flow id by id
   */
  @Override
  @Cacheable(value = "dataFlowId", key = "#datasetId")
  public Long getDataFlowIdById(Long datasetId) {
    return dataSetMetabaseRepository.findDataflowIdById(datasetId);
  }

  /**
   * Save statistics.
   *
   * @param datasetId the dataset id
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void saveStatistics(final Long datasetId, boolean bigData) throws EEAException {

      if (datasetId == null) {
          LOG.error("Error, datasetId is null");
          return;
      }

      final DataSetMetabase datasetMb =
              dataSetMetabaseRepository.findById(datasetId).orElse(new DataSetMetabase());

      final DataSetSchema schema =
              schemasRepository.findByIdDataSetSchema(new ObjectId(datasetMb.getDatasetSchema()));

      final Map<String, String> mapIdNameDatasetSchema = new HashMap<>();
      for (TableSchema tableSchema : schema.getTableSchemas()) {

          mapIdNameDatasetSchema.put(tableSchema.getIdTableSchema().toString(),
                  tableSchema.getNameTableSchema());
      }
      final List<Statistics> statsList = Collections.synchronizedList(new ArrayList<>());
      boolean datasetErrors = false;

      if (bigData) {
          final S3PathResolver s3PathResolver = new S3PathResolver(datasetMb.getDataflowId(), datasetMb.getDataProviderId() != null ? datasetMb.getDataProviderId() : 0, datasetId, S3_VALIDATION);

          if (s3Helper.checkFolderExist(s3PathResolver, S3_VALIDATION_TABLE_PATH)) {
              datasetErrors = true;
          }
          schema.getTableSchemas().parallelStream().forEach(tableSchema -> statsList.addAll(processTableStatsDL(tableSchema, datasetMb)));
      } else {
          final DatasetValue dataset = datasetRepository.findById(datasetId).orElse(new DatasetValue());
          if (dataset.getId() == null || StringUtils.isBlank(dataset.getIdDatasetSchema())) {
              LOG.error("No dataset found to save statistics. DatasetId:{}", datasetId);
              return;
          }
          final List<TableValue> allTableValues = dataset.getTableValues();
          allTableValues.parallelStream().forEach(tableValue -> statsList
                  .addAll(processTableStats(tableValue, datasetId, mapIdNameDatasetSchema)));
          // Check dataset validations
          if (dataset.getDatasetValidations() != null && !dataset.getDatasetValidations().isEmpty()) {
              datasetErrors = true;
          } else {
              final Optional<Statistics> opt = statsList.stream()
                      .filter(s -> "tableErrors".equals(s.getStatName()) && "true".equals(s.getValue()))
                      .findFirst();
              if (opt.isPresent()) {
                  datasetErrors = true;
              }
          }
      }
      statsList.add(fillStat(datasetId, null, "idDataSetSchema", datasetMb.getDatasetSchema()));
      statsList.add(fillStat(datasetId, null, "nameDataSetSchema", datasetMb.getDataSetName()));
      statsList.add(fillStat(datasetId, null, "datasetErrors", Boolean.toString(datasetErrors)));

      final List<String> statisticsToIgnore = Arrays.asList(LAST_IMPORT_DATE, TOTAL_RECORDS_IMPORTED, LAST_IMPORT_FILE_EXTENSION);
      statisticsService.deleteOldStatsAndSaveNewOnes(datasetId, statisticsToIgnore, statsList);
      LOG.info("Statistics saved to datasetId {}.", datasetId);
  }

  /**
   * Update records. if we fill updateCascadePk it update the pk in cascade in the dataset
   *
   * @param datasetId the dataset id
   * @param records the records
   * @param updateCascadePK the update cascade PK
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void updateRecords(final Long datasetId, final List<RecordVO> records,
      boolean updateCascadePK) throws EEAException {
    if (datasetId == null || records == null) {
      throw new EEAException(EEAErrorMessage.RECORD_NOTFOUND);

    }
    List<RecordValue> recordValues = recordMapper.classListToEntity(records);
    List<FieldValue> fieldValues = new ArrayList<>();

    // VG-047: compare the request with the stored data BEFORE any write
    checkRecordsAgainstStoredData(datasetId, recordValues);

    if (updateCascadePK) {
      // we update the ids in cascade for any pk value changed
      for (RecordValue recordValue : recordValues) {
        updateCascadePK(recordValue.getId(), recordValue.getFields());
      }
    }
    String datasetSchemaId = dataSetMetabaseRepository.findDatasetSchemaIdById(datasetId);
    DatasetTypeEnum datasetType = getDatasetType(datasetId);
    for (RecordValue recordValue : recordValues) {
      fieldValueUpdateRecordFor(fieldValues, datasetSchemaId, recordValue, datasetType);
    }
    fieldRepository.saveAll(fieldValues);

  }


  /**
   * Field value update record for.
   *
   * @param fieldValues the field values
   * @param datasetSchemaId the dataset schema id
   * @param recordValue the record value
   * @param datasetType the dataset type
   */
  private void fieldValueUpdateRecordFor(List<FieldValue> fieldValues, String datasetSchemaId,
      RecordValue recordValue, DatasetTypeEnum datasetType) {
    for (FieldValue fieldValue : recordValue.getFields()) {
      if (null == fieldValue.getValue()) {
        fieldValue.setValue("");
      } else {
        fieldValue.setValue(fieldValue.getValue());
        if (null == fieldValue.getType()) {
          if (null != fieldValue.getValue() && fieldValue.getValue().length() >= fieldMaxLength) {
            fieldValue.setValue(fieldValue.getValue().substring(0, fieldMaxLength));
          }
        } else {
          switch (fieldValue.getType()) {
            case POINT:
              break;
            case LINESTRING:
              break;
            case POLYGON:
              break;
            case MULTIPOINT:
              break;
            case MULTILINESTRING:
              break;
            case MULTIPOLYGON:
              break;
            case GEOMETRYCOLLECTION:
              break;
            default:
              if (fieldValue.getValue().length() >= fieldMaxLength) {
                fieldValue.setValue(fieldValue.getValue().substring(0, fieldMaxLength));
              }
          }
        }
      }
      Document fieldSchema =
          schemasRepository.findFieldSchema(datasetSchemaId, fieldValue.getIdFieldSchema());
      if (!(fieldSchema != null && fieldSchema.get(LiteralConstants.READ_ONLY) != null
          && fieldSchema.getBoolean(LiteralConstants.READ_ONLY)
          && !DatasetTypeEnum.DESIGN.equals(datasetType))) {
        fieldValues.add(fieldValue);
      }
    }
  }

  /**
   * Insert records.
   *
   * @param datasetId the dataset id
   * @param recordVOs the record V os
   * @param tableSchemaId the table schema id
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void insertRecords(Long datasetId, List<RecordVO> recordVOs, String tableSchemaId)
      throws EEAException {

    if (recordVOs == null || recordVOs.isEmpty()) {
      throw new EEAException(EEAErrorMessage.RECORD_REQUIRED);
    }

    LOG.info("PaM group save: Find database Metabase for datasetId {}", datasetId);
    DataSetMetabaseVO datasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);

    LOG.info("PaM group save: Get table schema for datasetSchemaId {} and tableSchemaId {}", datasetMetabaseVO.getDatasetSchema(), tableSchemaId);
    TableSchema tableSchema = getTableSchema(tableSchemaId, datasetMetabaseVO.getDatasetSchema());

    if (null == tableSchema) {
      throw new EEAException(EEAErrorMessage.IDTABLESCHEMA_INCORRECT);
    }

    LOG.info("PaM group save: Get data provider for dataProviderId {}", datasetMetabaseVO.getDataProviderId());
    DatasetTypeEnum datasetType = getDatasetType(datasetId);
    String dataProviderCode = null != datasetMetabaseVO.getDataProviderId()
        ? representativeControllerZuul.findDataProviderById(datasetMetabaseVO.getDataProviderId())
            .getCode()
        : null;

    if (!DatasetTypeEnum.DESIGN.equals(datasetType)
        && !DatasetTypeEnum.REFERENCE.equals(datasetType)) {

      // Deny insert if the table is marked as read only. Not applies for DESIGN.
      if (Boolean.TRUE.equals(tableSchema.getReadOnly())) {
        throw new EEAException(EEAErrorMessage.TABLE_READ_ONLY);
      }

      // Deny insert if the table is marked as fixed number of record. Not applies for DESIGN.
      if (Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
        throw new EEAException(EEAErrorMessage.FIXED_NUMBER_OF_RECORDS);
      }
    }

    LOG.info("PaM group save: Create records and save all for datasetId {}", datasetId);
    recordRepository
        .saveAll(createRecords(datasetId, dataProviderCode, recordVOs, datasetType, tableSchema));
  }

  /**
   * Delete record. if we fill deleteCascadePk it delete the pk in cascade in the dataset
   *
   * @param datasetId the dataset id
   * @param recordId the record id
   * @param deleteCascadePK the delete cascade
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void deleteRecord(final Long datasetId, final String recordId,
      final boolean deleteCascadePK) throws EEAException {
    if (datasetId == null || recordId == null) {
      throw new EEAException(EEAErrorMessage.RECORD_NOTFOUND);
    }
    if (deleteCascadePK) {
      deleteCascadePK(recordId);
    }
    recordRepository.deleteRecordWithId(recordId);
  }

  /**
   * Delete cascade PK.
   *
   * @param recordId the record id
   */
  private void deleteCascadePK(final String recordId) {
    RecordValue record = recordRepository.findById(recordId);
    Map<String, FieldValue> mapField = new HashMap<>();
    // get fields in record
    record.getFields().stream().forEach(field -> mapField.put(field.getIdFieldSchema(), field));
    // get the RecordSchema
    Document recordSchemaDocument = schemasRepository.findRecordSchema(
        record.getTableValue().getDatasetId().getIdDatasetSchema(),
        record.getTableValue().getIdTableSchema());
    // get fks to delete
    if (null != recordSchemaDocument) {
      List<Document> fieldSchemasList =
          (ArrayList) recordSchemaDocument.get(LiteralConstants.FIELD_SCHEMAS);

      List<String> recordsToDelete = findRecordsToDelete(mapField, fieldSchemasList);
      if (!recordsToDelete.isEmpty()) {
        LOG.info("records with fk's to delete {}", recordsToDelete);
        recordRepository.deleteRecordWithIdIn(recordsToDelete);
      }
    }
    // delete all fks
  }

  /**
   * Find records to delete.
   *
   * @param mapField the map field
   * @param fieldSchemasList the field schemas list
   *
   * @return the list
   */
  private List<String> findRecordsToDelete(Map<String, FieldValue> mapField,
      List<Document> fieldSchemasList) {
    List<String> recordsToDelete = new ArrayList<>();
    for (Object document : fieldSchemasList) {
      Document fieldSchemaDocument = (Document) document;
      if (fieldSchemaDocument.get(LiteralConstants.PK) != null
          && fieldSchemaDocument.getBoolean(LiteralConstants.PK)) {
        String idFieldSchema = (fieldSchemaDocument.get(LiteralConstants.ID)).toString();
        PkCatalogueSchema pkCatalogueSchema =
            pkCatalogueRepository.findByIdPk(new ObjectId(idFieldSchema));
        if (null != pkCatalogueSchema && pkCatalogueSchema.getReferenced() != null) {
          List<String> referenced = pkCatalogueSchema.getReferenced().stream()
              .map(ObjectId::toString).collect(Collectors.toList());
          List<FieldValue> fieldsValues = fieldRepository.findByIdFieldSchemaIn(referenced);

          FieldValue fieldV = mapField.get(idFieldSchema);
          fieldsValues.stream().forEach(field -> {
            if (fieldV != null && field.getValue().equals(fieldV.getValue())) {
              recordsToDelete.add(field.getRecord().getId());
            }
          });
          // delete pams list
          paMService.deleteGroups(fieldSchemasList, fieldV.getValue());
        }
      }
    }
    return recordsToDelete;
  }

  /**
   * Export file through integration.
   *
   * @param datasetId the dataset id
   * @param integrationId the integration id
   * @param preparationCode the preparation code
   *
   * @throws EEAException the EEA exception
   */
  @Override
  public void exportFileThroughIntegration(Long datasetId, Long integrationId,
      String preparationCode) throws EEAException {
    DataSetMetabase datasetMetabase = dataSetMetabaseRepository.findById(datasetId)
        .orElseThrow(() -> new EEAException(EEAErrorMessage.DATASET_NOTFOUND));
    String datasetSchemaId = datasetMetabase.getDatasetSchema();
    IntegrationVO integrationVO =
        integrationController.findExportIntegration(datasetSchemaId, integrationId);
    integrationController.executeIntegrationProcess(IntegrationToolTypeEnum.FME,
        IntegrationOperationTypeEnum.EXPORT, null, datasetId, integrationVO, null,
        preparationCode);
    LOG.info("Executed FME export integration process  for datasetId {} and preparationCode {}",
        datasetId, preparationCode);
  }

  /**
   * Insert schema.
   *
   * @param datasetId the dataset id
   * @param idDatasetSchema the id dataset schema
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void insertSchema(final Long datasetId, String idDatasetSchema) throws EEAException {

    // 1.Insert the dataset schema into DatasetValue
    DatasetValue ds = new DatasetValue();
    ds.setIdDatasetSchema(idDatasetSchema);
    ds.setId(datasetId);

    // 2.Search the table schemas of the dataset and then insert it into TableValue
    DataSetSchema schema = schemasRepository.findByIdDataSetSchema(new ObjectId(idDatasetSchema));
    List<TableValue> tableValues = new ArrayList<>();
    for (TableSchema tableSchema : schema.getTableSchemas()) {
      TableValue tv = new TableValue();
      tv.setIdTableSchema(tableSchema.getIdTableSchema().toString());
      tv.setDatasetId(ds);
      tableValues.add(tv);
    }
    ds.setTableValues(tableValues);
    datasetRepository.save(ds);
  }

  /**
   * Update field. if cascade pk is true we update the pk in cascade
   *
   * @param datasetId the dataset id
   * @param field the field
   * @param updateCascadePK the update cascade PK
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void updateField(final Long datasetId, final FieldVO field, boolean updateCascadePK)
      throws EEAException {
    if (datasetId == null || field == null) {
      throw new EEAException(EEAErrorMessage.FIELD_NOT_FOUND);

    }

    String datasetSchemaId = dataSetMetabaseRepository.findDatasetSchemaIdById(datasetId);
    Document fieldSchema =
        schemasRepository.findFieldSchema(datasetSchemaId, field.getIdFieldSchema());

    if (fieldSchema == null) {
      throw new EEAException(EEAErrorMessage.FIELD_SCHEMA_ID_NOT_FOUND);
    }

    Boolean isLinkMultiselect = Boolean.FALSE;
    if (DataType.LINK.equals(field.getType()) || DataType.EXTERNAL_LINK.equals(field.getType())) {
      isLinkMultiselect = fieldSchema.get(LiteralConstants.PK_HAS_MULTIPLE_VALUES) != null
          && fieldSchema.getBoolean(LiteralConstants.PK_HAS_MULTIPLE_VALUES);
    }
    if (fieldSchema.get(LiteralConstants.READ_ONLY) != null
        && (Boolean) fieldSchema.get(LiteralConstants.READ_ONLY)
        && !DatasetTypeEnum.DESIGN.equals(getDatasetType(datasetId))) {
      throw new EEAException(EEAErrorMessage.FIELD_READ_ONLY);
    }
    // if the type is multiselect codelist or Link multiselect we sort the values in lexicographic
    // order
    if ((DataType.MULTISELECT_CODELIST.equals(field.getType()) || isLinkMultiselect)
        && null != field.getValue()) {
      List<String> values = new ArrayList<>();
      Arrays.asList(field.getValue().split(";")).stream()
          .forEach(value -> values.add(value.trim()));
      Collections.sort(values);
      String codelist = "";
      for (int i = 0; i < values.size(); i++) {
        if (i == 0) {
          codelist = values.get(0);
        } else {
          codelist = codelist + "; " + values.get(i);
        }
      }
      field.setValue(codelist);
    }
    if (updateCascadePK) {
      fieldValueUpdatePK(field, fieldSchema, datasetSchemaId);
    }
    field.setValue(field.getValue());
    if (null == field.getType()) {
      if (null != field.getValue() && field.getValue().length() >= fieldMaxLength) {
        field.setValue(field.getValue().substring(0, fieldMaxLength));
      }
    } else {
      switch (field.getType()) {
        case POINT:
          break;
        case LINESTRING:
          break;
        case POLYGON:
          break;
        case MULTIPOINT:
          break;
        case MULTILINESTRING:
          break;
        case MULTIPOLYGON:
          break;
        case GEOMETRYCOLLECTION:
          break;
        default:
          if (null != field.getValue() && field.getValue().length() >= fieldMaxLength) {
            field.setValue(field.getValue().substring(0, fieldMaxLength));
          }
      }
    }

    fieldRepository.saveValue(field.getId(), field.getValue());
  }


  /**
   * Find table id by table schema.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   *
   * @return the long
   */
  @Override
  public Long findTableIdByTableSchema(Long datasetId, String idTableSchema) {
    return tableRepository.findIdByIdTableSchema(idTableSchema);
  }

  /**
   * Delete record values to restore snapshot.
   *
   * @param datasetId the dataset id
   * @param idPartition the id partition
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @org.springframework.transaction.annotation.Transactional(propagation = Propagation.NESTED)
  public void deleteRecordValuesToRestoreSnapshot(Long datasetId, Long idPartition)
      throws EEAException {
    recordRepository.deleteRecordValuesToRestoreSnapshot(idPartition);
  }

  /**
   * Save table propagation.
   *
   * @param datasetId the dataset id
   * @param tableSchema the table schema
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void saveTablePropagation(Long datasetId, TableSchemaVO tableSchema) throws EEAException {
    TableValue table = new TableValue();
    TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
    Optional<DatasetValue> dataset = datasetRepository.findById(datasetId);
    if (dataset.isPresent()) {
      table.setIdTableSchema(tableSchema.getIdTableSchema());
      table.setDatasetId(dataset.get());
      saveTable(datasetId, table);
    } else {
      LOG.error("Saving table propagation failed because the dataset {} is not found",
          datasetId);
      throw new EEAException(EEAErrorMessage.DATASET_NOTFOUND);
    }
  }

  /**
   * Delete table value.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   */
  @Override
  @Transactional
  public void deleteTableValue(Long datasetId, String idTableSchema) {
    tableRepository.deleteByIdTableSchema(idTableSchema);
    LOG.info("Deleted table value with tableSchemaId {} and datasetId {}", idTableSchema, datasetId);
  }

  /**
   * Delete field values.
   *
   * @param datasetId the dataset id
   * @param fieldSchemaId the field schema id
   */
  @Override
  @Transactional
  public void deleteFieldValues(Long datasetId, String fieldSchemaId) {
    LOG.info(
        "Deleting the related field values from the datasetId {} due to deleting the fieldSchema {}",
        datasetId, fieldSchemaId);
    fieldRepository.deleteByIdFieldSchemaNative(fieldSchemaId);
  }

  /**
   * Update field value type.
   *
   * @param datasetId the dataset id
   * @param fieldSchemaId the field schema id
   * @param type the type
   */
  @Override
  @Transactional
  public void updateFieldValueType(Long datasetId, String fieldSchemaId, DataType type) {
    fieldRepository.updateFieldValueType(fieldSchemaId, type.getValue());
  }

  /**
   * Delete all table values.
   *
   * @param datasetId the dataset id
   */
  @Override
  @Transactional
  public void deleteAllTableValues(Long datasetId) {
    tableRepository.removeTableData(datasetId);
  }

  /**
   * Prepare new field propagation.
   *
   * @param datasetId the dataset id
   * @param fieldSchemaVO the field schema VO
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void prepareNewFieldPropagation(Long datasetId, FieldSchemaVO fieldSchemaVO)
      throws EEAException {

    // Find, from the idFieldSchema, the idTableSchema to know the table and the records containing
    // it to propagate
    Integer sizeRecords = 0;
    Optional<DatasetValue> dataset = datasetRepository.findById(datasetId);
    if (dataset.isPresent()) {
      String idDatasetSchema = dataset.get().getIdDatasetSchema();
      DataSetSchema schema = schemasRepository.findByIdDataSetSchema(new ObjectId(idDatasetSchema));

      Optional<TableSchema> tableSchema = schema.getTableSchemas().stream()
          .filter(t -> t.getRecordSchema().getFieldSchema().stream()
              .anyMatch(f -> f.getIdFieldSchema().equals(new ObjectId(fieldSchemaVO.getId()))))
          .findFirst();

      if (tableSchema.isPresent()) {
        String idTableSchema = tableSchema.get().getIdTableSchema().toString();

        Optional<TableValue> table = dataset.get().getTableValues().stream()
            .filter(t -> t.getIdTableSchema().equals(idTableSchema)).findFirst();

        if (table.isPresent()) {

          sizeRecords = table.get().getRecords().size();

          Map<String, Object> value = new HashMap<>();
          value.put("dataset_id", datasetId);
          value.put("sizeRecords", sizeRecords);
          value.put("idTableSchema", idTableSchema);
          value.put("idFieldSchema", fieldSchemaVO.getId());
          value.put("typeField", fieldSchemaVO.getType());
          kafkaSenderUtils.releaseKafkaEvent(EventType.COMMAND_NEW_DESIGN_FIELD_PROPAGATION, value);

        }
      }
    } else {
      throw new EEAException(EEAErrorMessage.DATASET_NOTFOUND);
    }
  }

  /**
   * Save new field propagation.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @param pageable the pageable
   * @param idFieldSchema the id field schema
   * @param typeField the type field
   */
  @Override
  @Transactional
  public void saveNewFieldPropagation(Long datasetId, String idTableSchema, Pageable pageable,
      String idFieldSchema, DataType typeField) {

    List<RecordValue> recordsPaginated =
        recordRepository.findByTableValue_IdTableSchema(idTableSchema, pageable);

    List<FieldValue> fields = new ArrayList<>();
    for (RecordValue r : recordsPaginated) {
      FieldValue field = new FieldValue();
      field.setIdFieldSchema(idFieldSchema);
      field.setType(typeField);
      field.setValue("");
      RecordValue recordAux = new RecordValue();
      TableValue tableAux = new TableValue();
      DatasetValue datasetAux = new DatasetValue();
      datasetAux.setId(datasetId);
      tableAux.setDatasetId(datasetAux);
      recordAux.setTableValue(tableAux);
      recordAux.setId(r.getId());
      field.setRecord(recordAux);

      fields.add(field);
    }

    fieldRepository.saveAll(fields);
  }

  /**
   * Delete record values by provider.
   *
   * @param datasetId the dataset id
   * @param providerCode the provider code
   */
  @Override
  @Transactional
  public void deleteRecordValuesByProvider(@DatasetId Long datasetId, String providerCode) {
    LOG.info("Deleting data with providerCode: {} ", providerCode);
    recordRepository.deleteByDataProviderCode(providerCode);
  }

  /**
   * Gets the field values referenced.
   *
   * @param datasetIdOrigin the dataset id origin
   * @param datasetSchemaId the dataset schema id
   * @param fieldSchemaId the field schema id
   * @param conditionalValue the conditional value
   * @param searchValue the search value
   * @param resultsNumber the results number
   * @return the field values referenced
   * @throws EEAException the EEA exception
   */
  @Override
  public List<FieldVO> getFieldValuesReferenced(Long datasetIdOrigin, String datasetSchemaId,
      String fieldSchemaId, String conditionalValue, String searchValue, Integer resultsNumber)
      throws EEAException {

    List<FieldVO> fieldsVO = new ArrayList<>();
    Document fieldSchema = schemasRepository.findFieldSchema(datasetSchemaId, fieldSchemaId);
    Document referenced = (Document) fieldSchema.get(LiteralConstants.REFERENCED_FIELD);
    if (referenced != null) {
      String idPk = referenced.get("idPk").toString();
      String labelSchemaId = null;
      String conditionalSchemaId = null;
      if (referenced.get("labelId") != null) {
        labelSchemaId = referenced.get("labelId").toString();
      } else {
        // In case there's no label selected, the label will be the same as the Pk
        labelSchemaId = idPk;
      }
      if (referenced.get("linkedConditionalFieldId") != null) {
        conditionalSchemaId = referenced.get("linkedConditionalFieldId").toString();
      }
      if (StringUtils.isBlank(searchValue)) {
        searchValue = "";
      }

      Long idDatasetDestination =
          datasetMetabaseService.getDatasetDestinationForeignRelation(datasetIdOrigin, idPk);

      TenantResolver
          .setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, idDatasetDestination));
      // If the variable resultsNumbers is null, then the limit of results by default it will be 15.
      // Otherwise the limit will be
      // the number passed with a max of 100. That will be the results showed on screen.
      if (resultsNumber == null || resultsNumber == 0) {
        resultsNumber = 15;
      } else if (resultsNumber > 400) {
        resultsNumber = 400;
      }

      // The query returns the list of fieldsVO ordered by it's type and considering the possible
      // label and conditional values
      FieldValue fvPk = fieldRepository.findFirstTypeByIdFieldSchema(idPk);
      if (null == fvPk) {
        fvPk = new FieldValue();
        fvPk.setType(DataType.TEXT);
      }
      // we catch if the query have error pk data and sned notification
      try {
        fieldsVO = fieldRepository.findByIdFieldSchemaWithTagOrdered(idPk, labelSchemaId,
            searchValue, conditionalSchemaId, conditionalValue, fvPk.getType(), resultsNumber);
      } catch (DataIntegrityViolationException e) {

        LOG.error(
            "Error with dataset id {}  field  with id {} because data has not correct format {}",
            datasetIdOrigin, idPk, fvPk.getType());
        // we find table and field to send in notification
        Document tableSchema = schemasRepository.findTableSchema(datasetSchemaId,
            fvPk.getRecord().getTableValue().getIdTableSchema());
        Document fieldSchemaDocument =
            schemasRepository.findFieldSchema(datasetSchemaId, fvPk.getIdFieldSchema());
        String tableSchemaName = (String) tableSchema.get("nameTableSchema");
        String tableSchemaId = tableSchema.get("_id").toString();
        String fieldSchemaName = (String) fieldSchemaDocument.get(HEADER_NAME);

        NotificationVO notificationVO = NotificationVO.builder()
            .user(SecurityContextHolder.getContext().getAuthentication().getName())
            .datasetId(datasetIdOrigin).datasetSchemaId(datasetSchemaId)
            .tableSchemaId(tableSchemaId).tableSchemaName(tableSchemaName)
            .fieldSchemaId(fvPk.getIdFieldSchema()).fieldSchemaName(fieldSchemaName).build();


        // we send 2 dif notification depends on type
        DatasetTypeEnum type = getDatasetType(datasetIdOrigin);
        EventType eventType =
            DatasetTypeEnum.DESIGN.equals(type) ? EventType.SORT_FIELD_DESIGN_FAILED_EVENT
                : EventType.SORT_FIELD_FAILED_EVENT;


        kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);
      }
    }
    return fieldsVO;
  }


  /**
   * Gets the referenced dataset id.
   *
   * @param datasetId the dataset id
   * @param idPk the id pk
   *
   * @return the referenced dataset id
   */
  @Override
  @Cacheable(value = "referencedDatasetId")
  public Long getReferencedDatasetId(Long datasetId, String idPk) {
    return datasetMetabaseService.getDatasetDestinationForeignRelation(datasetId, idPk);
  }

  /**
   * Etl export dataset.
   *
   * @param datasetId the dataset id
   * @param outputStream the output stream
   * @param tableSchemaId the table schema id
   * @param limit the limit
   * @param offset the offset
   * @param filterValue the filter value
   * @param columnName the column name
   * @param dataProviderCodes the data provider codes
   */
  @Override
  public void etlExportDataset(@DatasetId Long datasetId, OutputStream outputStream,
      String tableSchemaId, Integer limit, Integer offset, String filterValue, String columnName,
      String dataProviderCodes, String preparationCode) {
    try {
      long startTime = System.currentTimeMillis();
      LOG.info("ETL Export process initiated to datasetId: {}", datasetId);
      exportDatasetETLSQL(datasetId, outputStream, tableSchemaId, limit, offset, filterValue,
          columnName, dataProviderCodes, preparationCode);
      outputStream.flush();
      long endTime = System.currentTimeMillis() - startTime;
      LOG.info("ETL Export process completed for datasetId: {} in {} seconds", datasetId,
          endTime / 1000);
    } catch (IOException | EEAException e) {
      LOG.error("ETLExport error in  Dataset:", datasetId, e);
    }
  }



  /**
   * Gets the table read only. Receives by parameter the datasetId, the objectId and the type
   * (table, record, field). In example, if receives an objectId that is a Record (that's a record
   * schema id), find the property readOnly of the table that belongs to the record
   *
   * @param datasetId the dataset id
   * @param objectId the object id
   * @param type the type
   *
   * @return the table read only
   */
  @Override
  public Boolean getTableReadOnly(Long datasetId, String objectId, EntityTypeEnum type) {
    Boolean readOnly = false;
    String datasetSchemaId = datasetMetabaseService.findDatasetSchemaIdById(datasetId);
    DataSetSchema schema = schemasRepository.findByIdDataSetSchema(new ObjectId(datasetSchemaId));

    switch (type) {
      case TABLE:
        readOnly = tableForReadOnly(objectId, readOnly, schema);
        break;
      case RECORD:
        readOnly = recordForReadOnly(objectId, readOnly, schema);
        break;
      case FIELD:
        readOnly = fieldForReadOnly(objectId, readOnly, schema);
        break;
      default:
        break;
    }
    return readOnly;
  }

  /**
   * Checks if is dataset reportable. Dataset is reportable when is designDataset in dataflow with
   * status design or reportingDataset in state Draft.
   *
   * @param idDataset the id dataset
   *
   * @return the boolean
   */
  @Override
  public boolean isDatasetReportable(Long idDataset) {

    boolean result = false;
    DatasetTypeEnum type = datasetMetabaseService.getDatasetType(idDataset);
    DataFlowVO dataflow = getDataflow(idDataset);
    if (DatasetTypeEnum.DESIGN.equals(type) && TypeStatusEnum.DESIGN.equals(dataflow.getStatus())) {
      result = true;
    } else if (DatasetTypeEnum.REPORTING.equals(type)
        || (DatasetTypeEnum.REFERENCE.equals(type)
            || DatasetTypeEnum.TEST.equals(type))) {
      result = true;
    } else {
      LOG.info("Dataset {} is not reportable because are in dataflow {} and the dataset type is {}",
          idDataset, dataflow.getId(), type);
    }
    return result;
  }



  /**
   * Check if dataset locked or read only.
   *
   * @param datasetId the dataset id
   * @param idRecordSchema the id record schema
   * @param entityType the entity type
   * @return true, if successful
   */
  /*
      | Dataset Type      | Updatable | Table ReadOnly | Returns |
      | ------------      | --------- | -------------- | ------- |
      | DESIGN            | —         | true           | false   |
      | REFERENCE         | false     | false          | true    |
      | REFERENCE         | false     | true           | true    |
      | REFERENCE         | true      | false          | false   |
      | REFERENCE         | true      | true           | false   |
      | REPORTING/OTHER   | —         | true           | true    |
      | REPORTING/OTHER   | —         | false          | false   |
   */
  @Override
  public boolean checkIfDatasetLockedOrReadOnly(Long datasetId, String idRecordSchema,
                                                EntityTypeEnum entityType) {

    final DatasetTypeEnum datasetType = getDatasetType(datasetId);

    boolean updatable = referenceDatasetRepository.findById(datasetId)
            .map(ReferenceDataset::getUpdatable)
            .orElse(false);

    // Case 1:
    // Reference dataset but not updatable
    if (datasetType == DatasetTypeEnum.REFERENCE && !updatable) {
      return true;
    }

    // Case 2:
    // Non-design dataset, not editable reference dataset,
    // and underlying table marked readonly
    return datasetType != DatasetTypeEnum.DESIGN
            && !(datasetType == DatasetTypeEnum.REFERENCE && updatable)
            && getTableReadOnly(datasetId, idRecordSchema, entityType);
  }

  /**
   * Copy data.
   *
   * @param dictionaryOriginTargetDatasetsId the dictionary origin target datasets id
   * @param dictionaryOriginTargetObjectId the dictionary origin target object id
   */
  @Override
  public void copyData(Map<Long, Long> dictionaryOriginTargetDatasetsId,
      Map<String, String> dictionaryOriginTargetObjectId) {
    // We've got the dictionary of origin datasetsId and it's new equivalent datasetId from the
    // copied ones
    // We'll load the data from the origin datasetId, modify it using the dictionary to accurate to
    // the target datasetId (like the tableschema) and finally save it
    dictionaryOriginTargetDatasetsId.forEach((Long originDataset, Long targetDataset) -> {

      DesignDataset originDesign =
          designDatasetRepository.findById(originDataset).orElse(new DesignDataset());
      DataSetSchema schema =
          schemasRepository.findByIdDataSetSchema(new ObjectId(originDesign.getDatasetSchema()));
      if (StringUtils.isNoneBlank(originDesign.getDatasetSchema())) {

        List<TableSchema> listOfTablesFiltered = getTablesFromSchema(schema, true);
        List<TableSchema> listOfTables = getTablesFromSchema(schema, false);
        // if there are tables of the origin dataset with tables ToPrefill, then we'll copy the data
        if (!listOfTablesFiltered.isEmpty()) {
          Map<String, String> dictionary =
              filterDictionary(dictionaryOriginTargetObjectId, listOfTables);
          List<String> tableSchemasIdPrefill = new ArrayList<>();
          listOfTablesFiltered.stream()
              .forEach(t -> tableSchemasIdPrefill.add(t.getIdTableSchema().toString()));
          Optional<PartitionDataSetMetabase> datasetPartition =
              partitionDataSetMetabaseRepository.findFirstByIdDataSet_id(targetDataset);
          final Long datasetPartitionTarget =
              datasetPartition.isPresent() ? datasetPartition.get().getId() : null;

          LOG.info("There are data to copy. Copy data from datasetId {} to datasetId {}",
              originDataset, targetDataset);
          recordStoreControllerZuul.cloneData(dictionary, originDataset, targetDataset,
              datasetPartitionTarget, tableSchemasIdPrefill);
        }
      }
    });
  }

  /**
   * Gets the attachment.
   *
   * @param datasetId the dataset id
   * @param idField the id field
   *
   * @return the attachment
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public AttachmentValue getAttachment(Long datasetId, String idField) throws EEAException {
    return attachmentRepository.findByFieldValueId(idField);
  }

  /**
   * Delete attachment.
   *
   * @param datasetId the dataset id
   * @param fieldId the field id
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void deleteAttachment(Long datasetId, String fieldId) throws EEAException {
    // Delete the attachment
    attachmentRepository.deleteByFieldValueId(fieldId);
    // Put the field value name to null
    FieldValue field = fieldRepository.findById(fieldId);
    field.setValue("");
    fieldRepository.save(field);
    // now the view is not updated, update the check to false
    updateCheckView(datasetId, false);
    // delete the temporary table from etlExport
    datasetRepository.removeTempEtlExport(datasetId);
  }

  /**
   * Update attachment.
   *
   * @param datasetId the dataset id
   * @param fieldId the field id
   * @param fileName the file name
   * @param is the is
   *
   * @throws EEAException the EEA exception
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Override
  @Transactional
  public void updateAttachment(Long datasetId, String fieldId, String fileName, InputStream is)
      throws EEAException, IOException {

    FieldValue field = fieldRepository.findById(fieldId);
    // Check if the field is marked as read only
    Document fieldSchema = schemasRepository.findFieldSchema(
        field.getRecord().getTableValue().getDatasetId().getIdDatasetSchema(),
        field.getIdFieldSchema());
    if (!DatasetTypeEnum.DESIGN.equals(getDatasetType(datasetId)) && fieldSchema != null
        && fieldSchema.get(LiteralConstants.READ_ONLY) != null
        && fieldSchema.getBoolean(LiteralConstants.READ_ONLY)) {
      throw new EEAException(EEAErrorMessage.FIELD_READ_ONLY);
    }
    // Attachment table
    AttachmentValue attachment = attachmentRepository.findByFieldValueId(fieldId);
    if (null == attachment) {
      attachment = new AttachmentValue();
      attachment.setFieldValue(field);
    }
    attachment.setFileName(fileName);
    byte[] content;
    content = IOUtils.toByteArray(is);
    is.close();
    attachment.setContent(content);
    attachmentRepository.save(attachment);
    LOG.info("Attachment was saved in ATTACHMENT_VALUE table for datasetId {}, fieldId {} and fileName {}", datasetId, fieldId, fileName);

    // Field table
    field.setValue(fileName);
    fieldRepository.save(field);

    LOG.info("Attachment was saved in FIELD_VALUE table for datasetId {}, fieldId {} and fileName {}", datasetId, fieldId, fileName);

    // now the view is not updated, update the check to false
    updateCheckView(datasetId, false);
    // delete the temporary table from etlExport
    datasetRepository.removeTempEtlExport(datasetId);
  }

  /**
   * Gets the field by id.
   *
   * @param datasetId the dataset id
   * @param idField the id field
   *
   * @return the field by id
   *
   * @throws EEAException the EEA exception
   */
  @Override
  public FieldVO getFieldById(Long datasetId, String idField) throws EEAException {
    FieldValue fieldValue = fieldRepository.findById(idField);
    if (fieldValue == null) {
      throw new EEAException(EEAErrorMessage.FIELD_NOT_FOUND);
    }
    return fieldNoValidationMapper.entityToClass(fieldValue);
  }

  /**
   * Delete attachment by field schema id.
   *
   * @param datasetId the dataset id
   * @param fieldSchemaId the field schema id
   *
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void deleteAttachmentByFieldSchemaId(Long datasetId, String fieldSchemaId)
      throws EEAException {
    // Delete the attachment
    attachmentRepository.deleteByFieldValueIdFieldSchema(fieldSchemaId);
    // Put the field value name to null
    fieldRepository.clearFieldValue(fieldSchemaId);
    // now the view is not updated, update the check to false
    updateCheckView(datasetId, false);
    // delete the temporary table from etlExport
    datasetRepository.removeTempEtlExport(datasetId);
  }


  /**
   * Gets the table fixed number of records.
   *
   * @param datasetId the dataset id
   * @param objectId the object id
   * @param type the type
   *
   * @return the table fixed number of records
   */
  @Override
  public Boolean getTableFixedNumberOfRecords(Long datasetId, String objectId,
      EntityTypeEnum type) {
    Boolean fixedNumber = false;
    String datasetSchemaId = datasetMetabaseService.findDatasetSchemaIdById(datasetId);
    DataSetSchema schema = schemasRepository.findByIdDataSetSchema(new ObjectId(datasetSchemaId));

    switch (type) {
      case TABLE:
        fixedNumber = tableForFixedNumberOfRecords(objectId, fixedNumber, schema);
        break;
      case RECORD:
        fixedNumber = recordForFixedNumberOfRecords(objectId, fixedNumber, schema);
        break;
      case FIELD:
      default:
        break;
    }
    return fixedNumber;
  }


  /**
   * Find record schema id by id.
   *
   * @param datasetId the dataset id
   * @param idRecord the id record
   *
   * @return the string
   */
  @Override
  public String findRecordSchemaIdById(Long datasetId, String idRecord) {
    RecordValue record = recordRepository.findById(idRecord);
    return record.getIdRecordSchema();
  }


  /**
   * Find field schema id by id.
   *
   * @param datasetId the dataset id
   * @param idField the id field
   *
   * @return the string
   */
  @Override
  public String findFieldSchemaIdById(Long datasetId, String idField) {
    FieldValue field = fieldRepository.findById(idField);
    return field.getIdFieldSchema();
  }

  /**
   * Delete temp etl export.
   *
   * @param datasetId the dataset id
   */
  @Override
  @Transactional
  public void deleteTempEtlExport(@DatasetId Long datasetId) {
      final boolean isBigData = dataflowControllerZuul.isBigDataflowDataset(datasetId);
      if (!isBigData) {
          TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
          datasetRepository.removeTempEtlExport(datasetId);
          LOG.info("Removed everything from table temp_etlexport for datasetId {}", datasetId);
      }
  }


  /**
   * Spread data prefill.
   *
   * @param datasetSchema the dataset schema
   * @param originId the origin id
   * @param targetDataset the target dataset
   */
  private void spreadDataPrefill(DataSetSchema datasetSchema, Long originId,
      DataSetMetabase targetDataset) {
    // get tables from schema
    List<TableSchema> listOfTablesFiltered = getTablesFromSchema(datasetSchema, true);
    // get the data from designs datasets
    if (!listOfTablesFiltered.isEmpty()) {
      TenantResolver.setTenantName(String.format(DATASET_ID, originId));
      List<RecordValue> targetRecords = new ArrayList<>();

      // fill the data
      DatasetValue ds = new DatasetValue();
      ds.setId(targetDataset.getId());

      Optional<PartitionDataSetMetabase> datasetPartition =
          partitionDataSetMetabaseRepository.findFirstByIdDataSet_id(targetDataset.getId());
      Long datasetPartitionId = datasetPartition.orElse(new PartitionDataSetMetabase()).getId();
      // attachment values
      List<AttachmentValue> attachments = new ArrayList<>();
      Iterable<AttachmentValue> iterableAttachments = attachmentRepository.findAll();
      iterableAttachments.forEach(attachments::add);
      recordDesingAssignation(targetDataset, originId, targetRecords, datasetPartitionId,
          attachments, listOfTablesFiltered);
      if (!targetRecords.isEmpty()) {
        // save values
        String schema = LiteralConstants.DATASET_PREFIX + targetDataset.getId();
        ConnectionDataVO connectionDataVO =
            recordStoreControllerZuul.getConnectionToDataset(schema);
        TenantResolver.setTenantName(String.format(DATASET_ID, targetDataset.getId()));
        try {
          storeRecords(targetDataset.getId(), targetRecords, connectionDataVO,null);
        } catch (IOException | SQLException e) {
          LOG.error(
              "Error saving the list of records into the dataset {} when executing a prefill data",
              targetDataset.getId());
        }
        // copy attachments too
        if (!attachments.isEmpty()) {
          attachmentRepository.saveAll(attachments);
        }
        fileTreatmentHelper.updateGeometryV2(targetDataset.getId(), datasetSchema);
      }
    }
  }


  /**
   * Creates the lock with signature.
   *
   * @param lockSignature the lock signature
   * @param mapCriteria the map criteria
   * @param userName the user name
   * @throws EEAException the EEA exception
   */
  @Override
  public void createLockWithSignature(LockSignature lockSignature, Map<String, Object> mapCriteria,
      String userName) throws EEAException {
    mapCriteria.put("signature", lockSignature.getValue());
    LockVO lockVO = lockService.findByCriteria(mapCriteria);
    if (lockVO == null) {
      lockService.createLock(new Timestamp(System.currentTimeMillis()), userName, LockType.METHOD,
          mapCriteria);
    }
  }


  /**
   * Record desing assignation.
   *
   * @param targetDataset the target dataset
   * @param originId the origin id
   * @param targetRecords the record design values list
   * @param datasetPartitionId the dataset partition id
   * @param attachments the attachments
   * @param listOfTablesFiltered the list of tables filtered
   */
  private void recordDesingAssignation(DataSetMetabase targetDataset, Long originId,
      List<RecordValue> targetRecords, Long datasetPartitionId, List<AttachmentValue> attachments,
      List<TableSchema> listOfTablesFiltered) {

    Map<String, AttachmentValue> dictionaryIdFieldAttachment = new HashMap<>();
    attachments.forEach(attachment -> {
      if (null != attachment.getFieldValue() && null != attachment.getFieldValue().getId()) {
        dictionaryIdFieldAttachment.put(attachment.getFieldValue().getId(), attachment);
      }
    });

    Long dataProviderId = targetDataset.getDataProviderId();
    final DataProviderVO dataproviderVO =
        null != dataProviderId ? representativeControllerZuul.findDataProviderById(dataProviderId)
            : new DataProviderVO();

    for (TableSchema tableSchema : listOfTablesFiltered) {
      TenantResolver.setTenantName(
          String.format(LiteralConstants.DATASET_FORMAT_NAME, targetDataset.getId()));

      TableValue targetTable =
          tableRepository.findByIdTableSchema(tableSchema.getIdTableSchema().toString());

      TenantResolver
          .setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, originId.toString()));
      if (Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
        LOG.info("Processing Table {} with table schema {} from Dataset {} and Target Dataset {} ",
            tableSchema.getNameTableSchema(), tableSchema.getIdTableSchema(), originId,
            targetDataset.getId());
        processRecordPageWithFixedRecords(dictionaryIdFieldAttachment, targetTable,
            datasetPartitionId, null, targetDataset.getId(), originId, dataproviderVO);
      } else {
        Integer numberOfFieldsInRecord = tableSchema.getRecordSchema().getFieldSchema().size();

        Pageable fieldValuePage = PageRequest.of(0, 1000 * numberOfFieldsInRecord);

        List<FieldValue> pagedFieldValues;
        Map<String, RecordValue> mapTargetRecordValues = new HashMap<>();
        while (!(pagedFieldValues = fieldRepository.findByRecord_IdRecordSchema(
            tableSchema.getRecordSchema().getIdRecordSchema().toString(), fieldValuePage))
                .isEmpty()) {

          processRecordPage(pagedFieldValues, targetRecords, mapTargetRecordValues,
              dictionaryIdFieldAttachment, targetTable, numberOfFieldsInRecord, dataproviderVO,
              datasetPartitionId, null);
          fieldValuePage = fieldValuePage.next();
        }
      }


    }

  }

  /**
   * Process record page.
   *
   * @param pagedFieldValues the paged field values
   * @param targetRecords the target records
   * @param mapTargetRecordValues the map target record values
   * @param dictionaryIdFieldAttachment the dictionary id field attachment
   * @param targetTable the target table
   * @param numberOfFieldsInRecord the number of fields in record
   * @param dataproviderVO the dataprovider VO
   * @param datasetPartitionId the dataset partition id
   * @param dictionaryOriginTargetObjectId the dictionary origin target object id
   */
  // Method invoked from recordDesingAssignation and replaceData methods, reducing duplicated code
  // and Cognitive Complexity
  private void processRecordPage(List<FieldValue> pagedFieldValues, List<RecordValue> targetRecords,
      Map<String, RecordValue> mapTargetRecordValues,
      Map<String, AttachmentValue> dictionaryIdFieldAttachment, TableValue targetTable,
      Integer numberOfFieldsInRecord, DataProviderVO dataproviderVO, Long datasetPartitionId,
      Map<String, String> dictionaryOriginTargetObjectId) {
    // make list of field vaues grouped by their record id. The field values will be set with
    // the taget schemas id so they can be inserted
    pagedFieldValues.stream().forEach(field -> {
      FieldValue auxField = new FieldValue();
      auxField.setValue(field.getValue());
      String targetIdRecordSchema = null;

      if (null == dictionaryOriginTargetObjectId) {// called from recordDesingAssignation
        auxField.setIdFieldSchema(field.getIdFieldSchema());
        targetIdRecordSchema = field.getRecord().getIdRecordSchema();
      } else {// called from replaceData
        auxField.setIdFieldSchema(dictionaryOriginTargetObjectId.get(field.getIdFieldSchema()));
        // transform the grouping record in the target one. Do it only once
        targetIdRecordSchema =
            dictionaryOriginTargetObjectId.get(field.getRecord().getIdRecordSchema());
      }

      auxField.setType(field.getType());

      String originRecordId = field.getRecord().getId();
      if (!mapTargetRecordValues.containsKey(originRecordId)) {

        RecordValue targetRecordValue = new RecordValue();
        if (null != dataproviderVO) { // called from recordDesingAssignation
          targetRecordValue.setDataProviderCode(dataproviderVO.getCode());
        }
        targetRecordValue.setDatasetPartitionId(datasetPartitionId);
        targetRecordValue.setIdRecordSchema(targetIdRecordSchema);
        targetRecordValue.setTableValue(targetTable);
        targetRecordValue.setFields(new ArrayList<>());
        // using temporary recordId as grouping criteria, then it will be removed before giving
        // back
        mapTargetRecordValues.put(originRecordId, targetRecordValue);
        targetRecords.add(targetRecordValue);
      }

      auxField.setRecord(mapTargetRecordValues.get(originRecordId));

      if (DataType.ATTACHMENT.equals(field.getType())
          && dictionaryIdFieldAttachment.containsKey(field.getId())) {
        dictionaryIdFieldAttachment.get(field.getId()).setFieldValue(auxField);
        dictionaryIdFieldAttachment.get(field.getId()).setId(null);

      }
      auxField.setGeometry(field.getGeometry());
      mapTargetRecordValues.get(originRecordId).getFields().add(auxField);
      // when the record has reached the number of fields per record then remove from the map to
      // avoid rehashing
      if (mapTargetRecordValues.get(originRecordId).getFields().size() == numberOfFieldsInRecord) {
        mapTargetRecordValues.remove(originRecordId);
      }
    });
  }



  /**
   * Gets the tables from schema.
   *
   * @param schema the schema
   * @param prefillChecked the prefill checked
   * @return the tables from schema
   */
  private List<TableSchema> getTablesFromSchema(DataSetSchema schema, Boolean prefillChecked) {
    List<TableSchema> listOfTables = schema.getTableSchemas();
    List<TableSchema> listOfTablesFiltered = new ArrayList<>();
    for (TableSchema desingTableToPrefill : listOfTables) {
      if (Boolean.TRUE.equals(desingTableToPrefill.getToPrefill())
          || Boolean.FALSE.equals(prefillChecked)) {
        listOfTablesFiltered.add(desingTableToPrefill);
      }
    }
    return listOfTablesFiltered;
  }

  /**
   * Gets the dataflow.
   *
   * @param idDataset the id dataset
   *
   * @return the dataflow
   */
  private DataFlowVO getDataflow(Long idDataset) {
    // Get the dataFlowId from the metabase
    Long dataflowId = getDataFlowIdById(idDataset);
    // get de dataflow
    return dataflowControllerZuul.getMetabaseById(dataflowId);
  }

  /**
   * Retrieve validations.
   *
   * @param recordVOs the record V os
   */
  private void retrieveValidations(List<RecordVO> recordVOs) {
    // retrieve validations to set them into the final result
    List<String> recordIds = recordVOs.stream().map(RecordVO::getId).collect(Collectors.toList());
    Map<String, List<FieldValidation>> fieldValidations = this.getFieldValidations(recordIds);
    Map<String, List<RecordValidation>> recordValidations = this.getRecordValidations(recordIds);
    recordVOs.stream().forEach(record -> {
      record.getFields().parallelStream().forEach(field -> {
        List<FieldValidationVO> validations =
            fieldValidationMapper.entityListToClass(fieldValidations.get(field.getId()));
        field.setFieldValidations(validations);
        if (null != validations && !validations.isEmpty()) {
          field.setLevelError(
              validations.stream().map(validation -> validation.getValidation().getLevelError())
                  .filter(error -> error.equals(ErrorTypeEnum.ERROR)).findFirst()
                  .orElse(ErrorTypeEnum.WARNING));
        }
      });

      List<RecordValidationVO> validations =
          recordValidationMapper.entityListToClass(recordValidations.get(record.getId()));
      record.setRecordValidations(validations);
      if (null != validations && !validations.isEmpty()) {
        record.setLevelError(
            validations.stream().map(validation -> validation.getValidation().getLevelError())
                .filter(error -> error.equals(ErrorTypeEnum.ERROR)).findFirst()
                .orElse(ErrorTypeEnum.WARNING));
      }
    });
  }

  /**
   * Calculate pageable.
   *
   * @param pageable the pageable
   * @param totalRecords the total records
   *
   * @return the pageable
   */
  private Pageable calculatePageable(Pageable pageable, Long totalRecords) {
    if (pageable == null && totalRecords > 0) {
      pageable = PageRequest.of(0, totalRecords.intValue());
    }
    return pageable;
  }

  /**
   * Calculated errors and records to see.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @param pageable the pageable
   * @param fields the fields
   * @param levelError the level error
   * @param commonShortFields the common short fields
   * @param mapFields the map fields
   * @param sortFieldsArray the sort fields array
   * @param newFields the new fields
   * @param result the result
   * @param idRules the id rules
   * @param fieldSchema the field schema
   * @param fieldValue the field value
   *
   * @return the table VO
   */
  private TableVO calculatedErrorsAndRecordsToSee(final Long datasetId, final String idTableSchema,
      Pageable pageable, final String fields, ErrorTypeEnum[] levelError,
      List<String> commonShortFields, Map<String, Integer> mapFields,
      List<SortField> sortFieldsArray, SortField[] newFields, TableVO result, String[] idRules,
      String fieldSchema, String fieldValue) {
    List<RecordValue> records;
    if (null == fields && (null == levelError || levelError.length == 5)
        && (idRules == null || idRules.length == 0) && fieldSchema == null && fieldValue == null) {
      records = recordRepository.findByTableValueNoOrder(idTableSchema, pageable);
      List<RecordVO> recordVOs = recordNoValidationMapper.entityListToClass(records);
      spatialDataHandling.transformSpatialFields(recordVOs);
      result.setTotalFilteredRecords(0L);
      result.setRecords(recordVOs);
    } else {
      result = fieldsMap(datasetId, idTableSchema, pageable, fields, levelError, commonShortFields,
          mapFields, sortFieldsArray, newFields, idRules, fieldSchema, fieldValue);
    }
    return result;
  }

  /**
   * Fields map.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @param pageable the pageable
   * @param fields the fields
   * @param levelError the level error
   * @param commonShortFields the common short fields
   * @param mapFields the map fields
   * @param sortFieldsArray the sort fields array
   * @param newFields the new fields
   * @param idRules the id rules
   * @param fieldSchema the field schema
   * @param fieldValue the field value
   *
   * @return the table VO
   */
  private TableVO fieldsMap(final Long datasetId, final String idTableSchema, Pageable pageable,
      final String fields, ErrorTypeEnum[] levelError, List<String> commonShortFields,
      Map<String, Integer> mapFields, List<SortField> sortFieldsArray, SortField[] newFields,
      String[] idRules, String fieldSchema, String fieldValue) {
    TableVO result;
    if (null != fields) {

      String[] pairs = fields.split(",");
      for (int i = 0; i < pairs.length; i++) {
        String pair = pairs[i];
        String[] keyValue = pair.split(":");
        mapFields.put(keyValue[0], Integer.valueOf(keyValue[1]));
        commonShortFields.add(keyValue[0]);
      }

      for (String nameField : commonShortFields) {
        FieldValue typefield = fieldRepository.findFirstTypeByIdFieldSchema(nameField);
        SortField sortField = new SortField();
        sortField.setFieldName(nameField);
        sortField.setAsc(mapFields.get(nameField) == 1);
        if (null == typefield) {
          sortField.setTypefield(DataType.TEXT);
        } else {
          sortField.setTypefield(typefield.getType());
        }

        sortFieldsArray.add(sortField);
      }
      newFields = sortFieldsArray.stream().toArray(SortField[]::new);
    }

    ExportFilterVO filters = new ExportFilterVO();
    filters.setFieldValue(fieldValue);
    result = recordRepository.findByTableValueWithOrder(datasetId, idTableSchema,
        Arrays.asList(levelError), pageable, idRules != null ? Arrays.asList(idRules) : null,
        fieldSchema, filters, false ,newFields);
    return result;
  }



  /**
   * Process table stats.
   *
   * @param tableValue the table value
   * @param datasetId the dataset id
   * @param mapIdNameDatasetSchema the map id name dataset schema
   *
   * @return the list
   */
  private List<Statistics> processTableStats(final TableValue tableValue, final Long datasetId,
      final Map<String, String> mapIdNameDatasetSchema) {
    // Find record ids with errors
    TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));

    Long errorRecords =
        recordValidationRepository.countRecordIdFromRecordWithErrors(tableValue.getIdTableSchema());
    int pageCountErrorRecords = (errorRecords.intValue() + NUMBER_ERROR_RETRIEVING_STATS - 1)
        / NUMBER_ERROR_RETRIEVING_STATS;
    List<IDError> recordIdsFromRecordWithValidationBlocker = new ArrayList<>();
    for (int i = 0; i < pageCountErrorRecords; i++) {
      Pageable pageable = PageRequest.of(i, NUMBER_ERROR_RETRIEVING_STATS);
      recordIdsFromRecordWithValidationBlocker.addAll(
          recordValidationRepository.findRecordIdFromRecordWithValidationsByLevelError(datasetId,
              tableValue.getIdTableSchema(), pageable));
    }

    Long errorFields =
        recordValidationRepository.countRecordIdFromFieldWithErrors(tableValue.getIdTableSchema());
    int pageCountErrorFields = (errorFields.intValue() + NUMBER_ERROR_RETRIEVING_STATS - 1)
        / NUMBER_ERROR_RETRIEVING_STATS;
    List<IDError> recordIdsFromFieldWithValidationBlocker = new ArrayList<>();
    for (int i = 0; i < pageCountErrorFields; i++) {
      Pageable pageable = PageRequest.of(i, NUMBER_ERROR_RETRIEVING_STATS);
      recordIdsFromFieldWithValidationBlocker.addAll(
          recordValidationRepository.findRecordIdFromFieldWithValidationsByLevelError(datasetId,
              tableValue.getIdTableSchema(), pageable));
    }

    Set<String> idsBlockers = new HashSet<>();
    Set<String> idsErrors = new HashSet<>();
    Set<String> idsWarnings = new HashSet<>();
    Set<String> idsInfos = new HashSet<>();
    // Sort errors by criticality
    recordIdsFromRecordWithValidationBlocker.stream().forEach(keyset -> {
      filterErrors(idsBlockers, idsErrors, idsWarnings, idsInfos, keyset);
    });
    recordIdsFromFieldWithValidationBlocker.stream().forEach(keyset -> {
      filterErrors(idsBlockers, idsErrors, idsWarnings, idsInfos, keyset);
    });

    idsErrors.removeAll(idsBlockers);
    idsWarnings.removeAll(idsBlockers);
    idsWarnings.removeAll(idsErrors);
    idsInfos.removeAll(idsBlockers);
    idsInfos.removeAll(idsErrors);
    idsInfos.removeAll(idsWarnings);

    Long totalRecordsWithBlockers = Long.valueOf(idsBlockers.size());
    Long totalRecordsWithErrors = Long.valueOf(idsErrors.size());
    Long totalRecordsWithWarnings = Long.valueOf(idsWarnings.size());
    Long totalRecordsWithInfos = Long.valueOf(idsInfos.size());

    List<Statistics> stats = new ArrayList<>();
    Long countRecords = tableRepository.countRecordsByIdTableSchema(tableValue.getIdTableSchema());

    Long totalTableErrors =
        totalRecordsWithBlockers + totalRecordsWithErrors + totalRecordsWithWarnings
            + totalRecordsWithInfos + tableValue.getTableValidations().size();
    // Fill different stats
    String tableSchemaId = tableValue.getIdTableSchema();
    stats.add(fillStat(datasetId, tableSchemaId, "idTableSchema", tableValue.getIdTableSchema()));
    stats.add(fillStat(datasetId, tableSchemaId, "nameTableSchema",
        mapIdNameDatasetSchema.get(tableSchemaId)));
    stats.add(fillStat(datasetId, tableSchemaId, "totalErrors", totalTableErrors.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecords", countRecords.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithBlockers",
        totalRecordsWithBlockers.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithErrors",
        totalRecordsWithErrors.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithWarnings",
        totalRecordsWithWarnings.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithInfos",
        totalRecordsWithInfos.toString()));

    Statistics statsTableErrors = new Statistics();
    statsTableErrors.setIdTableSchema(tableSchemaId);
    statsTableErrors.setStatName("tableErrors");
    ReportingDataset reporting = new ReportingDataset();
    reporting.setId(datasetId);
    statsTableErrors.setDataset(reporting);
    if (tableValue.getTableValidations() != null && !tableValue.getTableValidations().isEmpty()) {
      statsTableErrors.setValue("true");
    } else {
      statsTableErrors.setValue(String.valueOf(totalTableErrors > 0));
    }

    stats.add(statsTableErrors);

    return stats;
  }

  private List<Statistics> processTableStatsDL(final TableSchema tableSchema, final DataSetMetabase dataset) {
    Long datasetId = dataset.getId();
    List<Statistics> stats = new ArrayList<>();
    S3PathResolver s3PathResolver = new S3PathResolver(dataset.getDataflowId(), dataset.getDataProviderId()!=null ? dataset.getDataProviderId() : 0, datasetId, tableSchema.getNameTableSchema());

    Long totalRecords = 0L;
    Long totalRecordsWithBlockers = 0L;
    Long totalRecordsWithErrors = 0L;
    Long totalRecordsWithWarnings = 0L;
    Long totalRecordsWithInfos = 0L;
    Long tableErrors = 0L;
    if (s3Helper.checkFolderExist(s3PathResolver, S3_TABLE_NAME_FOLDER_PATH)) {
      totalRecords = dremioJdbcTemplate.queryForObject(s3Helper.buildRecordsCountQuery(s3PathResolver), Long.class);
    }
    if (s3Helper.checkFolderExist(s3PathResolver, S3_VALIDATION_TABLE_PATH)) {
      StringBuilder validationQuery = new StringBuilder();
      S3PathResolver validationPathResolver = new S3PathResolver(dataset.getDataflowId(), dataset.getDataProviderId()!=null ? dataset.getDataProviderId() : 0, datasetId, S3_VALIDATION);
      validationQuery.append("select count(distinct record_id) from ").append(s3Service.getTableAsFolderQueryPath(validationPathResolver, S3_TABLE_AS_FOLDER_QUERY_PATH)).append(" where table_name='")
              .append(tableSchema.getNameTableSchema()).append("'");
      totalRecordsWithBlockers = dremioJdbcTemplate.queryForObject(validationQuery+" and validation_level='BLOCKER'", Long.class);
      totalRecordsWithErrors = dremioJdbcTemplate.queryForObject(validationQuery+" and validation_level='ERROR'", Long.class);
      totalRecordsWithWarnings = dremioJdbcTemplate.queryForObject(validationQuery+" and validation_level='WARNING'", Long.class);
      totalRecordsWithInfos = dremioJdbcTemplate.queryForObject(validationQuery+" and validation_level='INFO'", Long.class);
      tableErrors = dremioJdbcTemplate.queryForObject(s3Helper.buildRecordsCountQuery(validationPathResolver)+" where table_name='"+tableSchema.getNameTableSchema()+"' and validation_area='TABLE'", Long.class);
    }

    Long totalTableErrors = totalRecordsWithBlockers + totalRecordsWithErrors + totalRecordsWithWarnings + totalRecordsWithInfos + tableErrors;
    // Fill different stats
    String tableSchemaId = tableSchema.getIdTableSchema().toString();
    stats.add(fillStat(datasetId, tableSchemaId, "idTableSchema", tableSchemaId));
    stats.add(fillStat(datasetId, tableSchemaId, "nameTableSchema", tableSchema.getNameTableSchema()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalErrors", totalTableErrors.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecords", totalRecords.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithBlockers", totalRecordsWithBlockers.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithErrors", totalRecordsWithErrors.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithWarnings", totalRecordsWithWarnings.toString()));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithInfos", totalRecordsWithInfos.toString()));

    Statistics statsTableErrors = new Statistics();
    statsTableErrors.setIdTableSchema(tableSchemaId);
    statsTableErrors.setStatName("tableErrors");
    ReportingDataset reporting = new ReportingDataset();
    reporting.setId(datasetId);
    statsTableErrors.setDataset(reporting);
    if (tableErrors>0) {
      statsTableErrors.setValue("true");
    } else {
      statsTableErrors.setValue(String.valueOf(totalTableErrors > 0));
    }

    stats.add(statsTableErrors);

    return stats;
  }

  /**
   * Filter errors.
   *
   * @param idsBlockers the ids blockers
   * @param idsErrors the ids errors
   * @param idsWarnings the ids warnings
   * @param idsInfos the ids infos
   * @param keyset the keyset
   */
  private void filterErrors(Set<String> idsBlockers, Set<String> idsErrors, Set<String> idsWarnings,
      Set<String> idsInfos, IDError keyset) {
    switch (keyset.getLevelError()) {
      case "BLOCKER":
        idsBlockers.add(keyset.getId());
        break;
      case "ERROR":
        idsErrors.add(keyset.getId());
        break;
      case "WARNING":
        idsWarnings.add(keyset.getId());
        break;
      case "INFO":
        idsInfos.add(keyset.getId());
        break;
      default:
    }
  }

  /**
   * Fill stat.
   *
   * @param idDataset the id dataset
   * @param idTableSchema the id table schema
   * @param statName the stat name
   * @param value the value
   *
   * @return the statistics
   */
  private Statistics fillStat(Long idDataset, String idTableSchema, String statName, String value) {

    Statistics stat = new Statistics();
    ReportingDataset reporting = new ReportingDataset();
    reporting.setId(idDataset);
    stat.setDataset(reporting);
    stat.setIdTableSchema(idTableSchema);
    stat.setStatName(statName);
    stat.setValue(value);

    return stat;
  }

  /**
   * Gets the field validations.
   *
   * @param recordIds the record ids
   *
   * @return the field validations
   */
  private Map<String, List<FieldValidation>> getFieldValidations(final List<String> recordIds) {
    List<FieldValidation> fieldValidations =
        this.fieldValidationRepository.findByFieldValue_RecordIdIn(recordIds);

    Map<String, List<FieldValidation>> result = new HashMap<>();

    fieldValidations.stream().forEach(fieldValidation -> {
      if (!result.containsKey(fieldValidation.getFieldValue().getId())) {
        result.put(fieldValidation.getFieldValue().getId(), new ArrayList<>());
      }
      result.get(fieldValidation.getFieldValue().getId()).add(fieldValidation);
    });

    return result;
  }

  /**
   * Gets the record validations.
   *
   * @param recordIds the record ids
   *
   * @return the record validations
   */
  private Map<String, List<RecordValidation>> getRecordValidations(final List<String> recordIds) {

    List<RecordValidation> recordValidations =
        this.recordValidationRepository.findByRecordValueIdIn(recordIds);

    Map<String, List<RecordValidation>> result = new HashMap<>();

    recordValidations.stream().forEach(recordValidation -> {
      if (!result.containsKey(recordValidation.getRecordValue().getId())) {
        result.put(recordValidation.getRecordValue().getId(), new ArrayList<>());
      }
      result.get(recordValidation.getRecordValue().getId()).add(recordValidation);
    });

    return result;
  }

  /**
   * Table for read only.
   *
   * @param objectId the object id
   * @param readOnly the read only
   * @param schema the schema
   *
   * @return the boolean
   */
  private Boolean tableForReadOnly(String objectId, Boolean readOnly, DataSetSchema schema) {
    for (TableSchema tableSchema : schema.getTableSchemas()) {
      if (objectId.equals(tableSchema.getIdTableSchema().toString())
          && Boolean.TRUE.equals(tableSchema.getReadOnly())) {
        readOnly = true;
        break;
      }
    }
    return readOnly;
  }

  /**
   * Table for fixed number of records.
   *
   * @param objectId the object id
   * @param fixedNumber the fixed number
   * @param schema the schema
   *
   * @return the boolean
   */
  private Boolean tableForFixedNumberOfRecords(String objectId, Boolean fixedNumber,
      DataSetSchema schema) {
    for (TableSchema tableSchema : schema.getTableSchemas()) {
      if (objectId.equals(tableSchema.getIdTableSchema().toString())
          && Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
        fixedNumber = true;
        break;
      }
    }
    return fixedNumber;
  }

  /**
   * Record for read only.
   *
   * @param objectId the object id
   * @param readOnly the read only
   * @param schema the schema
   *
   * @return the boolean
   */
  private Boolean recordForReadOnly(String objectId, Boolean readOnly, DataSetSchema schema) {
    for (TableSchema tableSchema : schema.getTableSchemas()) {
      if (objectId.equals(tableSchema.getRecordSchema().getIdRecordSchema().toString())
          && Boolean.TRUE.equals(tableSchema.getReadOnly())) {
        readOnly = true;
        break;
      }
    }
    return readOnly;
  }


  /**
   * Record for fixed number of records.
   *
   * @param objectId the object id
   * @param fixedNumber the fixed number
   * @param schema the schema
   *
   * @return the boolean
   */
  private Boolean recordForFixedNumberOfRecords(String objectId, Boolean fixedNumber,
      DataSetSchema schema) {
    for (TableSchema tableSchema : schema.getTableSchemas()) {
      if (objectId.equals(tableSchema.getRecordSchema().getIdRecordSchema().toString())
          && Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
        fixedNumber = true;
        break;
      }
    }
    return fixedNumber;
  }


  /**
   * Field for read only.
   *
   * @param objectId the object id
   * @param readOnly the read only
   * @param schema the schema
   *
   * @return the boolean
   */
  private Boolean fieldForReadOnly(String objectId, Boolean readOnly, DataSetSchema schema) {
    for (TableSchema tableSchema : schema.getTableSchemas()) {
      for (FieldSchema fieldSchema : tableSchema.getRecordSchema().getFieldSchema()) {
        if (objectId.equals(fieldSchema.getIdFieldSchema().toString())
            && Boolean.TRUE.equals(tableSchema.getReadOnly())) {
          readOnly = true;
          break;
        }
      }
    }
    return readOnly;
  }



  /**
   * Process record page with fixed records.
   *
   * @param dictionaryIdFieldAttachment the dictionary id field attachment
   * @param targetTable the target table
   * @param datasetPartitionId the dataset partition id
   * @param dictionaryOriginTargetObjectId the dictionary origin target object id
   * @param targetDatasetId the target dataset id
   * @param originDatasetId the origin dataset id
   * @param dataproviderVO the dataprovider VO
   */
  private void processRecordPageWithFixedRecords(
      Map<String, AttachmentValue> dictionaryIdFieldAttachment, TableValue targetTable,
      Long datasetPartitionId, Map<String, String> dictionaryOriginTargetObjectId,
      Long targetDatasetId, Long originDatasetId, DataProviderVO dataproviderVO) {
    try {
      List<RecordValue> auxRecords = new ArrayList<>();
      ExportFilterVO filters = new ExportFilterVO();
      for (RecordValue record : recordRepository.findOrderedNativeRecord(targetTable.getId(),
          originDatasetId, null, filters)) {
        RecordValue recordAux = new RecordValue();
        BeanUtils.copyProperties(recordAux, record);
        recordAux.setId(null);
        recordAux.setTableValue(targetTable);
        recordAux.setDatasetPartitionId(datasetPartitionId);
        if (dictionaryOriginTargetObjectId != null) {
          recordAux
              .setIdRecordSchema(dictionaryOriginTargetObjectId.get(recordAux.getIdRecordSchema()));
        }
        if (null != dataproviderVO) {
          recordAux.setDataProviderCode(dataproviderVO.getCode());
        }
        List<FieldValue> fields = new ArrayList<>();
        for (FieldValue field : record.getFields() != null ? record.getFields()
            : new ArrayList<FieldValue>()) {
          FieldValue fieldAux = new FieldValue();
          BeanUtils.copyProperties(fieldAux, field);
          if (dictionaryOriginTargetObjectId != null) {
            fieldAux.setIdFieldSchema(dictionaryOriginTargetObjectId.get(field.getIdFieldSchema()));
          }
          if (DataType.ATTACHMENT.equals(field.getType())
              && dictionaryIdFieldAttachment.containsKey(field.getId())) {
            dictionaryIdFieldAttachment.get(field.getId()).setFieldValue(field);
            dictionaryIdFieldAttachment.get(field.getId()).setId(null);
          }
          fieldAux.setId(null);
          fieldAux.setRecord(recordAux);
          fields.add(fieldAux);
        }
        recordAux.setFields(fields);
        auxRecords.add(recordAux);
      }
      TenantResolver
          .setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, targetDatasetId));
      saveAllRecords(auxRecords);
    } catch (IllegalAccessException | InvocationTargetException e) {
      LOG.error("error processing records with dataset origin: {}", originDatasetId, e);
    }

  }

  /**
   * Save all records.
   *
   * @param auxRecords the aux records
   */
  @Transactional
  public void saveAllRecords(List<RecordValue> auxRecords) {
    recordRepository.saveAll(auxRecords);
  }

  /**
   * Creates the records.
   *
   * @param datasetId the dataset id
   * @param dataProviderCode the data provider code
   * @param recordVOs the record V os
   * @param datasetType the dataset type
   * @param tableSchema the table schema
   *
   * @return the list
   */
  private List<RecordValue> createRecords(Long datasetId, String dataProviderCode,
      List<RecordVO> recordVOs, DatasetTypeEnum datasetType, TableSchema tableSchema) {

    String tableSchemaId = tableSchema.getIdTableSchema().toString();
    Long datasetPartitionId =
        partitionDataSetMetabaseRepository.findFirstByIdDataSet_idAndUsername(datasetId, USER)
            .orElse(new PartitionDataSetMetabase()).getId();

    DatasetValue dataset = new DatasetValue();
    dataset.setId(datasetId);

    TableValue tableValue = new TableValue();
    tableValue.setId(tableRepository.findIdByIdTableSchema(tableSchemaId));
    tableValue.setDatasetId(dataset);

    List<RecordValue> recordValues = new ArrayList<>();

    //used for auto increment field and multiple records
    Map<String, String> previousFieldSchemaAndValueMap = new HashMap<>();
    String previousValue = "";
    // Rebuild each record to ensure it contains proper fields
    for (RecordVO recordVO : recordVOs) {
      List<FieldVO> fieldVOs = recordVO.getFields();
      List<FieldValue> fieldValues = new ArrayList<>();

      RecordValue recordValue = new RecordValue();
      recordValue.setDataProviderCode(dataProviderCode);
      recordValue.setDatasetPartitionId(datasetPartitionId);
      recordValue.setTableValue(tableValue);
      recordValue.setFields(fieldValues);
      recordValue.setIdRecordSchema(tableSchema.getRecordSchema().getIdRecordSchema().toString());
      recordValues.add(recordValue);

      for (FieldSchema fieldSchema : tableSchema.getRecordSchema().getFieldSchema()) {
        FieldValue fieldValue = new FieldValue();
        fieldValue.setIdFieldSchema(fieldSchema.getIdFieldSchema().toString());
        fieldValue.setType(fieldSchema.getType());
        String value = filterFieldValue(fieldSchema, datasetType, fieldVOs, previousFieldSchemaAndValueMap);
        previousFieldSchemaAndValueMap.put(fieldSchema.getIdFieldSchema().toString(), value);
        fieldValue.setValue(value);
        fieldValue.setRecord(recordValue);
        fieldValues.add(fieldValue);
      }
    }
    LOG.info("PaM group save: Created {} records for datasetId {}", recordValues.size(), datasetId);
    return recordValues;
  }

  /**
   * Filter field value.
   *
   * @param fieldSchema the field schema
   * @param datasetType the dataset type
   * @param fieldVOs the field V os
   * @param previousFieldSchemaAndValueMap the map to use for auto increment
   *
   * @return the string
   */
  private String filterFieldValue(FieldSchema fieldSchema, DatasetTypeEnum datasetType,
      List<FieldVO> fieldVOs, Map<String, String> previousFieldSchemaAndValueMap) {

    String value = "";
    String fieldSchemaId = fieldSchema.getIdFieldSchema().toString();
    DataType dataType = fieldSchema.getType();

    // Skip if write is not allowed
    if (Boolean.TRUE.equals(fieldSchema.getReadOnly())
        && !DatasetTypeEnum.DESIGN.equals(datasetType)) {
      return value;
    }

    // Find the fieldVO with the fieldSchemaId if exists
    for (FieldVO fieldVO : fieldVOs) {
      if (fieldSchemaId.equals(fieldVO.getIdFieldSchema())) {
        if (BooleanUtils.isTrue(fieldVO.getAutoIncrement())) {
          //set up autoincrement value
          Long autoIncrementValue;
          if(StringUtils.isNotBlank(previousFieldSchemaAndValueMap.get(fieldVO.getIdFieldSchema()))){
            //if there are multiple records being inserted get the new value from the previous one and increment it
            autoIncrementValue = Long.valueOf(previousFieldSchemaAndValueMap.get(fieldVO.getIdFieldSchema())) + 1;
          }
          else{
            Optional<FieldValue> lastFieldValueInserted =  fieldRepository.findMaxValueByIdFieldSchema(fieldVO.getIdFieldSchema());
            autoIncrementValue = (lastFieldValueInserted.isPresent()) ? Long.valueOf(lastFieldValueInserted.get().getValue()) + 1 : 1L;
          }
          value = String.valueOf(autoIncrementValue);
        } else {
          if (null != fieldVO.getValue()) {
            value = fieldVO.getValue();

            // Sort values if there are multiple
            if (DataType.MULTISELECT_CODELIST.equals(dataType)
                    || (DataType.LINK.equals(dataType) || DataType.EXTERNAL_LINK.equals(dataType)
                    && Boolean.TRUE.equals(fieldSchema.getPkHasMultipleValues()))) {
              String[] values = value.trim().split("\\s*;\\s*");
              Arrays.sort(values);
              value = Arrays.stream(values).collect(Collectors.joining("; "));
            }
          }
        }
        fieldVOs.remove(fieldVO);
        break;
      }
    }

    // Cut string value to maximum length
    switch (dataType) {
      case POINT:
        break;
      case LINESTRING:
        break;
      case POLYGON:
        break;
      case MULTIPOINT:
        break;
      case MULTILINESTRING:
        break;
      case MULTIPOLYGON:
        break;
      case GEOMETRYCOLLECTION:
        break;
      default:
        if (value.length() >= fieldMaxLength) {
          value = value.substring(0, fieldMaxLength);
        }
    }

    return value;
  }

  /**
   * Gets the dataset type, if it's a design, reporting, datacollection or eudataset .
   *
   * @param datasetId the dataset id
   *
   * @return the dataset type
   */
  @Override
  @Cacheable(value = "datasetType", key = "#datasetId")
  public DatasetTypeEnum getDatasetType(Long datasetId) {
    DatasetTypeEnum type = null;
    if (reportingDatasetRepository.existsById(datasetId)) {
      type = DatasetTypeEnum.REPORTING;
    } else if (designDatasetRepository.existsById(datasetId)) {
      type = DatasetTypeEnum.DESIGN;
    } else if (testDatasetRepository.existsById(datasetId)) {
      type = DatasetTypeEnum.TEST;
    } else if (referenceDatasetRepository.existsById(datasetId)) {
      type = DatasetTypeEnum.REFERENCE;
    } else if (dataCollectionRepository.existsById(datasetId)) {
      type = DatasetTypeEnum.COLLECTION;
    } else if (dataSetMetabaseRepository.existsById(datasetId)) {
      type = DatasetTypeEnum.EUDATASET;
    }

    return type;
  }

  /**
   * Update cascade PK.
   *
   * @param recordValueId the record value id
   * @param fieldValues the field values
   *
   * @throws EEAException the EEA exception
   */
  private void updateCascadePK(final String recordValueId, final List<FieldValue> fieldValues)
      throws EEAException {

    // we took recordValue to take more information necesary to calculate pk
    RecordValue record = recordRepository.findById(recordValueId);

    // we bring the schema
    Document recordSchemaDocument = schemasRepository.findRecordSchema(
        record.getTableValue().getDatasetId().getIdDatasetSchema(),
        record.getTableValue().getIdTableSchema());
    // get fks to delete
    if (null != recordSchemaDocument) {
      List<?> fieldSchemasList =
          (ArrayList<?>) recordSchemaDocument.get(LiteralConstants.FIELD_SCHEMAS);

      Document fieldSchemaDocument = null;
      String idListOfSinglePamsField = null;
      for (Object document : fieldSchemasList) {
        if (((Document) document).get(LiteralConstants.PK) != null
            && ((Document) document).getBoolean(LiteralConstants.PK)) {
          fieldSchemaDocument = (Document) document;
        }
        if (((Document) document).get(HEADER_NAME) != null
            && ((Document) document).getString(HEADER_NAME).equals("ListOfSinglePams")) {
          idListOfSinglePamsField = ((Document) document).get("_id").toString();
        }
      }
      // we look if the record to update have any pk
      if (null != fieldSchemaDocument) {
        updatePKsValues(fieldValues, fieldSchemaDocument, idListOfSinglePamsField);
      }
    }
  }

  /**
   * Update Pks values in cascade when we update the id.
   *
   * @param fieldValues the field values
   * @param fieldSchemaDocument the field schema document
   * @param idListOfSinglePamsField the id list of single pams field
   *
   * @throws EEAException the EEA exception
   */
  private void updatePKsValues(final List<FieldValue> fieldValues, Document fieldSchemaDocument,
      String idListOfSinglePamsField) throws EEAException {
    // we took the both fields, database and filled in new record
    String idFieldSchema = fieldSchemaDocument.get(LiteralConstants.ID).toString();
    FieldValue fieldValueInRecord = fieldValues.stream()
        .filter(field -> field.getIdFieldSchema().equals(idFieldSchema)).findFirst().orElse(null);

    // we find if exist for this pk the same value in pk(in another field) and throw a error if
    // exist
    if (null != fieldValueInRecord) {
      FieldValue fieldValueDatabaseEquals = fieldRepository.findOneByIdFieldSchemaAndValue(
          fieldValueInRecord.getIdFieldSchema(), fieldValueInRecord.getValue());

      if (null != fieldValueDatabaseEquals
          && !fieldValueDatabaseEquals.getId().equalsIgnoreCase(fieldValueInRecord.getId())) {
        throw new EEAException(
            String.format(EEAErrorMessage.PK_ID_ALREADY_EXIST, fieldValueInRecord.getValue()));
      }
      FieldValue fieldValueDatabase = fieldRepository.findById(fieldValueInRecord.getId());
      // we compare if that value is diferent, if not we ignore the pk cascade
      PkCatalogueSchema pkCatalogueSchema =
          pkCatalogueRepository.findByIdPk(new ObjectId(idFieldSchema));
      if (null != pkCatalogueSchema && null != pkCatalogueSchema.getReferenced()) {
        List<String> referenced = pkCatalogueSchema.getReferenced().stream().map(ObjectId::toString)
            .collect(Collectors.toList());
        List<FieldValue> fieldsValues = fieldRepository.findByIdFieldSchemaIn(referenced);
        // we save if the data are the same th
        fieldsValues.stream().forEach(fieldValuePkOtherTable -> {
          if (fieldValueDatabase.getValue().equalsIgnoreCase(fieldValuePkOtherTable.getValue())) {
            fieldValuePkOtherTable.setValue(fieldValueInRecord.getValue());
            fieldRepository.saveValue(fieldValuePkOtherTable.getId(),
                fieldValuePkOtherTable.getValue());
          }
        });
      }
      // we call pams service
      paMService.updateGroups(idListOfSinglePamsField, fieldValueDatabase, fieldValueInRecord);
    }
  }

  /**
   * Field value update PK. we change in cascade when we update a pk value
   *
   * @param fieldValueVO the field value VO
   * @param fieldSchemaDocument the field schema document
   * @param datasetSchemaId the dataset schema id
   *
   * @throws EEAException the EEA exception
   */
  private void fieldValueUpdatePK(final FieldVO fieldValueVO, final Document fieldSchemaDocument,
      final String datasetSchemaId) throws EEAException {

    // we find if exist for this pk the same value in pk and throw a error if exist
    FieldValue fieldValueDatabaseEquals = fieldRepository
        .findOneByIdFieldSchemaAndValue(fieldValueVO.getIdFieldSchema(), fieldValueVO.getValue());
    if (null != fieldValueDatabaseEquals
        && !fieldValueDatabaseEquals.getId().equalsIgnoreCase(fieldValueVO.getId())) {
      throw new EEAException(
          String.format(EEAErrorMessage.PK_ID_ALREADY_EXIST, fieldValueVO.getValue()));
    }
    // we took fieldValue to take more information necesary to calculate pk
    FieldValue fieldValue = fieldRepository.findById(fieldValueVO.getId());

    // we bring the schema
    Document recordSchemaDocument = schemasRepository.findRecordSchema(datasetSchemaId,
        fieldValue.getRecord().getTableValue().getIdTableSchema());
    // get fks to delete
    if (null != recordSchemaDocument) {
      List<Document> fieldSchemasList =
          (ArrayList) recordSchemaDocument.get(LiteralConstants.FIELD_SCHEMAS);

      String idFieldSchema = fieldSchemaDocument.get(LiteralConstants.ID).toString();
      PkCatalogueSchema pkCatalogueSchema =
          pkCatalogueRepository.findByIdPk(new ObjectId(idFieldSchema));

      if (null != pkCatalogueSchema && null != pkCatalogueSchema.getReferenced()) {
        List<String> referenced = pkCatalogueSchema.getReferenced().stream().map(ObjectId::toString)
            .collect(Collectors.toList());
        // we update the rest of pk
        List<FieldValue> fieldsValues = fieldRepository.findByIdFieldSchemaIn(referenced);
        fieldsValues.stream().forEach(fieldValuePkOtherTable -> {
          if (fieldValue.getValue().equalsIgnoreCase(fieldValuePkOtherTable.getValue())) {
            fieldValuePkOtherTable.setValue(fieldValueVO.getValue());
            fieldRepository.saveValue(fieldValuePkOtherTable.getId(),
                fieldValuePkOtherTable.getValue());

          }
        });
        // we took the list of single pams value
        String idListOfSinglePamsField = null;
        for (Object document : fieldSchemasList) {
          if (((Document) document).get(HEADER_NAME) != null
              && ((Document) document).getString(HEADER_NAME).equals("ListOfSinglePams")) {
            idListOfSinglePamsField = ((Document) document).get("_id").toString();
            break;
          }
        }
        // we call pams service
        paMService.updateGroups(idListOfSinglePamsField, fieldValue,
            fieldNoValidationMapper.classToEntity(fieldValueVO));
      }
    }
  }

  /**
   * Gets the schema if reportable.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   *
   * @return the schema if reportable
   */
  @Override
  public DataSetSchema getSchemaIfReportable(Long datasetId, String tableSchemaId) {

    DataSetMetabase dataset = dataSetMetabaseRepository.findById(datasetId).orElse(null);
    DataSetSchema schema = null;
    if (dataset != null) {
      DatasetTypeEnum datasetType = getDatasetType(datasetId);
      TypeStatusEnum dataflowStatus =
          dataflowControllerZuul.getMetabaseById(dataset.getDataflowId()).getStatus();

      switch (datasetType) {
        case DESIGN:
          if (TypeStatusEnum.DESIGN.equals(dataflowStatus)) {
            schema =
                schemasRepository.findByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));
          }
          break;
        case TEST:
        case REPORTING:
          if (TypeStatusEnum.DRAFT.equals(dataflowStatus)) {
            schema = filterSchemaByTable(tableSchemaId, dataset);
          }
          break;
        case REFERENCE:
          if (Boolean.TRUE.equals(referenceDatasetRepository.findById(datasetId)
              .orElse(new ReferenceDataset()).getUpdatable())) {
            schema =
                schemasRepository.findByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));
          }
          break;
        default:
          break;
      }
    }
    return schema;
  }

  /**
   * Filter schema by table.
   *
   * @param tableSchemaId the table schema id
   * @param dataset the dataset
   * @return the data set schema
   */
  private DataSetSchema filterSchemaByTable(String tableSchemaId, DataSetMetabase dataset) {
    DataSetSchema schema;
    schema = schemasRepository.findByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));
    if (null != tableSchemaId) {
      TableSchema tableSchema = schema.getTableSchemas().stream()
          .filter(t -> tableSchemaId.equals(t.getIdTableSchema().toString())).findFirst()
          .orElse(null);
      if (null == tableSchema || Boolean.TRUE.equals(tableSchema.getReadOnly())
          || Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
        schema = null;
      }
    }
    return schema;
  }

  /**
   * Export public file.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @param fileName the file name
   * @return the byte[]
   * @throws IOException Signals that an I/O exception has occurred.
   * @throws EEAException the EEA exception
   */
  @Override
  public File exportPublicFile(Long dataflowId, Long dataProviderId, String fileName)
      throws IOException, EEAException {
    // we compound the route and create the file
    File file = null;
    if (dataProviderId != null) {
      checkRestrictFromPublic(dataflowId, dataProviderId);
      file = new File(new File(new File(pathPublicFile, "dataflow-" + dataflowId.toString()),
          "dataProvider-" + dataProviderId.toString()), FilenameUtils.getName(fileName));
    } else {
      checkDataflowIsPublic(dataflowId);
      file = new File(new File(pathPublicFile, "dataflow-" + dataflowId),
          FilenameUtils.getName(fileName));
    }
    if (!file.exists()) {
      throw new EEAException(EEAErrorMessage.FILE_NOT_FOUND);
    }
    return file;
  }



  /**
   * Download exported file.
   *
   * @param datasetId the dataset id
   * @param fileName the file name
   * @return the file
   * @throws IOException Signals that an I/O exception has occurred.
   * @throws EEAException the EEA exception
   */
  @Override
  public File downloadExportedFile(Long datasetId, String fileName)
      throws IOException, EEAException {
    // we compound the route and create the file
    File file =
        new File(new File(pathPublicFile, "dataset-" + datasetId), FilenameUtils.getName(fileName));
    if (!file.exists()) {
      LOG.error(
          "Trying to download a file generated during the export dataset data process for datasetId {} but the file {} is not found", datasetId, fileName);
      throw new EEAException(EEAErrorMessage.FILE_NOT_FOUND);
    }
    return file;
  }


  /**
   * Download exported file DL.
   *
   * @param datasetId the dataset id
   * @param fileName the file name
   * @return the file
   * @throws IOException Signals that an I/O exception has occurred.
   * @throws EEAException the EEA exception
   */
  @Override
  public File downloadExportedFileDL(Long datasetId, String fileName, String preparationCode)
      throws EEAException {
    // we compound the route and create the file
    File file;
    if (StringUtils.isNotBlank(preparationCode)) {
      file = new File(new File(exportDLPath, "dataset-" + datasetId + "/" + preparationCode), FilenameUtils.getName(fileName));
    } else {
      file = new File(new File(exportDLPath, "dataset-" + datasetId), FilenameUtils.getName(fileName));
    }

    // the file must stay inside the dataset folder, whatever the preparation code
    try {
      String datasetPath = new File(exportDLPath, "dataset-" + datasetId).getCanonicalPath();
      if (!file.getCanonicalPath().startsWith(datasetPath + File.separator)) {
        LOG.error("Rejected download of file {} outside the folder of datasetId {}", fileName,
            datasetId);
        throw new EEAException(EEAErrorMessage.FILE_NOT_FOUND);
      }
    } catch (IOException e) {
      throw new EEAException(EEAErrorMessage.FILE_NOT_FOUND, e);
    }

    LOG.info("File {} ", file);
    if (!file.exists()) {
      LOG.error(
          "Trying to download a file generated during the export dataset data process for datasetId {} but the file {} is not found", datasetId, fileName);
      throw new EEAException(EEAErrorMessage.FILE_NOT_FOUND);
    }
    return file;
  }

  /**
   * Gets the table schema.
   *
   * @param tableSchemaId the table schema id
   * @param datasetSchemaId the dataset schema id
   * @return the table schema
   */
  private TableSchema getTableSchema(String tableSchemaId, String datasetSchemaId) {

    DataSetSchema datasetSchema =
        schemasRepository.findById(new ObjectId(datasetSchemaId)).orElse(null);
    TableSchema tableSchema = null;

    if (null != datasetSchema && null != datasetSchema.getTableSchemas()
        && ObjectId.isValid(tableSchemaId)) {
      ObjectId oid = new ObjectId(tableSchemaId);
      tableSchema = datasetSchema.getTableSchemas().stream()
          .filter(ts -> oid.equals(ts.getIdTableSchema())).findFirst().orElse(null);
    }

    return tableSchema;
  }


  /**
   * Check any schema available in public.
   *
   * @param dataflowId the dataflow id
   * @return true, if successful
   */
  @Override
  public boolean checkAnySchemaAvailableInPublic(Long dataflowId) {

    List<DataSetMetabase> dataSetMetabaseList =
        dataSetMetabaseRepository.findByDataflowIdAndProviderIdNotNull(dataflowId);

    boolean anySchemaAvailableInPublic = false;

    for (DataSetMetabase dataset : dataSetMetabaseList) {
      anySchemaAvailableInPublic = schemasRepository
          .findAvailableInPublicByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));

      if (anySchemaAvailableInPublic) {
        break;
      }
    }

    return anySchemaAvailableInPublic;
  }


  /**
   * Delete records from id table schema.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   */
  private void deleteRecordsFromIdTableSchema(Long datasetId, String tableSchemaId) {
    try {
      LOG.info("RN3 Import process: executing delete operation for datasetId {}, tableSchemaId {}", datasetId, tableSchemaId);
      Long totalCountOfRecords = recordRepository.countByTableSchema(tableSchemaId);
      String datasetName = "dataset_" + datasetId;
      DriverManagerDataSource dataSource = new DriverManagerDataSource();
      dataSource.setDriverClassName(connectionDriver);
      dataSource.setUrl(connectionUrl);
      dataSource.setUsername(connectionUsername);
      dataSource.setPassword(connectionPassword);
      while (totalCountOfRecords>0) {
        LOG.info("RN3 Import process: executing delete for 100000 records out of {} for datasetId {}, tableSchemaId {}", totalCountOfRecords, datasetId, tableSchemaId);
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        StringBuilder deleteSql = new StringBuilder("WITH rows AS (SELECT r.id FROM ");
        deleteSql.append(datasetName).append(".record_value r join ");
        deleteSql.append(datasetName).append(".table_value t on r.id_table = t.id where t.id_table_schema = ? LIMIT 100000) ");
        deleteSql.append("DELETE FROM ");
        deleteSql.append(datasetName).append(".record_value rv ");
        deleteSql.append("USING rows WHERE rv.id = rows.id;");
        jdbcTemplate.update(deleteSql.toString(), tableSchemaId);
        LOG.info("RN3 Import process: deleted 100000 records for datasetId {}, tableSchemaId {}, counting again", datasetId, tableSchemaId);
        totalCountOfRecords = recordRepository.countByTableSchema(tableSchemaId);
        LOG.info("RN3 Import process: executing for datasetId {}, tableSchemaId {}, records remaining {}", datasetId, tableSchemaId, totalCountOfRecords);
      }
      LOG.info("RN3 Import process: executed delete operation for datasetId {}, tableSchemaId {}", datasetId, tableSchemaId);
    } catch (Exception er) {
      LOG.error("RN3 Import process: error executing delete operation for datasetId {}, tableSchemaId {}, {}", datasetId, tableSchemaId, er.getMessage());
      throw er;
    }
  }

  /**
   * Initialize dataset.
   *
   * @param datasetId the dataset id
   * @param idDatasetSchema the id dataset schema
   */
  @Override
  public void   initializeDataset(Long datasetId, String idDatasetSchema, boolean isBigDataflow) {
    try {

      final DataSetSchema schema = schemasRepository.findByIdDataSetSchema(new ObjectId(idDatasetSchema));

      if (!isBigDataflow) {
        // 1.Insert the dataset schema into DatasetValue
        DatasetValue dataset = new DatasetValue();
        dataset.setIdDatasetSchema(idDatasetSchema);
        dataset.setId(datasetId);

        // 2.Search the table schemas of the dataset and then insert it into TableValue
        List<TableValue> tableValues = new ArrayList<>();
        for (TableSchema tableSchema : schema.getTableSchemas()) {
          TableValue tv = new TableValue();
          tv.setIdTableSchema(tableSchema.getIdTableSchema().toString());
          tv.setDatasetId(dataset);
          tableValues.add(tv);
        }
        dataset.setTableValues(tableValues);
        TenantResolver.setTenantName(String.format(DATASET_ID, datasetId));
        datasetRepository.save(dataset);
      }

      List<Statistics> statsList = Collections.synchronizedList(new ArrayList<>());

      DataSetMetabase datasetMb =
          dataSetMetabaseRepository.findById(datasetId).orElse(new DataSetMetabase());

      Map<String, String> mapIdNameDatasetSchema = new HashMap<>();
      for (TableSchema tableSchema : schema.getTableSchemas()) {
        mapIdNameDatasetSchema.put(tableSchema.getIdTableSchema().toString(),
            tableSchema.getNameTableSchema());
      }

      schema.getTableSchemas().parallelStream().forEach(tableSchema -> statsList.addAll(
          initializeTableStats(tableSchema.getIdTableSchema().toString(), datasetId, mapIdNameDatasetSchema)));

      statsList.add(fillStat(datasetId, null, "idDataSetSchema", idDatasetSchema));

      statsList.add(fillStat(datasetId, null, "nameDataSetSchema", datasetMb.getDataSetName()));

      statsList.add(fillStat(datasetId, null, "datasetErrors", "false"));

      TenantResolver.setTenantName(String.format(DATASET_ID, datasetId));
      statisticsService.saveStatistics(statsList);

      LOG.info("Statistics save to datasetId {}.", datasetId);
      DatasetTypeEnum type = getDatasetType(datasetId);
      if (DatasetTypeEnum.REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)) {
        DesignDataset originDatasetDesign =
            designDatasetRepository.findFirstByDatasetSchema(idDatasetSchema).orElse(null);
        if (null != originDatasetDesign) {
          // and we have found the design dataset
          // with data to be copied into the
          // target dataset
          if (!isBigDataflow) {
            //spreadDataPrefill contains only actions that should be performed on Citus dataflows.
            LOG.info("Prefilling data into the datasetId {}.", datasetId);
            spreadDataPrefill(schema, originDatasetDesign.getId(), datasetMb);
          }
        }
      } else if (DatasetTypeEnum.REFERENCE.equals(type)) {
        DesignDataset originDatasetDesign =
            designDatasetRepository.findFirstByDatasetSchema(idDatasetSchema).orElse(null);
        if (null != originDatasetDesign) {
          String processId = UUID.randomUUID().toString();
          LOG.info("Updating process for dataflowId {}, dataset {}, processId {} to status IN_QUEUE", originDatasetDesign.getDataflowId(), originDatasetDesign.getId(), processId);
          processControllerZuul.updateProcess(originDatasetDesign.getId(), originDatasetDesign.getDataflowId(),
                  ProcessStatusEnum.IN_QUEUE, ProcessTypeEnum.COPY_REFERENCE_DATASET, processId,
                  SecurityContextHolder.getContext().getAuthentication().getName(), defaultProcessPriority, false);
          LOG.info("Updated process for dataflowId {}, dataset {}, processId {} to status IN_QUEUE", originDatasetDesign.getDataflowId(), originDatasetDesign.getId(), processId);

          LOG.info("Prefilling data into the reference datasetId {}.", datasetId);

          LOG.info("Updating process for dataflowId {}, dataset {}, processId {} to status IN_PROGRESS", originDatasetDesign.getDataflowId(), originDatasetDesign.getId(), processId);
          processControllerZuul.updateProcess(originDatasetDesign.getId(), originDatasetDesign.getDataflowId(),
                  ProcessStatusEnum.IN_PROGRESS, ProcessTypeEnum.COPY_REFERENCE_DATASET, processId,
                  SecurityContextHolder.getContext().getAuthentication().getName(), defaultProcessPriority, false);
          LOG.info("Updated process for dataflowId {}, dataset {}, processId {} to status IN_PROGRESS", originDatasetDesign.getDataflowId(), originDatasetDesign.getId(), processId);

          CreateSnapshotVO createSnapshotVO = new CreateSnapshotVO();
          createSnapshotVO.setDescription(originDatasetDesign.getDatasetSchema());
          createSnapshotVO.setReleased(false);
          datasetSnapshotService.addSnapshot(originDatasetDesign.getId(), createSnapshotVO,
              datasetSnapshotService.obtainPartition(datasetId, "root").getId(), null, true, processId);
        }
      }
    } catch (Exception e) {
      LOG.error(
          "Error executing the processes after creating a new empty dataset. Error message: {}",
          e.getMessage(), e);
    }
  }

  /**
   * Initialize table stats.
   *
   * @param tableSchemaId the table schema id
   * @param datasetId the dataset id
   * @param mapIdNameDatasetSchema the map id name dataset schema
   * @return the list
   */
  private List<Statistics> initializeTableStats(final String tableSchemaId, final Long datasetId,
      final Map<String, String> mapIdNameDatasetSchema) {
    List<Statistics> stats = new ArrayList<>();

    stats.add(fillStat(datasetId, tableSchemaId, "idTableSchema", tableSchemaId));
    stats.add(fillStat(datasetId, tableSchemaId, "nameTableSchema",
        mapIdNameDatasetSchema.get(tableSchemaId)));
    stats.add(fillStat(datasetId, tableSchemaId, "totalErrors", "0"));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecords", "0"));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithBlockers", "0"));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithErrors", "0"));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithWarnings", "0"));
    stats.add(fillStat(datasetId, tableSchemaId, "totalRecordsWithInfos", "0"));

    Statistics statsTableErrors = new Statistics();
    statsTableErrors.setIdTableSchema(tableSchemaId);
    statsTableErrors.setStatName("tableErrors");
    ReportingDataset reporting = new ReportingDataset();
    reporting.setId(datasetId);
    statsTableErrors.setDataset(reporting);
    statsTableErrors.setValue("false");

    stats.add(statsTableErrors);

    return stats;
  }

  /**
   * Export dataset ETLSQL.
   *
   * @param datasetId the dataset id
   * @param outputStream the output stream
   * @param tableSchemaId the table schema id
   * @param limit the limit
   * @param offset the offset
   * @param filterValue the filter value
   * @param columnName the column name
   * @param dataProviderCodes the data provider codes
   * @throws EEAException the EEA exception
   */
  private void exportDatasetETLSQL(Long datasetId, OutputStream outputStream, String tableSchemaId,
      Integer limit, Integer offset, String filterValue, String columnName,
      String dataProviderCodes, String preparationCode) throws EEAException {
    try {
      Long dataflowId = getDataFlowIdById(datasetId);
      DataFlowVO dataflow = dataflowControllerZuul.getMetabaseById(dataflowId);
      if (dataflow.getBigData()) {
        File fileFolder;

        if (StringUtils.isNotBlank(preparationCode)) {
          fileFolder = new File(exportDLPath,
                  "dataset-" + datasetId + "/" + preparationCode);
        } else {
          fileFolder = new File(exportDLPath, "dataset-" + datasetId);
        }

        fileFolder.mkdirs();
        File jsonFile = new File(new File(exportDLPath, "dataset-" + datasetId), tableSchemaId + "_etlExport" + JSON_TYPE);

        jsonFile = recordRepository.findAndGenerateETLJsonDL(datasetId, tableSchemaId, limit,
                offset, filterValue, columnName, dataProviderCodes, jsonFile, preparationCode);

        byte[] bytes = IOUtils.toByteArray(new FileInputStream(jsonFile));
        outputStream.write(bytes);
        jsonFile.delete();
      } else {
        // Delete the query log and the timestamp part later, once the tests are finished.
        outputStream.write(
            recordRepository.findAndGenerateETLJson(datasetId, outputStream, tableSchemaId, limit,
                offset, filterValue, columnName, dataProviderCodes).getBytes());
      }
      LOG.info("Finish ETL Export proccess for datasetId {}", datasetId);
    } catch (IOException e) {
      LOG.error("ETLExport error for datasetId {} Message: {}", datasetId, e.getMessage(), e);
    } catch (SQLException e) {
      LOG.error("ETLExport error for datasetId {} Message: {}", datasetId, e.getMessage(), e);
    }
  }

  /**
   * Store records.
   *
   * @param datasetId the dataset id
   * @param recordList the record list
   * @param connectionDataVO the connection data VO
   * @param csvFileChunkRecoveryDetails the csvFileChunkRecoveryDetails object
   *
   * @throws IOException Signals that an I/O exception has occurred.
   * @throws SQLException the SQL exception
   */
  @Override
  public void storeRecords(@DatasetId Long datasetId, List<RecordValue> recordList,
      ConnectionDataVO connectionDataVO, CsvFileChunkRecoveryDetails csvFileChunkRecoveryDetails) throws IOException, SQLException {

    Boolean isRecoveryProcess = false;
    if(csvFileChunkRecoveryDetails != null && (csvFileChunkRecoveryDetails.getRecordsBulkImporterTemporaryFile() != null
            || csvFileChunkRecoveryDetails.getFieldsBulkImporterTemporaryFile() != null )){
      isRecoveryProcess = true;
    }

    String schema = LiteralConstants.DATASET_PREFIX + datasetId;

    LOG.info("RN3-Import - Starting PostgresBulkImporter: datasetId={}", datasetId);
    try (

        PostgresBulkImporter recordsImporter = new PostgresBulkImporter(connectionDataVO, schema,
            "record_value (ID, ID_RECORD_SCHEMA,ID_TABLE,DATASET_PARTITION_ID,DATA_PROVIDER_CODE) ",
            importPath, csvFileChunkRecoveryDetails != null ? csvFileChunkRecoveryDetails.getRecordsBulkImporterTemporaryFile() : null);
        PostgresBulkImporter fieldsImporter = new PostgresBulkImporter(connectionDataVO, schema,
            "field_value (ID, TYPE, VALUE, ID_FIELD_SCHEMA, ID_RECORD, GEOMETRY) ", importPath,
                csvFileChunkRecoveryDetails !=null ? csvFileChunkRecoveryDetails.getFieldsBulkImporterTemporaryFile() : null)) {

      LOG.info("RN3-Import - PostgresBulkImporter started: datasetId={}", datasetId);
      if (csvFileChunkRecoveryDetails==null || csvFileChunkRecoveryDetails.getRecordsBulkImporterTemporaryFile()==null || csvFileChunkRecoveryDetails.getFieldsBulkImporterTemporaryFile()==null) {
        for (RecordValue recordValue : recordList) {
          CsvLineAndRecordFieldsHolder csvLineAndRecordFieldsHolder = new CsvLineAndRecordFieldsHolder();
          recordValue.setCsvLineAndRecordFieldsHolder(csvLineAndRecordFieldsHolder);
          String recordId = (String) recordValueIdGenerator.generate(null, recordValue);
          recordValue.setId(recordId);
          csvLineAndRecordFieldsHolder.setCsvLine(recordValue.getCurrentCsvLine());
          csvLineAndRecordFieldsHolder.setRecordId(recordId);
          List<String> fieldsIdsList = new ArrayList<>();
          csvLineAndRecordFieldsHolder.setRecordFieldsIds(fieldsIdsList);
          recordsImporter.addTuple(new Object[]{recordId, recordValue.getIdRecordSchema(),
                  recordValue.getTableValue().getId(), recordValue.getDatasetPartitionId(),
                  recordValue.getDataProviderCode()});

          for (FieldValue fieldValue : recordValue.getFields()) {
            String fieldId = (String) fieldValueIdGenerator.generate(null, fieldValue);
            fieldsIdsList.add(fieldId);
            fieldValue.setId(fieldId);
            fieldsImporter.addTuple(new Object[]{fieldId, fieldValue.getType().getValue(),
                    fieldValue.getValue(), fieldValue.getIdFieldSchema(), recordId, null});
          }
        }
      }
    // First time of importing a CSV batch, the details object will be empty But not NULL.
      // if its completely Null, do nothing
      if(csvFileChunkRecoveryDetails!=null) {
        csvFileChunkRecoveryDetails.setNumberOfRecords(recordList.size());
        if(csvFileChunkRecoveryDetails.getRecordsBulkImporterTemporaryFile()==null){
          csvFileChunkRecoveryDetails.setRecordsBulkImporterTemporaryFile(recordsImporter.getTemporaryFile().getName());
        }
        if(csvFileChunkRecoveryDetails.getFieldsBulkImporterTemporaryFile()==null){
          csvFileChunkRecoveryDetails.setFieldsBulkImporterTemporaryFile(fieldsImporter.getTemporaryFile().getName());
        }
      }
      LOG.info("RN3-Import file: Temporary binary files CREATED for datasetId={}", datasetId);

      recordsImporter.copy();
      fieldsImporter.copy();
      LOG.info("RN3-Import file: Temporary binary files IMPORTED for datasetId={}", datasetId);

      recordsImporter.delete();
      fieldsImporter.delete();
      LOG.info("RN3-Import file: Temporary binary files deleted for datasetId={}", datasetId);
    } catch (SQLException e) {
      if( isRecoveryProcess &&
      e.getClass().getCanonicalName().equals("org.postgresql.util.PSQLException") && e.getMessage().contains("ERROR: duplicate")){
        LOG.info("Cannot save the records for dataset {} in recovery process because they already exist", datasetId, e);
      }
      else {
        LOG.error("Cannot save the records for dataset {}", datasetId, e);
        throw e;
      }
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in storeRecords for datasetId {}. Message: {}", datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Update records with conditions.
   *
   * @param recordList the record list
   * @param datasetId the dataset id
   * @param tableSchema the table schema
   */
  @Override
  @Transactional
  public void updateRecordsWithConditions(List<RecordValue> recordList, Long datasetId,
      TableSchema tableSchema) {
    LOG.info("Import dataset table {} with conditions", tableSchema.getNameTableSchema());
    ExportFilterVO filters = new ExportFilterVO();
    boolean readOnly =
        tableSchema.getRecordSchema().getFieldSchema().stream().anyMatch(FieldSchema::getReadOnly);
    tableRepository.countRecordsByIdTableSchema(tableSchema.getIdTableSchema().toString());

    // get list paginated of old records to modify
    TableValue targetTable =
        tableRepository.findByIdTableSchema(tableSchema.getIdTableSchema().toString());
    List<RecordValue> oldRecords =
        recordRepository.findOrderedNativeRecord(targetTable.getId(), datasetId, null, filters);
    // sublist records to insert
    List<RecordValue> recordsToSave = new ArrayList<>();

    if (!readOnly) {
      Iterator<RecordValue> itr = recordList.iterator();
      for (RecordValue oldRecord : oldRecords) {
        if (itr.hasNext()) {
          refillFields(oldRecord, itr.next().getFields());
        } else {
          refillFields(oldRecord, null);
        }
        oldRecord.setTableValue(targetTable);
        recordsToSave.add(oldRecord);
      }
    } else {
      List<ObjectId> readOnlyFields =
          tableSchema.getRecordSchema().getFieldSchema().stream().filter(FieldSchema::getReadOnly)
              .map(FieldSchema::getIdFieldSchema).collect(Collectors.toList());
      if (!CollectionUtils.isEmpty(oldRecords)
          && readOnlyFields.size() != tableSchema.getRecordSchema().getFieldSchema().size()) {
        for (RecordValue oldRecord : oldRecords) {
          Map<Integer, Integer> mapPosition =
              mapPositionReadOnlyFieldsForReference(readOnlyFields, oldRecord, recordList.get(0));
          findByReadOnlyRecords(mapPosition, oldRecord, recordList);
          oldRecord.setTableValue(targetTable);
          recordsToSave.add(oldRecord);
        }
      }
    }
    LOG.info("Import dataset table {} with {} number of records", tableSchema.getNameTableSchema(),
        recordsToSave.size());

    saveAllRecords(datasetId, recordsToSave);
  }


  /**
   * Refill fields.
   *
   * @param oldRecord the old record
   * @param fieldValues the field values
   */
  private void refillFields(RecordValue oldRecord, List<FieldValue> fieldValues) {
    if (fieldValues != null) {
      oldRecord.getFields().stream().forEach(oldField -> {
        oldField.setValue(fieldValues.stream()
            .filter(field -> oldField.getIdFieldSchema().equals(field.getIdFieldSchema()))
            .map(FieldValue::getValue).findFirst().orElse(""));
        oldField.setRecord(oldRecord);
      });
    } else {
      oldRecord.getFields().forEach(field -> {
        field.setValue("");
        field.setRecord(oldRecord);
      });
    }
  }

  /**
   * Map position read only fields for reference.
   *
   * @param readOnlyFields the read only fields
   * @param recordValue the record value
   * @param newRecordValues the new record values
   * @return the map
   */
  private Map<Integer, Integer> mapPositionReadOnlyFieldsForReference(List<ObjectId> readOnlyFields,
      RecordValue recordValue, RecordValue newRecordValues) {
    Map<Integer, Integer> mapPosition = new HashMap<>();
    for (ObjectId id : readOnlyFields) {
      mapPosition.put(
          recordValue.getFields().stream().map(FieldValue::getIdFieldSchema)
              .collect(Collectors.toList()).indexOf(id.toString()),
          newRecordValues.getFields().stream().map(FieldValue::getIdFieldSchema)
              .collect(Collectors.toList()).indexOf(id.toString()));
    }
    return mapPosition;
  }

  /**
   * Find by read only records.
   *
   * @param readOnlyPositionFields the read only position fields
   * @param oldRecord the old record
   * @param recordList the record list
   * @return the record value
   */
  private void findByReadOnlyRecords(Map<Integer, Integer> readOnlyPositionFields,
      RecordValue oldRecord, List<RecordValue> recordList) {

    RecordValue recordToUpdate = recordList.stream()
        .filter(record -> readOnlyPositionFields.entrySet().stream()
            .allMatch(entry -> record.getFields().get(entry.getValue()).getValue()
                .equals(oldRecord.getFields().get(entry.getKey()).getValue())))
        .findFirst().orElse(null);
    if (recordToUpdate != null) {
      refillFields(oldRecord, recordToUpdate.getFields());
    }
    else{
      oldRecord.getFields().forEach(field -> field.setRecord(oldRecord));
    }
  }

  /**
   * Gets the total failed validations by id dataset.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @return the total failed validations by id dataset
   */
  @Override
  public FailedValidationsDatasetVO getTotalFailedValidationsByIdDataset(Long datasetId,
      String idTableSchema) {
    DataSetMetabase dataset =
        dataSetMetabaseRepository.findById(datasetId).orElse(new DataSetMetabase());
    FailedValidationsDatasetVO validation = new FailedValidationsDatasetVO();
    validation.setErrors(new ArrayList<>());
    validation.setIdDatasetSchema(dataset.getDatasetSchema());
    validation.setIdDataset(datasetId);
    TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
    Long countValidations = validationRepository.count();
    validation.setErrors(getFieldAndRecordErrors(datasetId, idTableSchema));
    validation.setTotalFilteredRecords(countValidations);
    return validation;
  }


  /**
   * Update check view.
   *
   * @param datasetId the dataset id
   * @param updated the updated
   */
  @Override
  @Transactional
  public void updateCheckView(@DatasetId Long datasetId, Boolean updated) {
      final boolean isBigData = dataflowControllerZuul.isBigDataflowDataset(datasetId);
      if (!isBigData) {
          datasetRepository.updateCheckView(datasetId, updated);
          LOG.info("Updated check view for datasetId {} with value {}", datasetId, updated);
      }
  }

  /**
   * Gets the check view.
   *
   * @param datasetId the dataset id
   * @return the check view
   */
  @Override
  @Transactional
  public Boolean getCheckView(Long datasetId) {
      final boolean isBigData = dataflowControllerZuul.isBigDataflowDataset(datasetId);
      if (!isBigData) {
          TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
          return datasetRepository.findViewUpdatedById(datasetId);
      }
      return false;
  }

  /**
   * Gets the field and record errors.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @return the field and record errors
   */
  private List<ErrorsValidationVO> getFieldAndRecordErrors(Long datasetId, String idTableSchema) {
    List<ErrorsValidationVO> errors = new ArrayList<>();

    for (FieldValidation fieldValidation : fieldValidationRepository
        .findFieldValidationsByIdDatasetAndIdTableSchema(datasetId, idTableSchema)) {
      ErrorsValidationVO error = new ErrorsValidationVO();
      error.setIdObject(fieldValidation.getFieldValue().getId());
      error.setIdTableSchema(
          fieldValidation.getFieldValue().getRecord().getTableValue().getIdTableSchema());
      error.setNameFieldSchema(fieldValidation.getValidation().getFieldName());
      refillErrorValidation(fieldValidation.getValidation(), error);
      errors.add(error);
    }

    for (RecordValidation recordValidation : recordValidationRepository
        .findRecordValidationsByIdDatasetAndIdTableSchema(datasetId, idTableSchema)) {
      ErrorsValidationVO error = new ErrorsValidationVO();
      if (recordValidation.getRecordValue() != null) {
        error.setIdObject(recordValidation.getRecordValue().getId());
        error
            .setIdTableSchema(recordValidation.getRecordValue().getTableValue().getIdTableSchema());
      }
      refillErrorValidation(recordValidation.getValidation(), error);
      errors.add(error);
    }
    LOG.info("Found all errors for field and records for dataset: {}", datasetId);
    return errors;
  }

  /**
   * Refill error validation.
   *
   * @param validation the validation
   * @param error the error
   */
  private void refillErrorValidation(Validation validation, ErrorsValidationVO error) {
    error.setIdValidation(validation.getId());
    error.setLevelError(validation.getLevelError().name());
    error.setMessage(validation.getMessage());
    error.setNameTableSchema(validation.getTableName());
    error.setTypeEntity(validation.getTypeEntity().name());
    error.setValidationDate(validation.getValidationDate());
    error.setShortCode(validation.getShortCode());
  }

  /**
   * Check restrict from public.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @throws EEAException the EEA exception
   */
  /**
   * Checks that the dataflow is shown in the public pages. Reference dataset files of a dataflow
   * that is not public cannot be downloaded through the public route.
   *
   * @param dataflowId the dataflow id
   * @throws EEAException if the dataflow is not public or cannot be checked
   */
  private void checkDataflowIsPublic(Long dataflowId) throws EEAException {
    boolean isPublic;
    try {
      // light internal lookup of the dataflow (one DB read, no external calls)
      List<DataFlowVO> dataflows =
          dataflowControllerZuul.getDataflowsMetabaseById(Arrays.asList(dataflowId));
      isPublic = null != dataflows && !dataflows.isEmpty() && null != dataflows.get(0)
          && dataflows.get(0).isShowPublicInfo();
    } catch (RuntimeException e) {
      isPublic = false;
    }
    if (!isPublic) {
      LOG.info("Public file requested for dataflowId {}, which is not public", dataflowId);
      throw new EEAException(EEAErrorMessage.FILE_NOT_FOUND);
    }
  }

  private void checkRestrictFromPublic(Long dataflowId, Long dataProviderId) throws EEAException {
    List<RepresentativeVO> representatives =
        representativeControllerZuul.findRepresentativesByDataFlowIdAndProviderIdList(dataflowId,
            Arrays.asList(dataProviderId));
    for (RepresentativeVO representative : representatives) {
      if (representative.isRestrictFromPublic()) {
        throw new EEAException(EEAErrorMessage.IS_RESTRICT_FROM_PUBLIC);
      }
    }
  }

  /**
   * Filter dictionary.
   *
   * @param dictionaryOriginTargetObjectId the dictionary origin target object id
   * @param listOfTablesFiltered the list of tables filtered
   * @return the map
   */
  private Map<String, String> filterDictionary(Map<String, String> dictionaryOriginTargetObjectId,
      List<TableSchema> listOfTablesFiltered) {
    Map<String, String> dictionary = new HashMap<>();
    for (TableSchema table : listOfTablesFiltered) {
      if (dictionaryOriginTargetObjectId.containsKey(table.getIdTableSchema().toString())) {
        dictionary.put(table.getIdTableSchema().toString(),
            dictionaryOriginTargetObjectId.get(table.getIdTableSchema().toString()));
      }
      if (table.getRecordSchema() != null && dictionaryOriginTargetObjectId
          .containsKey(table.getRecordSchema().getIdRecordSchema().toString())) {
        dictionary.put(table.getRecordSchema().getIdRecordSchema().toString(),
            dictionaryOriginTargetObjectId
                .get(table.getRecordSchema().getIdRecordSchema().toString()));
      }
      if (!CollectionUtils.isEmpty(table.getRecordSchema().getFieldSchema())) {
        for (FieldSchema field : table.getRecordSchema().getFieldSchema()) {
          if (dictionaryOriginTargetObjectId.containsKey(field.getIdFieldSchema().toString())) {
            dictionary.put(field.getIdFieldSchema().toString(),
                dictionaryOriginTargetObjectId.get(field.getIdFieldSchema().toString()));
          }
        }
      }
    }
    return dictionary;
  }

  /**
   * Find dataset data for dataset id and data provider id if can be deleted.
   *
   * @param datasetId
   * @param dataProviderId
   * @return
   */
  @Override
  public TruncateDataset getDatasetDataToBeDeleted(Long datasetId, Long dataProviderId) {

    LOG.info("Method getDatasetDataToBeDeleted called for datasetId {} and dataProviderId {}", datasetId, dataProviderId);
    TruncateDataset truncateDataset = new TruncateDataset();
    boolean canBeDeleted;

    try {
      DataSetMetabase dataSetMetabase = dataSetMetabaseRepository.findByIdAndDataProviderId(datasetId, dataProviderId);
      LOG.info("Dataset retrieved {} for datasetId {} and dataProviderId {}", dataSetMetabase, datasetId, dataProviderId);

      if (dataSetMetabase != null) {
        DataSetSchema dataSetSchema = schemasRepository.findByIdDataSetSchema(new ObjectId(dataSetMetabase.getDatasetSchema()));
        DataFlowVO dataFlowVO =dataflowControllerZuul.getMetabaseById(dataSetMetabase.getDataflowId());

        canBeDeleted = dataSetSchema.getTableSchemas().stream()
            .allMatch(table -> table.getReadOnly() && table.getFixedNumber() == Boolean.FALSE);

        LOG.info("Method getDatasetDataToBeDeleted canBeDeleted: {} for datasetId {} and dataProviderId {} ",
            canBeDeleted, datasetId, dataProviderId);

        truncateDataset.setDatasetId(datasetId);
        truncateDataset.setDatasetName(dataSetMetabase.getDataSetName());
        truncateDataset.setDataProviderId(dataProviderId);
        truncateDataset.setDataflowName(dataFlowVO.getName());
        truncateDataset.setDataflowId(dataSetMetabase.getDataflowId());
      }
    } catch (Exception e) {
      LOG.error("Error in getDatasetDataToBeDeleted. Error message: {}", e.getMessage(), e);
    }

    return truncateDataset;
  }


  /**
   * Truncate dataset by dataset id
   * @param datasetId
   * @return
   */
  @Override
  public boolean truncateDataset(Long datasetId) {
    LOG.info("Method truncateDataset called for datasetId {}", datasetId);
    boolean deleted = false;

    try {
      deleted = recordRepository.truncateDataset(datasetId);
    } catch (Exception e) {
      LOG.error(
          "Error in getDatasetDataToBeDeleted. Error message: {}",
          e.getMessage(), e);
    }

    LOG.info("Dataset {} has been truncated", datasetId);
    return deleted;
  }


  /**
   * Deletes the locks related to import
   * @param datasetId
   * @return
   */
  @Override
  public void deleteLocksToImportProcess(Long datasetId){
    Map<String, Object> importFileData = new HashMap<>();
    importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_FILE_DATA.getValue());
    importFileData.put(LiteralConstants.DATASETID, datasetId);
    lockService.removeLockByCriteria(importFileData);
    Map<String, Object> importBigFileData = new HashMap<>();
    importBigFileData.put(LiteralConstants.SIGNATURE,
            LockSignature.IMPORT_BIG_FILE_DATA.getValue());
    importBigFileData.put(LiteralConstants.DATASETID, datasetId);
    lockService.removeLockByCriteria(importBigFileData);
    fileTreatmentHelper.releaseLockReleasingProcess(datasetId);
  }

  /**
   * Releases notification regarding Refused import job
   * @param datasetId
   * @param dataflowId
   * @param tableSchemaId
   * @param originalFileName
   * @return
   */
  @Override
  public void releaseImportRefusedNotification(Long datasetId, Long dataflowId, String tableSchemaId, String originalFileName){
    try {

      DataSetSchema datasetSchema = getSchemaIfReportable(datasetId, tableSchemaId);
      if(datasetSchema == null){
        throw new Exception("Schema is not reportable for datasetId " + datasetId + " and tableSchemaId " + tableSchemaId);
      }
      boolean guessTableName = null == tableSchemaId;
      if (guessTableName && originalFileName != null) {
        tableSchemaId = fileTreatmentHelper.getTableSchemaIdFromFileName(datasetSchema, originalFileName, true);
      }

      EventType eventType = EventType.IMPORT_REPORTING_REFUSED_EVENT;
      Map<String, Object> value = new HashMap<>();
      value.put(LiteralConstants.DATASET_ID, datasetId);
      value.put(LiteralConstants.USER,
              SecurityContextHolder.getContext().getAuthentication().getName());
      NotificationVO notificationVO = NotificationVO.builder()
              .user(SecurityContextHolder.getContext().getAuthentication().getName())
              .datasetId(datasetId).tableSchemaId(tableSchemaId).fileName(originalFileName).error("There is another job with status QUEUED or IN_PROGRESS for the datasetId " + datasetId)
              .build();
      kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, value, notificationVO);
    }
    catch(Exception e){
      LOG.error("Unexpected error! Could not send notification for IMPORT_REPORTING_REFUSED_EVENT event for datasetId {} dataflowId {} tableSchemaId {} and file {}. Message {}",
              datasetId, dataflowId, tableSchemaId, originalFileName, e.getMessage());
    }
  }

  @Override
  public void releaseImportFailedNotification(Long datasetId, String tableSchemaId, String originalFileName, EventType eventType){
    try {

      Map<String, Object> value = new HashMap<>();
      value.put(LiteralConstants.DATASET_ID, datasetId);
      value.put(LiteralConstants.USER,
              SecurityContextHolder.getContext().getAuthentication().getName());
      NotificationVO notificationVO = NotificationVO.builder()
              .user(SecurityContextHolder.getContext().getAuthentication().getName())
              .datasetId(datasetId).tableSchemaId(tableSchemaId).fileName(originalFileName).error(EEAErrorMessage.ERROR_FILE_NAME_MATCHING)
              .build();
      kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, value, notificationVO);
    }
    catch(Exception e){
      LOG.error("Unexpected error! Could not send import failed notification for datasetId {}  tableSchemaId {} and file {}. Message {}",
              datasetId, tableSchemaId, originalFileName, e.getMessage());
    }
  }

  /**
   * Finds tasks by processId and status
   * @param processId
   * @param status
   * @return
   */
  @Override
  public List<TaskVO> findTasksByProcessIdAndStatusIn(String processId, List<ProcessStatusEnum> status) {
    List<Task> tasks = taskRepository.findAllByProcessIdAndStatusIn(processId, status);
    return taskMapper.entityListToClass(tasks);
  }

  @Override
  public void createFileForEtlExport(@DatasetId Long datasetId, String tableSchemaId,
                                     Integer limit, Integer offset, String filterValue, String columnName,
                                     String dataProviderCodes, Long jobId, Long dataflowId, String user,
                                     Boolean exportCsv, Boolean includeAttachments,String preparationCode) throws EEAException, IOException, SQLException {
    String processUUID = UUID.randomUUID().toString();
    try {
      LOG.info("Initiating FILE_EXPORT process for datasetId: {} and jobId {}", datasetId, jobId);
      recordRepository.findAndGenerateETLJsonV3(datasetId, tableSchemaId, limit, offset, filterValue, columnName, dataProviderCodes, jobId, dataflowId, user, processUUID, preparationCode);
      LOG.info("FILE_EXPORT process submitted for datasetId: {} and jobId {}", datasetId, jobId);
    } catch (Exception e) {
      LOG.error("FILE_EXPORT process error in  Dataset {} and jobId {}. Message: {}", datasetId, jobId, e);
      throw e;
    }
  }


  @Override
  public void failImportJob(Long jobId, Long datasetId, EventType eventType, JobInfoEnum jobInfo){
    if(jobId != null) {
      jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
      jobControllerZuul.updateJobInfo(jobId, jobInfo, null);
    }
    releaseImportFailedNotification(datasetId, null, null, eventType);
  }


  @Override
  public void failImportJobAndProcess(String processId, Long datasetId, String tableSchemaId, String fileName, EventType eventType, JobInfoEnum jobInfo){
    ProcessVO process = processControllerZuul.findById(processId);
    Long jobId = jobProcessControllerZuul.findJobIdByProcessId(processId);
    jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
    processControllerZuul.updateProcess(process.getDatasetId(), process.getDataflowId(),
            ProcessStatusEnum.CANCELED, ProcessTypeEnum.valueOf(process.getProcessType()), process.getProcessId(),
            process.getUser(), process.getPriority(), process.isReleased());
    jobControllerZuul.updateJobInfo(jobId, jobInfo, null);
    Map<String, Object> importFileData = new HashMap<>();
    importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
    importFileData.put(LiteralConstants.DATASETID, datasetId);
    lockService.removeLockByCriteria(importFileData);
    releaseImportFailedNotification(datasetId, tableSchemaId, fileName, eventType);
  }

  /**
   * Gets the data provider id by dataset id.
   *
   * @param datasetId the dataset id
   *
   * @return the data provider id
   */
  @Override
  @Cacheable(value = "dataProviderId", key = "#datasetId")
  public Long getDataProviderIdById(Long datasetId) {
    return dataSetMetabaseRepository.findDataProviderIdById(datasetId);
  }

  @Override
  public ReleasedDatasetDataInfoVO getReleasedDatasetDataInfo(Long collectionDatasetId, Long reportingDatasetId, Long dataflowId, DataProviderVO dataProviderVO, String tableSchemaId, DatasetTypeEnum datasetType) throws Exception{
    ReleasedDatasetDataInfoVO releasedDatasetDataInfoVO = new ReleasedDatasetDataInfoVO();
    //we do not have info for modified after release for citus dataflow, so we explicitly set it to null
    releasedDatasetDataInfoVO.setModifiedAfterRelease(null);

    //find number of records for reporting dataset
    releasedDatasetDataInfoVO.setReportingDatasetNumberOfRecords(recordRepository.countByTableSchema(reportingDatasetId, tableSchemaId, null));

    //find number of records for collection dataset for specific data provider code
    String dataProviderWhereClause = " and r." + DATA_PROVIDER_CODE +  " = '" + dataProviderVO.getCode()+ "' ";
    releasedDatasetDataInfoVO.setCollectionDatasetNumberOfRecords(recordRepository.countByTableSchema(collectionDatasetId, tableSchemaId, dataProviderWhereClause));

    //check if reporting dataset has released
    List<ReleaseVO> releases = datasetSnapshotService.getReleases(reportingDatasetId);
    if(releases != null && releases.size() > 0){
      releasedDatasetDataInfoVO.setHasReleased(true);
    }
    else{
      releasedDatasetDataInfoVO.setHasReleased(false);
    }

    return releasedDatasetDataInfoVO;
  }

  /**
   * Checks for duplicate value in field
   *
   * @param datasetId The dataset id
   * @param fieldVO The field object
   */
  @Override
  public Boolean duplicateFieldValueExists(Long datasetId, FieldVO fieldVO){
    TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
    FieldValue fieldValue = fieldRepository.findFirstByIdFieldSchemaAndValue(fieldVO.getIdFieldSchema(), fieldVO.getValue());
    if(fieldValue == null){
      return false;
    }
    else{
      LOG.info("Found duplicate value in datasetId {} for field {} and value {}", datasetId, fieldVO.getName(), fieldVO.getValue());
      return true;
    }
  }

  @Override
  public byte[] getGeometryAsGeoJson(
          Long datasetId,
          String recordId,
          String fieldId
  ) throws EEAException {
    TenantResolver.setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));


    // 1. Find the FieldValue for this record + field
    FieldValue fieldValue = fieldRepository
                    .findByRecordIdAndFieldSchema(recordId, fieldId)
                    .orElseThrow(() -> new EEAException(
                            EEAErrorMessage.RECORD_NOTFOUND +
                                    " No geometry for recordId " + recordId +
                                    " and fieldId " + fieldId
                    ));

    // 2. Extract GeoJSON value
    String geoJson = fieldValue.getValue();

    if (geoJson == null || geoJson.trim().isEmpty()) {
      throw new EEAException(
              EEAErrorMessage.RECORD_NOTFOUND+
              "Empty geometry for recordId " + recordId
      );
    }

    // 3. Return as bytes
    return geoJson.getBytes(StandardCharsets.UTF_8);
  }

  /**
   * Streams attachments for the given field schema and writes them to the ZIP output stream. We were originally constracting
   * a List instead of a Stream and it caused java heap exception that was discovered in ticket #305064. The process was moved
   * in the service to be transactional with readOnly without changing the callers that managed insert and delete actions.
   *
   * @param datasetId The dataset id
   * @param fieldSchemaId The field schema id
   * @param tableSchemaId The table schema id
   * @param tableName The table name
   * @param out the ZIP output stream
   * @throws IOException if an attachment cannot be written
   */
  @Override
  @org.springframework.transaction.annotation.Transactional(readOnly = true)
  public void writeAttachmentsToZip(@DatasetId Long datasetId, String fieldSchemaId, String tableSchemaId, String tableName, ZipOutputStream out) throws IOException {
    try (Stream<AttachmentValue> attachments =
             attachmentRepository
                 .streamAllByIdFieldSchemaAndValueIsNotNull(fieldSchemaId)) {

      try {
        attachments.forEachOrdered(attachment -> {
          boolean zipOutputStreamOpened = false;

          try {
            LOG.info("We are in tableSchema with id {}, checking field {} and processing attachment {}",
                tableSchemaId, fieldSchemaId, attachment.getFileName());

            ZipEntry attachmentEntry = new ZipEntry(tableName + "/" + attachment.getFileName());

            out.putNextEntry(attachmentEntry);
            zipOutputStreamOpened = true;

            // Stream bytes directly to the zip file.
            byte[] content = attachment.getContent();
            if (content != null) {
              out.write(content, 0, content.length);
            }

          } catch (ZipException e) {
            LOG.info("Error creating file {} because it already exists", attachment.getFileName(), e);
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          } finally {
            if (zipOutputStreamOpened) {
              try {
                out.closeEntry();
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            }

            if (entityManager.contains(attachment)) {
              // CRITICAL FOR MEMORY: Detach from the persistence context.
              // This breaks the Hibernate reference, allowing GC to free up memory immediately.
              entityManager.detach(attachment);
            }
          }
        });

      } catch (UncheckedIOException e) {
        throw e.getCause();
      }
    }
  }

  /**
   * Loads each record and its fields from the dataset and compares them with the request.
   * Any mismatch, or a record in a read-only/locked table, rejects the whole batch.
   * Runs before any write.
   */
  private void checkRecordsAgainstStoredData(Long datasetId, List<RecordValue> recordValues)
          throws EEAException {
    String datasetSchemaId = dataSetMetabaseRepository.findDatasetSchemaIdById(datasetId);
    Map<String, Boolean> tableReadOnly = new HashMap<>();
    Set<String> seenRecords = new HashSet<>();

    for (RecordValue recordValue : recordValues) {
      // 1. The record exists in THIS dataset and appears only once in the batch
      RecordValue storedRecord = recordValue.getId() == null ? null
              : recordRepository.findByIdAndTableValue_DatasetId_Id(recordValue.getId(), datasetId);
      if (storedRecord == null || !seenRecords.add(storedRecord.getId())) {
        throw new EEAException(EEAErrorMessage.RECORD_NOTFOUND);
      }

      // 2. The record schema in the request matches the stored one
      if (!storedRecord.getIdRecordSchema().equals(recordValue.getIdRecordSchema())) {
        throw new EEAException(EEAErrorMessage.RECORD_NOTFOUND);
      }

      // 3. The STORED table is writable for this dataset type (checked once per table)
      String idTableSchema = storedRecord.getTableValue().getIdTableSchema();
      Boolean readOnly = tableReadOnly.get(idTableSchema);
      if (readOnly == null) {
        readOnly = checkIfDatasetLockedOrReadOnly(datasetId, idTableSchema, EntityTypeEnum.TABLE);
        tableReadOnly.put(idTableSchema, readOnly);
      }
      if (Boolean.TRUE.equals(readOnly)) {
        throw new EEAException(EEAErrorMessage.TABLE_READ_ONLY);
      }

      // 4. Every field matches a stored field of THIS record (id + field schema)
      Map<String, String> storedFields = new HashMap<>(); // field id -> idFieldSchema
      for (FieldValue stored : fieldRepository.findByRecord(storedRecord)) {
        storedFields.put(stored.getId(), stored.getIdFieldSchema());
      }
      for (FieldValue fieldValue : recordValue.getFields()) {
        String requestSchema = fieldValue.getIdFieldSchema();
        if (fieldValue.getId() != null) {
          String storedSchema = storedFields.get(fieldValue.getId());
          if (storedSchema == null || !storedSchema.equals(requestSchema)) {
            throw new EEAException(EEAErrorMessage.FIELD_NOT_FOUND);
          }
        } else {
          // New field: its schema must belong to this record's schema and not exist yet
          Document fieldSchema = requestSchema == null ? null
                  : schemasRepository.findFieldSchema(datasetSchemaId, requestSchema);
          if (fieldSchema == null
                  || !storedRecord.getIdRecordSchema().equals(String.valueOf(fieldSchema.get("idRecord")))
                  || storedFields.containsValue(requestSchema)) {
            throw new EEAException(EEAErrorMessage.FIELD_NOT_FOUND);
          }
        }
      }
    }
  }

}
