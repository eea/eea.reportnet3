package org.eea.dataset.service.impl;

import lombok.SneakyThrows;
import org.apache.commons.lang3.BooleanUtils;
import org.bson.types.ObjectId;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.dataset.mapper.DataCollectionMapper;
import org.eea.dataset.persistence.metabase.domain.*;
import org.eea.dataset.persistence.metabase.repository.*;
import org.eea.dataset.persistence.schemas.domain.DataSetSchema;
import org.eea.dataset.persistence.schemas.domain.FieldSchema;
import org.eea.dataset.persistence.schemas.domain.ReferencedFieldSchema;
import org.eea.dataset.persistence.schemas.domain.TableSchema;
import org.eea.dataset.persistence.schemas.repository.SchemasRepository;
import org.eea.dataset.service.*;
import org.eea.dataset.service.model.FKDataCollection;
import org.eea.dataset.service.model.IntegrityDataCollection;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataflow.IntegrationController.IntegrationControllerZuul;
import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.recordstore.RecordStoreController.RecordStoreControllerZuul;
import org.eea.interfaces.controller.ums.ResourceManagementController.ResourceManagementControllerZull;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.interfaces.controller.validation.RulesController.RulesControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataflow.LeadReporterVO;
import org.eea.interfaces.vo.dataflow.RepresentativeVO;
import org.eea.interfaces.vo.dataflow.enums.TypeDataflowEnum;
import org.eea.interfaces.vo.dataflow.enums.TypeStatusEnum;
import org.eea.interfaces.vo.dataset.DataCollectionVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.DesignDatasetVO;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.enums.EntityTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.DataSetSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaIdNameVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.rule.IntegrityVO;
import org.eea.interfaces.vo.dataset.schemas.rule.RuleVO;
import org.eea.interfaces.vo.dataset.schemas.rule.RulesSchemaVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.ums.ResourceAssignationVO;
import org.eea.interfaces.vo.ums.ResourceInfoVO;
import org.eea.interfaces.vo.ums.UserRepresentationVO;
import org.eea.interfaces.vo.ums.enums.ResourceGroupEnum;
import org.eea.interfaces.vo.ums.enums.ResourceTypeEnum;
import org.eea.interfaces.vo.ums.enums.SecurityRoleEnum;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.domain.NotificationVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.service.LockService;
import org.eea.utils.LiteralConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import javax.xml.crypto.Data;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static org.eea.utils.LiteralConstants.S3_TABLE_NAME_FOLDER_PATH;

/**
 * The Class DataCollectionServiceImpl.
 */
@Service("dataCollectionService")
public class DataCollectionServiceImpl implements DataCollectionService {

  /** The Constant LOG. */
  private static final Logger LOG = LoggerFactory.getLogger(DataCollectionServiceImpl.class);

  /** The Constant CHUNK_SIZE. */
  private static final int CHUNK_SIZE = 10;

  /** The Constant NAME_DC: {@value}. */
  private static final String NAME_DC = "Data Collection - %s";

  /** The Constant NAME_EU: {@value}. */
  private static final String NAME_EU = "EU Dataset - %s";

  /** The Constant NAME_TEST: {@value}. */
  private static final String NAME_TEST = "Test Dataset - %s";

  /** The Constant NAME_REFERENCE: {@value}. */
  private static final String NAME_REFERENCE = "Reference Dataset - %s";

  /** The Constant UPDATE_DATAFLOW_STATUS: {@value}. */
  private static final String UPDATE_DATAFLOW_STATUS =
      "update dataflow set status = '%s', manual_acceptance = '%s', deadline_date = '%s' where id = %d";

  /** The Constant UPDATE_REFERENCE_DATAFLOW_STATUS: {@value}. */
  private static final String UPDATE_REFERENCE_DATAFLOW_STATUS =
      "update dataflow set status = '%s', manual_acceptance = '%s' where id = %d";

  /** The Constant UPDATE_REPRESENTATIVE_HAS_DATASETS: {@value}. */
  private static final String UPDATE_REPRESENTATIVE_HAS_DATASETS =
      "update representative set has_datasets = %b where id = %d;";

  /** The Constant INSERT_DC_INTO_DATASET: {@value}. */
  private static final String INSERT_DC_INTO_DATASET =
      "insert into dataset (date_creation, dataflowid, dataset_name, dataset_schema) values ('%s', %d, '%s', '%s') returning id";

  /** The Constant INSERT_EU_INTO_DATASET: {@value}. */
  private static final String INSERT_EU_INTO_DATASET =
      "insert into dataset (date_creation, dataflowid, dataset_name, dataset_schema) values ('%s', %d, '%s', '%s') returning id";

  /** The Constant INSERT_TEST_INTO_DATASET: {@value}. */
  private static final String INSERT_TEST_INTO_DATASET =
      "insert into dataset (date_creation, dataflowid, dataset_name, dataset_schema) values ('%s', %d, '%s', '%s') returning id";

  /** The Constant INSERT_REFERENCE_INTO_DATASET: {@value}. */
  private static final String INSERT_REFERENCE_INTO_DATASET =
      "insert into dataset (date_creation, dataflowid, dataset_name, dataset_schema) values ('%s', %d, '%s', '%s') returning id";

  /** The Constant INSERT_DC_INTO_DATA_COLLECTION: {@value}. */
  private static final String INSERT_DC_INTO_DATA_COLLECTION =
      "insert into data_collection (id, due_date) values (%d, '%s')";

  /** The Constant INSERT_EU_INTO_EU_DATASET: {@value}. */
  private static final String INSERT_EU_INTO_EU_DATASET = "insert into eu_dataset (id) values (%d)";

  /** The Constant INSERT_TEST_INTO_TEST_DATASET: {@value}. */
  private static final String INSERT_TEST_INTO_TEST_DATASET =
      "insert into test_dataset (id) values (%d)";

  /** The Constant INSERT_REFERENCE_INTO_REFERENCE_DATASET: {@value}. */
  private static final String INSERT_REFERENCE_INTO_REFERENCE_DATASET =
      "insert into reference_dataset (id, updatable) values (%d, false)";

  /** The Constant INSERT_RD_INTO_DATASET: {@value}. */
  private static final String INSERT_RD_INTO_DATASET =
      "insert into dataset (date_creation, dataflowid, dataset_name, dataset_schema, data_provider_id, status) values ('%s', %d, '%s', '%s', %d, 'PENDING') returning id";

  /** The Constant INSERT_RD_INTO_REPORTING_DATASET: {@value}. */
  private static final String INSERT_RD_INTO_REPORTING_DATASET =
      "insert into reporting_dataset (id) values (%d)";

  /** The Constant INSERT_INTO_PARTITION_DATASET: {@value}. */
  private static final String INSERT_INTO_PARTITION_DATASET =
      "insert into partition_dataset (user_name, id_dataset) values ('root', %d)";

  /** The metabase data source. */
  @Autowired
  @Qualifier("metabaseDatasource")
  private DataSource metabaseDataSource;

  /** The data collection repository. */
  @Autowired
  private DataCollectionRepository dataCollectionRepository;

  /** The data collection mapper. */
  @Autowired
  private DataCollectionMapper dataCollectionMapper;

  /** The design dataset service. */
  @Autowired
  @Lazy
  private DesignDatasetService designDatasetService;

  /** The representative controller zuul. */
  @Autowired
  private RepresentativeControllerZuul representativeControllerZuul;

  /** The record store controller zuul. */
  @Autowired
  private RecordStoreControllerZuul recordStoreControllerZuul;

  /** The dataflow controller zuul. */
  @Autowired
  private DataFlowControllerZuul dataflowControllerZuul;

  /** The resource management controller zuul. */
  @Autowired
  private ResourceManagementControllerZull resourceManagementControllerZuul;

  /** The user management controller zuul. */
  @Autowired
  private UserManagementControllerZull userManagementControllerZuul;

  /** The lock service. */
  @Autowired
  private LockService lockService;

  /** The kafka sender utils. */
  @Autowired
  private KafkaSenderUtils kafkaSenderUtils;

  /** The dataset schema service. */
  @Autowired
  private DatasetSchemaService datasetSchemaService;

  /** The foreign relations repository. */
  @Autowired
  private ForeignRelationsRepository foreignRelationsRepository;

  /** The rules controller zuul. */
  @Autowired
  private RulesControllerZuul rulesControllerZuul;

  /** The data set metabase repository. */
  @Autowired
  private DataSetMetabaseRepository dataSetMetabaseRepository;

  /** The design dataset repository. */
  @Autowired
  private DesignDatasetRepository designDatasetRepository;

  /** The dataset metabase service. */
  @Autowired
  private DatasetMetabaseService datasetMetabaseService;

  /** The eu dataset repository. */
  @Autowired
  private EUDatasetRepository euDatasetRepository;

  /** The test dataset repository. */
  @Autowired
  private TestDatasetRepository testDatasetRepository;


  /** The reference dataset repository. */
  @Autowired
  private ReferenceDatasetRepository referenceDatasetRepository;

  /** The integration controller zuul. */
  @Autowired
  private IntegrationControllerZuul integrationControllerZuul;

  @Autowired
  private ChangesEUDatasetRepository changesEUDatasetRepository;

  @Autowired
  private SchemasRepository schemasRepository;

  @Autowired
  private S3Helper s3Helper;

  /** The dataset table service */
  @Autowired
  private DatasetTableService datasetTableService;

  @Autowired
  private BigDataDatasetService bigDataDatasetService;

  @Autowired
  private CreateEmptyTables createEmptyTables;


  /**
   * Gets the dataflow status.
   *
   * @param dataflowId the dataflow id
   * @return the dataflow status
   */
  @Override
  public TypeStatusEnum getDataflowStatus(Long dataflowId) {
    try {
      DataFlowVO dataflowVO = dataflowControllerZuul.getMetabaseById(dataflowId);
      return (dataflowVO != null) ? dataflowVO.getStatus() : null;
    } catch (Exception e) {
      LOG.error("Error in isDesignDataflow", e);
      return null;
    }
  }

  /**
   * Gets the dataflow metabase.
   *
   * @param dataflowId the dataflow id
   * @return the dataflow metabase
   */
  @Override
  public DataFlowVO getDataflowMetabase(Long dataflowId) {
    try {
      DataFlowVO dataflowVO = dataflowControllerZuul.getMetabaseById(dataflowId);
      return (dataflowVO != null) ? dataflowVO : null;
    } catch (Exception e) {
      LOG.error("Error getting dataflow {} metabase", dataflowId, e);
      return null;
    }
  }

  /**
   * Gets the data collection id by dataflow id.
   *
   * @param idFlow the id flow
   * @return the data collection id by dataflow id
   */
  @Override
  public List<DataCollectionVO> getDataCollectionIdByDataflowId(Long idFlow) {
    List<DataCollection> datacollections = dataCollectionRepository.findByDataflowId(idFlow);
    return dataCollectionMapper.entityListToClass(datacollections);
  }

  /**
   * Undo data collection creation.
   *
   * @param datasetIds the dataset ids
   * @param dataflowId the dataflow id
   * @param isCreation the is creation
   */
  @Override
  public void undoDataCollectionCreation(List<Long> datasetIds, Long dataflowId,
      boolean isCreation) {

    releaseLockAndNotification(dataflowId, "Error creating schemas", isCreation, true);

    int size = datasetIds.size();
    for (int i = 0; i < size; i += CHUNK_SIZE) {
      resourceManagementControllerZuul
          .deleteResourceByDatasetId(datasetIds.subList(i, i + 10 > size ? size : i + 10));
    }
    dataCollectionRepository.deleteDatasetById(datasetIds);
    dataflowControllerZuul.updateDataFlowStatus(dataflowId, TypeStatusEnum.DESIGN, null);
  }

  /**
   * Release lock and notification.
   *
   * @param dataflowId the dataflow id
   * @param errorMessage the error message
   * @param isCreation the is creation
   * @param hasPk the has pk
   */
  private void releaseLockAndNotification(Long dataflowId, String errorMessage, boolean isCreation,
      boolean hasPk) {
    String methodSignature = isCreation ? LockSignature.CREATE_DATA_COLLECTION.getValue()
        : LockSignature.UPDATE_DATA_COLLECTION.getValue();
    DataFlowVO dataflow = getDataflowMetabase(dataflowId);
    boolean referenceDataflow = false;
    if (null != dataflow && TypeDataflowEnum.REFERENCE.equals(dataflow.getType())) {
      referenceDataflow = true;
    }
    EventType failEvent = EventType.REFERENCE_DATAFLOW_PROCESS_FAILED_EVENT;
    if (!referenceDataflow) {
      failEvent = isCreation ? EventType.ADD_DATACOLLECTION_FAILED_EVENT
          : EventType.UPDATE_DATACOLLECTION_FAILED_EVENT;
    } else if (!hasPk && isCreation) {
      failEvent = EventType.NO_PK_REFERENCE_DATAFLOW_ERROR_EVENT;
    }

    if(errorMessage.equals(EEAErrorMessage.DATA_COLLECTION_FAILED_ICEBERG_EXISTS)){
      failEvent = EventType.ADD_DATACOLLECTION_FAILED_EVENT_ICEBERG_EXISTS;
    }

    if(errorMessage.equals(EEAErrorMessage.DATA_COLLECTION_FAILED_DATASET_LOCKED_FOR_EDITING_EXISTS)){
      failEvent = EventType.ADD_DATACOLLECTION_FAILED_EVENT_DATASET_LOCKED_FOR_EDITING_EXISTS;
    }

    // Release the lock
    Map<String, Object> lockCriteria = new HashMap<>();
    lockCriteria.put(LiteralConstants.SIGNATURE, methodSignature);
    lockCriteria.put(LiteralConstants.DATAFLOWID, dataflowId);
    lockService.removeLockByCriteria(lockCriteria);

    // Release the notification
    try {
      kafkaSenderUtils.releaseNotificableKafkaEvent(failEvent, null,
          NotificationVO.builder()
              .user(SecurityContextHolder.getContext().getAuthentication().getName())
              .dataflowId(dataflowId).error(errorMessage).build());
    } catch (EEAException e) {
      LOG.error("Error releasing {} event: ", failEvent, e);
    }
  }

  /**
   * Update data collection.
   *
   * @param dataflowId the dataflow id
   * @param referenceDataflow the reference dataflow
   */
  @Override
  @Async
  public void updateDataCollection(Long dataflowId, boolean referenceDataflow) {
    final Boolean isBigDataflow = dataflowControllerZuul.isBigDataflow(dataflowId);
    manageDataCollection(dataflowId, null, false, false, false, referenceDataflow, false, isBigDataflow);
    LOG.info("Successfully updated data collection for dataflowId {}", dataflowId);
  }

  /**
   * Creates the empty data collection.
   *
   * @param dataflowId the dataflow id
   * @param dueDate the due date
   * @param stopAndNotifySQLErrors the stop and notify SQL errors
   * @param manualCheck the manual check
   * @param showPublicInfo the show public info
   * @param referenceDataflow the reference dataflow
   * @param stopAndNotifyPKError the stop and notify PK error
   */
  @SneakyThrows
  @Override
  @Async
  public void createEmptyDataCollection(Long dataflowId, LocalDateTime dueDate,
      boolean stopAndNotifySQLErrors, boolean manualCheck, boolean showPublicInfo,
      boolean referenceDataflow, boolean stopAndNotifyPKError, boolean isBigDataflow) {

    List<DataSetMetabaseVO> datasets = datasetMetabaseService.findDataSetByDataflowIds(Collections.singletonList(dataflowId));

    if(Boolean.TRUE.equals(isBigDataflow)){
      //check if there are tables converted to Iceberg and convert them back to Parquet
      for (DataSetMetabaseVO dataset : datasets) {
        List<TableSchemaIdNameVO> tables = datasetSchemaService.getTableSchemasIds(dataset.getId());
        String datasetSchemaId = dataset.getDatasetSchema();
        for (TableSchemaIdNameVO table : tables) {
          TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(table.getIdTableSchema(), datasetSchemaId);
          if (tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                  && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(dataset.getId(), null, tableSchemaVO.getIdTableSchema()))) {
            releaseLockAndNotification(dataflowId, EEAErrorMessage.DATA_COLLECTION_FAILED_ICEBERG_EXISTS, true, false);
            throw new Exception("Can not create data collection for dataflowId " + dataflowId + " because there is an iceberg table");
          }
        }
      }
    }
    //check locks for Citus
    if(Boolean.FALSE.equals(isBigDataflow)) {
      List<Long> datasetIds = datasets.stream()
              .map(DataSetMetabaseVO::getId)
              .collect(Collectors.toList());
      if (datasetTableService.isAnyDatasetBeingEdited(datasetIds)) {
        releaseLockAndNotification(dataflowId, EEAErrorMessage.DATA_COLLECTION_FAILED_DATASET_LOCKED_FOR_EDITING_EXISTS, true, false);
        throw new Exception("Can not create data collection for dataflowId " + dataflowId + " because there is in editing Dataset");
      }
    }

    manageDataCollection(dataflowId, dueDate, true, stopAndNotifySQLErrors, manualCheck,
        referenceDataflow, stopAndNotifyPKError, isBigDataflow);
    LOG.info("Managed creating data collection for dataflowId {}", dataflowId);

    updateReportingDatasetsVisibility(dataflowId, showPublicInfo);
    LOG.info("Successfully created empty data collection for dataflowId {}", dataflowId);

  }

  /**
   * Gets the providers pending to copy into EU.
   *
   * @param euDatasetId the eu dataset id
   * @return the providers pending to copy into EU
   */
  @Override
  public List<String> getProvidersPendingToCopyIntoEU(Long euDatasetId) {

    List<String> providers = new ArrayList<>();
    String schemaId = dataSetMetabaseRepository.findDatasetSchemaIdById(euDatasetId);
    Optional<DataCollection> dc = dataCollectionRepository.findFirstByDatasetSchema(schemaId);
    if (dc.isPresent()) {
      List<ChangesEUDataset> changes =
          changesEUDatasetRepository.findDistinctByDatacollection(dc.get().getId());
      providers = changes.stream().map(ChangesEUDataset::getProvider).collect(Collectors.toList());
    }
    return providers;
  }


  /**
   * Update reporting datasets visibility.
   *
   * @param dataflowId the dataflow id
   * @param showPublicInfo the show public info
   */
  private void updateReportingDatasetsVisibility(Long dataflowId, boolean showPublicInfo) {

    dataflowControllerZuul.updateDataFlowPublicStatus(dataflowId, showPublicInfo);

  }

  /**
   * Manage data collection.
   *
   * @param dataflowId the dataflow id
   * @param dueDate the due date
   * @param isCreation the is creation
   * @param stopAndNotifySQLErrors the stop and notify SQL errors
   * @param manualCheck the manual check
   * @param referenceDataflow the reference dataflow
   * @param stopAndNotifyPKError the stop and notify PK error
   */
  private void manageDataCollection(Long dataflowId, LocalDateTime dueDate, boolean isCreation,
      boolean stopAndNotifySQLErrors, boolean manualCheck, boolean referenceDataflow,
      boolean stopAndNotifyPKError, boolean isBigDataflow) {
    String time = Timestamp.valueOf(LocalDateTime.now()).toString();

    boolean rulesOk = true;
    boolean hasPk = true;
    // Cache reference-schema checks per DC execution
    Map<String, Boolean> isReferenceSchemaBySchemaId = new HashMap<>();

    // 1. Get the design datasets
    List<DesignDatasetVO> designs = designDatasetService.getDesignDataSetIdByDataflowId(dataflowId);

    // Check empty tables in reference datasets before SQL QC validation starts
    if (isCreation && isBigDataflow && checkEmptyTablesInReferenceDatasets(designs, isReferenceSchemaBySchemaId)) {
      releaseLockAndNotification(
              dataflowId,
              EEAErrorMessage.DATA_COLLECTION_FAILED_EMPTY_REFERENCE_DATASET,
              isCreation,
              hasPk);
      return;
    }

    // we look if all SQL QC's are working correctly, if not we disable it before do a dc
    if (isCreation) {
      if (referenceDataflow && stopAndNotifyPKError) {
        hasPk = checkIfSchemasHavePk(designs);
        if (!hasPk) {
          LOG.error(
              "No primary key in any schemas in the dataflow {}. So stop the process to create the reference dataset",
              dataflowId);
          releaseLockAndNotification(dataflowId, "No primary key in any schemas in the dataflow",
                  isCreation, hasPk);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                  EEAErrorMessage.NO_PK_REFERENCE_DATAFLOW);
        }
      }
      LOG.info("Validate SQL Rules for dataflowId {}, Data Collection creation process.", dataflowId);
      List<Boolean> rulesWithError = new ArrayList<>();
      List<Long> emptyDatasetTables = new ArrayList<>();

      designs.stream().forEach(dataset -> {
        //we will update the materialized views only once and only for not reference datasets
        //we skip materialized views for big data dataflows
        if(stopAndNotifySQLErrors  && !isBigDataflow) {
          boolean isReferenceSchema =
                  isReferenceSchemaBySchemaId.computeIfAbsent(
                          dataset.getDatasetSchema(),
                          id -> datasetSchemaService.isReferenceSchema(id)
                  );

          if (isReferenceSchema) {
            LOG.info("Will not create or update materialized views...");
          }
          else{
            recordStoreControllerZuul.createUpdateQueryView(dataset.getId(), false);
          }
        }

        List<RuleVO> rulesSql =
                rulesControllerZuul.findSqlSentencesByDatasetSchemaId(dataset.getDatasetSchema());
        if (null != rulesSql && !rulesSql.isEmpty()) {
          rulesSql.stream().forEach(ruleVO -> rulesWithError.add(rulesControllerZuul
              .validateSqlRuleDataCollection(dataset.getId(), dataset.getDatasetSchema(), ruleVO)));

          if (isBigDataflow) {
            rulesSql.stream().forEach(ruleVO -> {
              checkIfTablesEmpty(emptyDatasetTables, dataset, ruleVO);
            });
          }
        }
      });
      LOG.info(
              "Data Collection creation process for dataflowId {} stopped: there are SQL rules containing: {} errors", dataflowId,
              rulesWithError.size());
      if (stopAndNotifySQLErrors) {
        rulesOk = checkSQLRulesErrors(dataflowId, rulesOk, designs, rulesWithError, emptyDatasetTables);
      }
    }

    // remove from the list of designs the ones that are going to be referenceDatasets
    List<DesignDatasetVO> referenceDatasets = new ArrayList<>();
    List<String> referenceSchemasId = new ArrayList<>();
    designs.stream().forEach(dataset -> {
      boolean isReferenceSchema = isReferenceSchemaBySchemaId.computeIfAbsent(
                      dataset.getDatasetSchema(),
                      id -> datasetSchemaService.isReferenceSchema(id)
              );
      if (isReferenceSchema) {
        referenceDatasets.add(dataset);
        referenceSchemasId.add(dataset.getDatasetSchema());
        if (isCreation) {
          //we will update the materialized views for reference datasets
          LOG.info("Will update reference dataset with id {} and recreate materialized views", dataset.getId());
          datasetSchemaService.updateReferenceDataset(dataset.getId(), dataset.getDatasetSchema(),
              true);
          LOG.info("There are reference datasets for dataflowId {}. Deleting its export eu dataset integrations", dataflowId);
          integrationControllerZuul.deleteExportEuDatasetIntegration(dataset.getDatasetSchema());
        }
      }
    });
    designs.removeIf(design -> referenceDatasets.contains(design));

    // Now we have splitted the schemas between designs ("normal") schemas and schemas that are reference,
    // we have to check if there are links on reference datasets. If it is the case, then the links
    // can't point to normal schemas. If this happens, convert the type Link to Text
    checkLinksInReferenceDatasets(referenceDatasets, referenceSchemasId);

    // check if there are designs (or reference) to continue the process
    NotificationVO notificationErrorVO = NotificationVO.builder()
        .user(SecurityContextHolder.getContext().getAuthentication().getName())
        .dataflowId(dataflowId).build();
    if (Boolean.TRUE.equals(referenceDataflow) && referenceDatasets.isEmpty()) {
      LOG.error(
          "No reference schemas for dataflowId {}. So error in the process to create the reference dataset",
          dataflowId);
      releaseNotification(EventType.REFERENCE_DATAFLOW_PROCESS_FAILED_EVENT, notificationErrorVO);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          EEAErrorMessage.NOT_REFERENCE_TO_PROCESS);
    } else if (Boolean.FALSE.equals(referenceDataflow) && designs.isEmpty()) {
      LOG.error("No design datasets for dataflowId {}. So error creating the DC",
          dataflowId);
      releaseNotification(EventType.ADD_DATACOLLECTION_FAILED_EVENT, notificationErrorVO);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          EEAErrorMessage.NOT_DESIGN_TO_DATACOLLECTION);
    }

    if (rulesOk) {
      // 2. Get the representatives who are going to provide data
      List<RepresentativeVO> representatives = representativeControllerZuul
          .findRepresentativesByIdDataFlow(dataflowId).stream()
          .filter(representative -> !representative.getHasDatasets()).collect(Collectors.toList());

      if (representatives.isEmpty() && !referenceDataflow) {
        releaseLockAndNotification(dataflowId, "No representatives without datasets", isCreation,
            hasPk);
        return;
      }

      // 3. Get the providers associated with representatives
      List<DataProviderVO> dataProviders = new ArrayList<>();
      if (!representatives.isEmpty()) {
        dataProviders = representativeControllerZuul.findDataProvidersByIds(representatives.stream()
            .map(RepresentativeVO::getDataProviderId).collect(Collectors.toList()));
      }

      // 4. Map representatives to providers
      Map<Long, String> map = mapRepresentativesToProviders(representatives, dataProviders);

      LOG.info("Representatives have been mapped to providers during managing data collection process for dataflowId {}", dataflowId);

      List<Long> dataCollectionIds = new ArrayList<>();
      Map<Long, List<String>> datasetIdsEmails = new HashMap<>();
      Map<Long, List<String>> referenceDatasetIdsEmails = new HashMap<>();
      Map<Long, String> datasetIdsAndSchemaIds = new HashMap<>();
      List<Long> euDatasetIds = new ArrayList<>();

      try (Connection connection = metabaseDataSource.getConnection();
          Statement statement = connection.createStatement()) {

        processDataCollectionAndRoles(dataflowId, dueDate, isCreation, manualCheck, time, designs,
            referenceDatasets, representatives, map, dataCollectionIds, datasetIdsEmails,
            referenceDatasetIdsEmails, datasetIdsAndSchemaIds, euDatasetIds, connection, statement,
            referenceDataflow, isBigDataflow);

      } catch (SQLException e) {
        LOG.error("Error rolling back manageDataCollection for dataflowId {}. Message: {}", dataflowId, e.getMessage(), e);
      } catch (Exception e) {
        LOG.error("Unexpected error! Error in processDataCollectionAndRoles for dataflowId {}. Message: {}", dataflowId, e.getMessage());
        throw e;
      }
    }
  }

  private boolean checkEmptyTablesInReferenceDatasets(
          List<DesignDatasetVO> designs,
          Map<String, Boolean> isReferenceSchemaBySchemaId) {

    return designs.stream()
            .filter(dataset -> isReferenceSchemaBySchemaId.computeIfAbsent(
                    dataset.getDatasetSchema(),
                    id -> datasetSchemaService.isReferenceSchema(id)))
            .anyMatch(this::isReferenceDatasetTableEmpty);
  }

  private boolean isReferenceDatasetTableEmpty(DesignDatasetVO dataset) {
    DataSetMetabaseVO dataSetMetabaseVO =
            datasetMetabaseService.findDatasetMetabase(dataset.getId());

    DataSetSchema dataSetSchema =
            schemasRepository.findByIdDataSetSchema(
                    new ObjectId(dataSetMetabaseVO.getDatasetSchema()));

    for (TableSchema table : dataSetSchema.getTableSchemas()) {

      if (!Boolean.TRUE.equals(table.getToPrefill())) {
        continue;
      }

      S3PathResolver dataTableResolver = new S3PathResolver(
              dataSetMetabaseVO.getDataflowId(),
              dataSetMetabaseVO.getDataProviderId() != null
                      ? dataSetMetabaseVO.getDataProviderId()
                      : 0,
              dataSetMetabaseVO.getId(),
              table.getNameTableSchema());

      if (!s3Helper.checkFolderExist(
              dataTableResolver,
              S3_TABLE_NAME_FOLDER_PATH)) {
        return true;
      }

      if (bigDataDatasetService.isTableEmpty(dataTableResolver)) {
        return true;
      }
    }

    return false;
  }

  private void checkIfTablesEmpty(List<Long> emptyDatasetTables, DesignDatasetVO dataset, RuleVO ruleVO) {
    DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(dataset.getId());
    DataSetSchema dataSetSchema = schemasRepository.findByIdDataSetSchema(new ObjectId(dataSetMetabaseVO.getDatasetSchema()));
    String prefilledTableName = null;
    if (ruleVO.getType().equals(EntityTypeEnum.TABLE)) {
      prefilledTableName = dataSetSchema.getTableSchemas().stream().filter(t -> t.getIdTableSchema().toString().equals(ruleVO.getReferenceId()) && Boolean.TRUE.equals(t.getToPrefill())).findFirst().map(TableSchema::getNameTableSchema).orElse(null);
    } else {
      for (TableSchema t : dataSetSchema.getTableSchemas()) {
        List<FieldSchema> fieldSchemas = t.getRecordSchema().getFieldSchema().stream().filter(f -> f.getIdFieldSchema().toString().equals(ruleVO.getReferenceId())).collect(Collectors.toList());
        if ((fieldSchemas.size() > 0 || t.getRecordSchema().getIdRecordSchema().toString().equals(ruleVO.getReferenceId())) && Boolean.TRUE.equals(t.getToPrefill())) {
          prefilledTableName = t.getNameTableSchema();
          break;
        }
      }
    }

    //could not find a prefilled table -> exit
    if (prefilledTableName == null) return;

    S3PathResolver dataTableResolver = new S3PathResolver(dataSetMetabaseVO.getDataflowId(), dataSetMetabaseVO.getDataProviderId() != null ? dataSetMetabaseVO.getDataProviderId() : 0, dataSetMetabaseVO.getId(), prefilledTableName);
    if (!s3Helper.checkFolderExist(dataTableResolver, S3_TABLE_NAME_FOLDER_PATH)) {
      emptyDatasetTables.add(dataset.getId());
    }
    else if (bigDataDatasetService.isTableEmpty(dataTableResolver)) {
      emptyDatasetTables.add(dataset.getId());
    }
  }


  /**
   * Check links in reference datasets.
   *
   * @param referenceDatasets the reference datasets
   * @param referenceSchemasId the reference schemas id
   */
  private void checkLinksInReferenceDatasets(List<DesignDatasetVO> referenceDatasets,
      List<String> referenceSchemasId) {
    referenceDatasets.stream().forEach(reference -> {
      DataSetSchemaVO schema = datasetSchemaService.getDataSchemaById(reference.getDatasetSchema());
      for (TableSchemaVO table : schema.getTableSchemas()) {
        for (FieldSchemaVO field : table.getRecordSchema().getFieldSchema()) {
          if ((DataType.LINK.equals(field.getType())
              || DataType.EXTERNAL_LINK.equals(field.getType()))
              && field.getReferencedField() != null
              && !referenceSchemasId.contains(field.getReferencedField().getIdDatasetSchema())) {
            // change type to Text and update
            field.setType(DataType.TEXT);
            try {
              datasetSchemaService.updateForeignRelation(reference.getId(), field,
                  reference.getDatasetSchema());
              DataType type = datasetSchemaService.updateFieldSchema(reference.getDatasetSchema(),
                  field, reference.getId(), false);
              datasetSchemaService.propagateRulesAfterUpdateSchema(reference.getDatasetSchema(),
                  field, type, reference.getId());
            } catch (EEAException e) {
              LOG.error(
                  "Link from reference dataset to regular schema detected. Error trying to change the field to Text type. DatasetId {}.Message {}",
                  reference.getId(), e.getMessage(), e);
            }
          }
        }
      }
    });
  }


  /**
   * Check SQL rules errors.
   *
   * @param dataflowId the dataflow id
   * @param rulesOk the rules ok
   * @param designs the designs
   * @param rulesWithError the rules with error
   * @return true, if successful
   */
  private boolean checkSQLRulesErrors(Long dataflowId, boolean rulesOk,
      List<DesignDatasetVO> designs, List<Boolean> rulesWithError, List<Long> emptyDatasetTables) {
    long errorsCount = rulesWithError.stream().filter(ruleStatus -> Boolean.FALSE).count();
    int disabledRules = rulesControllerZuul.getAllDisabledRules(dataflowId, designs);
    if (errorsCount > 0 || disabledRules > 0) {
      NotificationVO notificationVO = NotificationVO.builder()
          .user(SecurityContextHolder.getContext().getAuthentication().getName())
          .dataflowId(dataflowId)
          .invalidRules(rulesControllerZuul.getAllUncheckedRules(dataflowId, designs))
          .disabledRules(disabledRules).emptyTable(emptyDatasetTables.size()>0).build();
      LOG.info("Data Collection creation proccess stopped: there are SQL rules containing errors");
      // remove lock
      Map<String, Object> createDataCollection = new HashMap<>();
      createDataCollection.put(LiteralConstants.SIGNATURE,
          LockSignature.CREATE_DATA_COLLECTION.getValue());
      createDataCollection.put(LiteralConstants.DATAFLOWID, dataflowId);
      lockService.removeLockByCriteria(createDataCollection);
      // release notification
      rulesOk = false;
      releaseNotification(EventType.DISABLE_RULES_ERROR_EVENT, notificationVO);
    } else if (emptyDatasetTables.size()>0) {
      NotificationVO notificationVO = NotificationVO.builder()
              .user(SecurityContextHolder.getContext().getAuthentication().getName())
              .dataflowId(dataflowId)
              .emptyTable(true).build();
      LOG.info("Data Collection creation proccess stopped: empty table(s) found");
      // remove lock
      Map<String, Object> createDataCollection = new HashMap<>();
      createDataCollection.put(LiteralConstants.SIGNATURE,
              LockSignature.CREATE_DATA_COLLECTION.getValue());
      createDataCollection.put(LiteralConstants.DATAFLOWID, dataflowId);
      lockService.removeLockByCriteria(createDataCollection);
      // release notification
      rulesOk = false;
      releaseNotification(EventType.EMPTY_TABLE_EVENT, notificationVO);
    }
    return rulesOk;
  }

  /**
   * Process data collection and roles.
   *
   * @param dataflowId the dataflow id
   * @param dueDate the due date
   * @param isCreation the is creation
   * @param manualCheck the manual check
   * @param time the time
   * @param designs the designs
   * @param referenceDatasets the reference datasets
   * @param representatives the representatives
   * @param map the map
   * @param dataCollectionIds the data collection ids
   * @param datasetIdsEmails the dataset ids emails
   * @param referenceDatasetIdsEmails the reference dataset ids emails
   * @param datasetIdsAndSchemaIds the dataset ids and schema ids
   * @param euDatasetIds the eu dataset ids
   * @param connection the connection
   * @param statement the statement
   * @param referenceDataflow the reference dataflow
   * @throws SQLException the SQL exception
   */
  private void processDataCollectionAndRoles(Long dataflowId, LocalDateTime dueDate,
      boolean isCreation, boolean manualCheck, String time, List<DesignDatasetVO> designs,
      List<DesignDatasetVO> referenceDatasets, List<RepresentativeVO> representatives,
      Map<Long, String> map, List<Long> dataCollectionIds, Map<Long, List<String>> datasetIdsEmails,
      Map<Long, List<String>> referenceDatasetIdsEmails, Map<Long, String> datasetIdsAndSchemaIds,
      List<Long> euDatasetIds, Connection connection, Statement statement,
      boolean referenceDataflow, boolean isBigDataflow) throws SQLException {
    try {
      connection.setAutoCommit(false);

      if (isCreation && !referenceDataflow) {
        // 5. Set dataflow to DRAFT
        statement.addBatch(String.format(UPDATE_DATAFLOW_STATUS, TypeStatusEnum.DRAFT, manualCheck,
            dueDate, dataflowId));
      } else if (isCreation && referenceDataflow) {
        // Set dataflow to DRAFT but keeping some attributes to null because we are in reference
        // dataflow
        statement.addBatch(String.format(UPDATE_REFERENCE_DATAFLOW_STATUS, TypeStatusEnum.DRAFT,
            manualCheck, dataflowId));
      }

      for (RepresentativeVO representative : representatives) {
        statement.addBatch(
            String.format(UPDATE_REPRESENTATIVE_HAS_DATASETS, true, representative.getId()));
      }
      List<Long> testDatasetIds = new ArrayList<>();
      List<Long> referenceDatasetIds = new ArrayList<>();

      List<FKDataCollection> newReportingDatasetsRegistry = new ArrayList<>();
      List<FKDataCollection> newDCsRegistry = new ArrayList<>();
      List<FKDataCollection> newEUsRegistry = new ArrayList<>();
      List<FKDataCollection> newTESTsRegistry = new ArrayList<>();
      List<FKDataCollection> newReferencesRegistry = new ArrayList<>();


      List<IntegrityDataCollection> lIntegrityDataCollections = new ArrayList<>();
      if (!referenceDataflow) {
        for (DesignDatasetVO design : designs) {
          RulesSchemaVO rulesSchemaVO =
              rulesControllerZuul.findRuleSchemaByDatasetId(design.getDatasetSchema(), dataflowId);
          List<IntegrityVO> integritieVOs = findIntegrityVO(rulesSchemaVO);
          if (isCreation) {

            // 6. Create DataCollection in metabase
            Long dataCollectionId = persistDC(statement, design, time, dataflowId, dueDate);
            dataCollectionIds.add(dataCollectionId);
            datasetIdsAndSchemaIds.put(dataCollectionId, design.getDatasetSchema());

            // 6b. Create the EU Dataset
            Long euDatasetId = persistEU(statement, design, time, dataflowId);
            euDatasetIds.add(euDatasetId);
            datasetIdsAndSchemaIds.put(euDatasetId, design.getDatasetSchema());

            // 6c. Create Test Dataset in metabase
            Long testDatasetId = persistTest(statement, design, time, dataflowId);
            testDatasetIds.add(testDatasetId);
            datasetIdsAndSchemaIds.put(testDatasetId, design.getDatasetSchema());

            if(Boolean.TRUE.equals(isBigDataflow)){
              //#297461 create prefilled tables for test dataset if needed
              bigDataDatasetService.createPrefilledTables(design.getId(), design.getDatasetSchema(), testDatasetId, 0L, null);

              //create empty tables if needed
              DataSetMetabaseVO testDataset = new DataSetMetabaseVO();
              testDataset.setId(testDatasetId);
              testDataset.setDataflowId(dataflowId);
              testDataset.setDatasetSchema(design.getDatasetSchema());
              testDataset.setDatasetTypeEnum(DatasetTypeEnum.TEST);
              LOG.info("Creating empty tables if needed for test dataset {}", testDataset.getId());
              createEmptyTables.runCreationForOneDataset(testDataset);

              //create views for non-prefilled tables if needed
              bigDataDatasetService.createViewsForNewDataset(design.getId(), testDatasetId, 0L);
            }


            prepareFKAndIntegrityForEUandDC(dataCollectionId, newDCsRegistry,
                lIntegrityDataCollections, design, integritieVOs);
            prepareFKAndIntegrityForEUandDC(euDatasetId, newEUsRegistry, lIntegrityDataCollections,
                design, integritieVOs);
            prepareFKAndIntegrityForEUandDC(testDatasetId, newTESTsRegistry,
                lIntegrityDataCollections, design, integritieVOs);
          }

          // 7. Create Reporting Dataset in metabase
          createReportingDatasetInMetabase(dataflowId, time, representatives, map, datasetIdsEmails,
              datasetIdsAndSchemaIds, statement, newReportingDatasetsRegistry,
              lIntegrityDataCollections, design, integritieVOs);

        }
      }
      // Reference datasets
      for (DesignDatasetVO referenceDataset : referenceDatasets) {
        if (isCreation) {
          // 6d. Create Reference Dataset in metabase
          Long referenceDatasetId =
              persistReferenceDataset(statement, referenceDataset, time, dataflowId);
          referenceDatasetIds.add(referenceDatasetId);
          datasetIdsAndSchemaIds.put(referenceDatasetId, referenceDataset.getDatasetSchema());
          for (RepresentativeVO representative : representatives) {
            List<String> emails = representative.getLeadReporters().stream()
                .filter(leadReporter -> !Boolean.TRUE.equals(leadReporter.getInvalid()))
                .map(LeadReporterVO::getEmail).collect(Collectors.toList());
            if (!emails.isEmpty()) {
              if (referenceDatasetIdsEmails.containsKey(referenceDatasetId)) {
                referenceDatasetIdsEmails.get(referenceDatasetId).addAll(emails);
              } else {
                referenceDatasetIdsEmails.put(referenceDatasetId, emails);
              }
            } else {
              if (!referenceDatasetIdsEmails.containsKey(referenceDatasetId)) {
                referenceDatasetIdsEmails.put(referenceDatasetId, new ArrayList<>());
              }
            }
          }
          RulesSchemaVO rulesSchemaVO = rulesControllerZuul
              .findRuleSchemaByDatasetId(referenceDataset.getDatasetSchema(), dataflowId);
          List<IntegrityVO> integritieVOs = findIntegrityVO(rulesSchemaVO);
          prepareFKAndIntegrityForEUandDC(referenceDatasetId, newReferencesRegistry,
              lIntegrityDataCollections, referenceDataset, integritieVOs);

          if(Boolean.TRUE.equals(isBigDataflow)) {
            //#297461 create empty tables if needed for green reference dataset
            DataSetMetabaseVO referenceDatasetMetabaseVO = new DataSetMetabaseVO();
            referenceDatasetMetabaseVO.setId(referenceDataset.getId());
            referenceDatasetMetabaseVO.setDataflowId(dataflowId);
            referenceDatasetMetabaseVO.setDatasetSchema(referenceDataset.getDatasetSchema());
            referenceDatasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.DESIGN); //set to design not reference because we create tables for the green reference dataset
            LOG.info("Creating empty tables if needed for reference dataset {}", referenceDatasetMetabaseVO.getId());
            createEmptyTables.runCreationForOneDataset(referenceDatasetMetabaseVO);

            //create views for non-prefilled tables if needed
            bigDataDatasetService.createViewsForNewDataset(referenceDataset.getId(), referenceDataset.getId(), 0L);
          }
        }
      }

      statement.executeBatch();
      // 8. Create permissions

      // add the reference datasets to the permission code block if we are updating the
      // datacollection, adding new reporters
      if (!isCreation) {
        List<ReferenceDataset> references = referenceDatasetRepository.findByDataflowId(dataflowId);
        references.stream().forEach(r -> {
          referenceDatasetIds.add(r.getId());
          for (RepresentativeVO representative : representatives) {
            List<String> emails = representative.getLeadReporters().stream()
                .filter(leadReporter -> !Boolean.TRUE.equals(leadReporter.getInvalid()))
                .map(LeadReporterVO::getEmail).collect(Collectors.toList());
            if (!emails.isEmpty()) {
              if (referenceDatasetIdsEmails.containsKey(r.getId())) {
                referenceDatasetIdsEmails.get(r.getId()).addAll(emails);
              } else {
                referenceDatasetIdsEmails.put(r.getId(), emails);
              }
            } else {
              if (!referenceDatasetIdsEmails.containsKey(r.getId())) {
                referenceDatasetIdsEmails.put(r.getId(), new ArrayList<>());
              }
            }
          }
        });
      }


      createPermissions(datasetIdsEmails, referenceDatasetIdsEmails, dataCollectionIds,
          euDatasetIds, testDatasetIds, referenceDatasetIds, dataflowId, isCreation);

      // 9. Delete editors
      removePermissionEditors(dataflowId);

      connection.commit();
      // Add into the foreign_relations table from metabase the dataset origin-destination
      // relation, if applies
      addForeignRelationsFromNewReportings(newReportingDatasetsRegistry);
      addForeignRelationsFromNewDCandEUs(newDCsRegistry);
      addForeignRelationsFromNewDCandEUs(newEUsRegistry);
      addForeignRelationsFromNewDCandEUs(newTESTsRegistry);
      addForeignRelationsFromNewDCandEUs(newReferencesRegistry);
      if (lIntegrityDataCollections != null) {
        addDatasetForeignRelations(lIntegrityDataCollections);
      }
      LOG.info("Metabase changes completed on DataCollection creation");

      // 10. Create schemas for each dataset
      recordStoreControllerZuul.createSchemas(datasetIdsAndSchemaIds, dataflowId, isCreation, true);
    } catch (SQLException e) {
      LOG.error("Error persisting changes. Rolling back...", e);
      releaseLockAndRollback(connection, dataflowId, isCreation);
    } catch (Exception e) {
      LOG.error("Error creating permissions. Rolling back...", e);
      releaseLockAndRollback(connection, dataflowId, isCreation);
    } finally {
      connection.setAutoCommit(true);
    }
  }

  /**
   * Persist test.
   *
   * @param metabaseStatement the metabase statement
   * @param design the design
   * @param time the time
   * @param dataflowId the dataflow id
   * @return the long
   * @throws SQLException the SQL exception
   */
  private Long persistTest(Statement metabaseStatement, DesignDatasetVO design, String time,
      Long dataflowId) throws SQLException {
    try (ResultSet rs = metabaseStatement.executeQuery(String.format(INSERT_TEST_INTO_DATASET, time,
        dataflowId, String.format(NAME_TEST, design.getDataSetName().replace("'", "''")),
        design.getDatasetSchema()))) {
      rs.next();
      Long datasetId = rs.getLong(1);
      metabaseStatement.addBatch(String.format(INSERT_TEST_INTO_TEST_DATASET, datasetId));
      metabaseStatement.addBatch(String.format(INSERT_INTO_PARTITION_DATASET, datasetId));
      return datasetId;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in persistTest for dataflowId {}. Message: {}", dataflowId, e.getMessage());
      throw e;
    }
  }

  /**
   * Map representatives to providers.
   *
   * @param representatives the representatives
   * @param dataProviders the data providers
   * @return the map
   */
  private Map<Long, String> mapRepresentativesToProviders(List<RepresentativeVO> representatives,
      List<DataProviderVO> dataProviders) {
    Map<Long, String> map = new HashMap<>();
    for (RepresentativeVO representative : representatives) {
      for (DataProviderVO dataProvider : dataProviders) {
        if (dataProvider.getId().equals(representative.getDataProviderId())) {
          map.put(representative.getDataProviderId(), dataProvider.getLabel());
          dataProviders.remove(dataProvider);
          break;
        }
      }
    }
    return map;
  }

  /**
   * Creates the reporting dataset in metabase.
   *
   * @param dataflowId the dataflow id
   * @param time the time
   * @param representatives the representatives
   * @param map the map
   * @param datasetIdsEmails the dataset ids emails
   * @param datasetIdsAndSchemaIds the dataset ids and schema ids
   * @param statement the statement
   * @param newReportingDatasetsRegistry the new reporting datasets registry
   * @param lIntegrityDataCollections the l integrity data collections
   * @param design the design
   * @param integritieVOs the integritie V os
   * @throws SQLException the SQL exception
   */
  private void createReportingDatasetInMetabase(Long dataflowId, String time,
      List<RepresentativeVO> representatives, Map<Long, String> map,
      Map<Long, List<String>> datasetIdsEmails, Map<Long, String> datasetIdsAndSchemaIds,
      Statement statement, List<FKDataCollection> newReportingDatasetsRegistry,
      List<IntegrityDataCollection> lIntegrityDataCollections, DesignDatasetVO design,
      List<IntegrityVO> integritieVOs) throws Exception {
    for (RepresentativeVO representative : representatives) {
      // Here we save the reporting datasets.
      Long datasetId = persistRD(statement, design, representative, time, dataflowId,
          map.get(representative.getDataProviderId()));
      List<String> emails = representative.getLeadReporters().stream().map(LeadReporterVO::getEmail)
          .collect(Collectors.toList());
      if (emails.isEmpty()) {
        datasetIdsEmails.put(datasetId, null);
      } else {
        datasetIdsEmails.put(datasetId, emails);
      }
      datasetIdsAndSchemaIds.put(datasetId, design.getDatasetSchema());

      FKDataCollection newReporting = new FKDataCollection();
      newReporting.setRepresentative(map.get(representative.getDataProviderId()));
      newReporting.setIdDatasetSchemaOrigin(design.getDatasetSchema());
      newReporting.setIdDatasetOrigin(datasetId);
      newReporting
          .setFks(datasetSchemaService.getReferencedFieldsBySchema(design.getDatasetSchema()));
      newReportingDatasetsRegistry.add(newReporting);
      if (!integritieVOs.isEmpty()) {
        for (IntegrityVO integritieVO : integritieVOs) {
          IntegrityDataCollection integrityDataCollection = new IntegrityDataCollection();
          integrityDataCollection.setIdDatasetOrigin(datasetId);
          integrityDataCollection.setIdDatasetSchemaOrigin(design.getDatasetSchema());
          integrityDataCollection.setDataProviderId(representative.getDataProviderId());
          integrityDataCollection
              .setIdDatasetSchemaReferenced(integritieVO.getReferencedDatasetSchemaId());
          lIntegrityDataCollections.add(integrityDataCollection);
        }
      }

      Boolean isBigDataflow = dataflowControllerZuul.isBigDataflow(dataflowId);
      if(Boolean.TRUE.equals(isBigDataflow)){
        //#297461 create prefilled tables for reporting dataset if needed
        bigDataDatasetService.createPrefilledTables(design.getId(), design.getDatasetSchema(), datasetId, representative.getDataProviderId(), null);

        //create empty tables if needed
        DataSetMetabaseVO reportingDataset = new DataSetMetabaseVO();
        reportingDataset.setId(datasetId);
        reportingDataset.setDataflowId(dataflowId);
        reportingDataset.setDataProviderId(representative.getDataProviderId());
        reportingDataset.setDatasetSchema(design.getDatasetSchema());
        reportingDataset.setDatasetTypeEnum(DatasetTypeEnum.REPORTING); //set to design not reference because we create tables for the green reference dataset
        LOG.info("Creating empty tables if needed for reporting dataset {}", reportingDataset.getId());
        createEmptyTables.runCreationForOneDataset(reportingDataset);

        //create views for non-prefilled tables if needed
        bigDataDatasetService.createViewsForNewDataset(design.getId(), datasetId, representative.getDataProviderId());
      }
    }
  }

  /**
   * Prepare FK and integrity for E uand DC.
   *
   * @param datasetIdFromDCorEU the dataset id from D cor EU
   * @param newDCandEUsRegistry the new D cand E us registry
   * @param lIntegrityDataCollections the l integrity data collections
   * @param design the design
   * @param integritieVOs the integritie V os
   */
  private void prepareFKAndIntegrityForEUandDC(Long datasetIdFromDCorEU,
      List<FKDataCollection> newDCandEUsRegistry,
      List<IntegrityDataCollection> lIntegrityDataCollections, DesignDatasetVO design,
      List<IntegrityVO> integritieVOs) {

    FKDataCollection newReporting = new FKDataCollection();
    newReporting.setIdDatasetSchemaOrigin(design.getDatasetSchema());
    newReporting.setIdDatasetOrigin(datasetIdFromDCorEU);
    newReporting
        .setFks(datasetSchemaService.getReferencedFieldsBySchema(design.getDatasetSchema()));
    newDCandEUsRegistry.add(newReporting);
    if (!integritieVOs.isEmpty()) {
      for (IntegrityVO integritieVO : integritieVOs) {
        IntegrityDataCollection integrityDataCollection = new IntegrityDataCollection();
        integrityDataCollection.setIdDatasetOrigin(datasetIdFromDCorEU);
        integrityDataCollection.setIdDatasetSchemaOrigin(design.getDatasetSchema());
        integrityDataCollection
            .setIdDatasetSchemaReferenced(integritieVO.getReferencedDatasetSchemaId());
        lIntegrityDataCollections.add(integrityDataCollection);
      }
    }
  }

  /**
   * Removes the permission editors.
   *
   * @param dataflowId the dataflow id
   */
  private void removePermissionEditors(Long dataflowId) {

    List<DesignDataset> designDatasetIds = designDatasetRepository.findByDataflowId(dataflowId);
    List<ResourceInfoVO> resources = new ArrayList<>();
    resources.add(resourceManagementControllerZuul.getResourceDetail(dataflowId,
        ResourceGroupEnum.DATAFLOW_EDITOR_WRITE));
    resources.add(resourceManagementControllerZuul.getResourceDetail(dataflowId,
        ResourceGroupEnum.DATAFLOW_EDITOR_READ));
    for (DesignDataset designDataset : designDatasetIds) {
      resources.add(resourceManagementControllerZuul.getResourceDetail(designDataset.getId(),
          ResourceGroupEnum.DATASCHEMA_EDITOR_READ));
      resources.add(resourceManagementControllerZuul.getResourceDetail(designDataset.getId(),
          ResourceGroupEnum.DATASCHEMA_EDITOR_WRITE));
    }
    resourceManagementControllerZuul.deleteResource(
        resources.parallelStream().filter(resourceinfoVO -> resourceinfoVO.getResourceId() != null)
            .collect(Collectors.toList()));
  }

  /**
   * Find integrity VO.
   *
   * @param rulesSchemaVO the rules schema VO
   * @return the list
   */
  List<IntegrityVO> findIntegrityVO(RulesSchemaVO rulesSchemaVO) {
    List<IntegrityVO> integritiesVO = new ArrayList<>();
    if (rulesSchemaVO != null && rulesSchemaVO.getRules() != null) {
      integritiesVO = rulesSchemaVO.getRules().stream()
          .filter(
              rule -> EntityTypeEnum.TABLE.equals(rule.getType()) && rule.getIntegrityVO() != null)
          .map(RuleVO::getIntegrityVO).collect(Collectors.toList());
    }
    return integritiesVO;
  }

  /**
   * Adds the dataset foreign relations.
   *
   * @param lIntegrityDataCollections the l integrity data collections
   */
  private void addDatasetForeignRelations(List<IntegrityDataCollection> lIntegrityDataCollections) {
    List<ForeignRelations> foreignRelationsList = new ArrayList<>();
    for (IntegrityDataCollection integrityDataCollection : lIntegrityDataCollections) {
      ForeignRelations foreignRelation = new ForeignRelations();
      DataSetMetabase datasetOrigin = new DataSetMetabase();
      datasetOrigin.setId(integrityDataCollection.getIdDatasetOrigin());
      foreignRelation.setIdDatasetOrigin(datasetOrigin);
      DataSetMetabase datasetDestination = new DataSetMetabase();
      DatasetTypeEnum typeDataset =
          datasetMetabaseService.getDatasetType(integrityDataCollection.getIdDatasetOrigin());
      if (DatasetTypeEnum.REPORTING.equals(typeDataset)) {
        Optional<DataSetMetabase> datasetMetabase =
            dataSetMetabaseRepository.findFirstByDatasetSchemaAndDataProviderIdOrderById(
                integrityDataCollection.getIdDatasetSchemaReferenced(),
                integrityDataCollection.getDataProviderId());
        if (datasetMetabase.isPresent()) {
          datasetDestination.setId(datasetMetabase.get().getId());
        } else {
          datasetDestination
              .setId(getReferenceDatasetId(integrityDataCollection.getIdDatasetSchemaReferenced()));
        }
      } else if (DatasetTypeEnum.COLLECTION.equals(typeDataset)) {
        Optional<DataCollection> datasetCollection = dataCollectionRepository
            .findFirstByDatasetSchema(integrityDataCollection.getIdDatasetSchemaReferenced());
        if (datasetCollection.isPresent()) {
          datasetDestination.setId(datasetCollection.get().getId());
        } else {
          datasetDestination
              .setId(getReferenceDatasetId(integrityDataCollection.getIdDatasetSchemaReferenced()));
        }
      } else if (DatasetTypeEnum.EUDATASET.equals(typeDataset)) {
        Optional<EUDataset> euDataset = euDatasetRepository
            .findFirstByDatasetSchema(integrityDataCollection.getIdDatasetSchemaReferenced());
        if (euDataset.isPresent()) {
          datasetDestination.setId(euDataset.get().getId());
        } else {
          datasetDestination
              .setId(getReferenceDatasetId(integrityDataCollection.getIdDatasetSchemaReferenced()));
        }
      } else if (DatasetTypeEnum.TEST.equals(typeDataset)) {
        Optional<TestDataset> testDataset = testDatasetRepository
            .findFirstByDatasetSchema(integrityDataCollection.getIdDatasetSchemaReferenced());
        if (testDataset.isPresent()) {
          datasetDestination.setId(testDataset.get().getId());
        } else {
          datasetDestination
              .setId(getReferenceDatasetId(integrityDataCollection.getIdDatasetSchemaReferenced()));
        }
      } else if (DatasetTypeEnum.REFERENCE.equals(typeDataset)) {
        Optional<ReferenceDataset> referenceDataset = referenceDatasetRepository
            .findFirstByDatasetSchema(integrityDataCollection.getIdDatasetSchemaReferenced());
        if (referenceDataset.isPresent()) {
          datasetDestination.setId(referenceDataset.get().getId());
        }
      }
      foreignRelation.setIdDatasetDestination(datasetDestination);
      foreignRelation.setIdPk(integrityDataCollection.getIdDatasetSchemaOrigin());
      foreignRelation.setIdFkOrigin(integrityDataCollection.getIdDatasetSchemaReferenced());
      foreignRelationsList.add(foreignRelation);
    }

    if (!foreignRelationsList.isEmpty()) {
      foreignRelationsRepository.saveAll(foreignRelationsList);
    }
  }


  /**
   * Gets the reference dataset id.
   *
   * @param datasetSchemaId the dataset schema id
   * @return the reference dataset id
   */
  private Long getReferenceDatasetId(String datasetSchemaId) {
    Long id = null;
    Optional<ReferenceDataset> referenceDataset =
        referenceDatasetRepository.findFirstByDatasetSchema(datasetSchemaId);
    if (referenceDataset.isPresent()) {
      id = referenceDataset.get().getId();
    }
    return id;
  }

  /**
   * Release lock and rollback.
   *
   * @param connection the connection
   * @param dataflowId the dataflow id
   * @param isCreation the is creation
   * @throws SQLException the SQL exception
   */
  private void releaseLockAndRollback(Connection connection, Long dataflowId, boolean isCreation)
      throws SQLException {

    releaseLockAndNotification(dataflowId, "Error creating datasets on the metabase", isCreation,
        true);
    connection.rollback();
  }

  /**
   * Persist DC.
   *
   * @param metabaseStatement the metabase statement
   * @param design the design
   * @param time the time
   * @param dataflowId the dataflow id
   * @param dueDate the due date
   * @return the long
   * @throws SQLException the SQL exception
   */
  private Long persistDC(Statement metabaseStatement, DesignDatasetVO design, String time,
      Long dataflowId, LocalDateTime dueDate) throws SQLException {
    try (ResultSet rs = metabaseStatement.executeQuery(String.format(INSERT_DC_INTO_DATASET, time,
        dataflowId, String.format(NAME_DC, design.getDataSetName().replace("'", "''")),
        design.getDatasetSchema()))) {
      rs.next();
      Long datasetId = rs.getLong(1);
      metabaseStatement.addBatch(String.format(INSERT_DC_INTO_DATA_COLLECTION, datasetId, dueDate));
      metabaseStatement.addBatch(String.format(INSERT_INTO_PARTITION_DATASET, datasetId));
      return datasetId;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in persistDC for dataflowId {}. Message: {}", dataflowId, e.getMessage());
      throw e;
    }
  }

  /**
   * Persist EU.
   *
   * @param metabaseStatement the metabase statement
   * @param design the design
   * @param time the time
   * @param dataflowId the dataflow id
   * @return the long
   * @throws SQLException the SQL exception
   */
  private Long persistEU(Statement metabaseStatement, DesignDatasetVO design, String time,
      Long dataflowId) throws SQLException {
    try (ResultSet rs = metabaseStatement.executeQuery(String.format(INSERT_EU_INTO_DATASET, time,
        dataflowId, String.format(NAME_EU, design.getDataSetName().replace("'", "''")),
        design.getDatasetSchema()))) {
      rs.next();
      Long datasetId = rs.getLong(1);
      metabaseStatement.addBatch(String.format(INSERT_EU_INTO_EU_DATASET, datasetId));
      metabaseStatement.addBatch(String.format(INSERT_INTO_PARTITION_DATASET, datasetId));
      return datasetId;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in persistEU for dataflowId {}. Message: {}", dataflowId, e.getMessage());
      throw e;
    }
  }

  /**
   * Persist RD.
   *
   * @param metabaseStatement the metabase statement
   * @param design the design
   * @param representative the representative
   * @param time the time
   * @param dataflowId the dataflow id
   * @param dataProviderLabel the data provider label
   * @return the long
   * @throws SQLException the SQL exception
   */
  private Long persistRD(Statement metabaseStatement, DesignDatasetVO design,
      RepresentativeVO representative, String time, Long dataflowId, String dataProviderLabel)
      throws SQLException {
    try (ResultSet rs = metabaseStatement.executeQuery(String.format(INSERT_RD_INTO_DATASET, time,
        dataflowId, dataProviderLabel.replace("'", "''"), design.getDatasetSchema(),
        representative.getDataProviderId()))) {
      rs.next();
      Long datasetId = rs.getLong(1);
      metabaseStatement.addBatch(String.format(INSERT_RD_INTO_REPORTING_DATASET, datasetId));
      metabaseStatement.addBatch(String.format(INSERT_INTO_PARTITION_DATASET, datasetId));
      return datasetId;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in persistRD for dataflowId {}. Message: {}", dataflowId, e.getMessage());
      throw e;
    }
  }


  /**
   * Persist reference dataset.
   *
   * @param metabaseStatement the metabase statement
   * @param design the design
   * @param time the time
   * @param dataflowId the dataflow id
   * @return the long
   * @throws SQLException the SQL exception
   */
  private Long persistReferenceDataset(Statement metabaseStatement, DesignDatasetVO design,
      String time, Long dataflowId) throws SQLException {
    try (ResultSet rs = metabaseStatement.executeQuery(String.format(INSERT_REFERENCE_INTO_DATASET,
        time, dataflowId, String.format(NAME_REFERENCE, design.getDataSetName().replace("'", "''")),
        design.getDatasetSchema()))) {
      rs.next();
      Long datasetId = rs.getLong(1);
      metabaseStatement.addBatch(String.format(INSERT_REFERENCE_INTO_REFERENCE_DATASET, datasetId));
      metabaseStatement.addBatch(String.format(INSERT_INTO_PARTITION_DATASET, datasetId));
      return datasetId;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in persistReferenceDataset for dataflowId {}. Message: {}", dataflowId, e.getMessage());
      throw e;
    }
  }


  /**
   * Creates the permissions.
   *
   * @param datasetIdsEmails the dataset ids emails
   * @param referenceDatasetIdsEmails the reference dataset ids emails
   * @param dataCollectionIds the data collection ids
   * @param euDatasetIds the eu dataset ids
   * @param testDatasetIds the test dataset ids
   * @param referenceDatasetIds the reference dataset ids
   * @param dataflowId the dataflow id
   * @param isCreation the is creation
   * @throws EEAException the EEA exception
   */
  private void createPermissions(Map<Long, List<String>> datasetIdsEmails,
      Map<Long, List<String>> referenceDatasetIdsEmails, List<Long> dataCollectionIds,
      List<Long> euDatasetIds, List<Long> testDatasetIds, List<Long> referenceDatasetIds,
      Long dataflowId, boolean isCreation) throws EEAException {

    List<ResourceInfoVO> groups = new ArrayList<>();
    List<ResourceAssignationVO> assignments = new ArrayList<>();

    createGroupsAndAssings(dataflowId, dataCollectionIds, euDatasetIds, testDatasetIds,
        referenceDatasetIds, datasetIdsEmails, referenceDatasetIdsEmails, groups, assignments,
        isCreation);

    // Persist changes in KeyCloak guaranteeing transactionality
    // Insert in chunks to prevent Hystrix timeout
    try {
      persistGroups(groups);
      LOG.info("Groups successfully created: dataflowId={}", dataflowId);

      persistAssignments(assignments);
      LOG.info("Users successfully assigned to groups: dataflowId={}", dataflowId);
    } catch (Exception e) {
      // Rollback group creation
      int size = groups.size();
      for (int i = 0; i < size; i += 10) {
        resourceManagementControllerZuul
            .deleteResourceByDatasetId(groups.subList(i, i + 10 > size ? size : i + 10).stream()
                .map(ResourceInfoVO::getResourceId).distinct().collect(Collectors.toList()));
      }
      throw new EEAException(e);
    }
  }

  /**
   * Persist groups.
   *
   * @param groups the groups
   */
  private void persistGroups(List<ResourceInfoVO> groups) {
    int size = groups.size();
    for (int i = 0; i < size; i += 10) {
      resourceManagementControllerZuul
          .createResources(groups.subList(i, i + 10 > size ? size : i + 10));
    }
  }

  /**
   * Persist assignments.
   *
   * @param providerAssignments the provider assignments
   */
  private void persistAssignments(List<ResourceAssignationVO> providerAssignments) {
    int size = providerAssignments.size();
    for (int i = 0; i < size; i += 10) {
      userManagementControllerZuul.addContributorsToResources(
          providerAssignments.subList(i, i + 10 > size ? size : i + 10));
    }
  }

  /**
   * Find users by group.
   *
   * @param group the group
   * @return the list
   */
  private List<UserRepresentationVO> findUsersByGroup(String group) {
    List<UserRepresentationVO> rtn = userManagementControllerZuul.getUsersByGroup(group);
    return null != rtn ? rtn : new ArrayList<>();
  }

  /**
   * Creates the groups and assings.
   *
   * @param dataflowId the dataflow id
   * @param dataCollectionIds the data collection ids
   * @param euDatasetIds the eu dataset ids
   * @param testDatasetIds the test dataset ids
   * @param referenceDatasetIds the reference dataset ids
   * @param datasetIdsEmails the dataset ids emails
   * @param referenceDatasetIdsEmails the reference dataset ids emails
   * @param groups the groups
   * @param assignments the assignments
   * @param isCreation the is creation
   */
  private void createGroupsAndAssings(Long dataflowId, List<Long> dataCollectionIds,
      List<Long> euDatasetIds, List<Long> testDatasetIds, List<Long> referenceDatasetIds,
      Map<Long, List<String>> datasetIdsEmails, Map<Long, List<String>> referenceDatasetIdsEmails,
      List<ResourceInfoVO> groups, List<ResourceAssignationVO> assignments, boolean isCreation) {

    List<UserRepresentationVO> stewards =
        findUsersByGroup(ResourceGroupEnum.DATAFLOW_STEWARD.getGroupName(dataflowId));
    List<UserRepresentationVO> custodians =
        findUsersByGroup(ResourceGroupEnum.DATAFLOW_CUSTODIAN.getGroupName(dataflowId));
    List<UserRepresentationVO> observers =
        findUsersByGroup(ResourceGroupEnum.DATAFLOW_OBSERVER.getGroupName(dataflowId));
    List<UserRepresentationVO> custodiansSupport =
        findUsersByGroup(ResourceGroupEnum.DATAFLOW_STEWARD_SUPPORT.getGroupName(dataflowId));

    for (Long dataCollectionId : dataCollectionIds) {

      // Create DataCollection-%s-DATA_STEWARD
      groups.add(createGroup(dataCollectionId, ResourceTypeEnum.DATA_COLLECTION,
          SecurityRoleEnum.DATA_STEWARD));

      // Create DataCollection-%s-DATA_CUSTODIAN
      groups.add(createGroup(dataCollectionId, ResourceTypeEnum.DATA_COLLECTION,
          SecurityRoleEnum.DATA_CUSTODIAN));

      // Create DataCollection-%s-DATA_OBSERVER
      groups.add(createGroup(dataCollectionId, ResourceTypeEnum.DATA_COLLECTION,
          SecurityRoleEnum.DATA_OBSERVER));

      // Create DataCollection-%s-STEWARD_SUPPORT
      groups.add(createGroup(dataCollectionId, ResourceTypeEnum.DATA_COLLECTION,
          SecurityRoleEnum.STEWARD_SUPPORT));

      // Assign DataCollection-%s-DATA_STEWARD
      for (UserRepresentationVO steward : stewards) {
        assignments.add(createAssignments(dataCollectionId, steward.getEmail(),
            ResourceGroupEnum.DATACOLLECTION_STEWARD));
      }

      // Assign DataCollection-%s-DATA_CUSTODIAN
      for (UserRepresentationVO custodian : custodians) {
        assignments.add(createAssignments(dataCollectionId, custodian.getEmail(),
            ResourceGroupEnum.DATACOLLECTION_CUSTODIAN));
      }

      // Assign DataCollection-%s-DATA_OBSERVER
      for (UserRepresentationVO observer : observers) {
        assignments.add(createAssignments(dataCollectionId, observer.getEmail(),
            ResourceGroupEnum.DATACOLLECTION_OBSERVER));
      }

      // Assign DataCollection-%s-STEWARD_SUPPORT
      for (UserRepresentationVO custodianSupport : custodiansSupport) {
        assignments.add(createAssignments(dataCollectionId, custodianSupport.getEmail(),
            ResourceGroupEnum.DATACOLLECTION_STEWARD_SUPPORT));
      }
    }

    for (Long euDatasetId : euDatasetIds) {

      // Create EUDataset-%s-DATA_STEWARD
      groups.add(
          createGroup(euDatasetId, ResourceTypeEnum.EU_DATASET, SecurityRoleEnum.DATA_STEWARD));

      // Create EUDataset-%s-DATA_CUSTODIAN
      groups.add(
          createGroup(euDatasetId, ResourceTypeEnum.EU_DATASET, SecurityRoleEnum.DATA_CUSTODIAN));

      // Create EUDataset-%s-DATA_OBSERVER
      groups.add(
          createGroup(euDatasetId, ResourceTypeEnum.EU_DATASET, SecurityRoleEnum.DATA_OBSERVER));


      // Create EUDataset-%s-STEWARD_SUPPORT
      groups.add(
          createGroup(euDatasetId, ResourceTypeEnum.EU_DATASET, SecurityRoleEnum.STEWARD_SUPPORT));


      // Assign DataCollection-%s-DATA_STEWARD
      for (UserRepresentationVO steward : stewards) {
        assignments.add(createAssignments(euDatasetId, steward.getEmail(),
            ResourceGroupEnum.EUDATASET_STEWARD));
      }

      // Assign EUDataset-%s-DATA_CUSTODIAN
      for (UserRepresentationVO custodian : custodians) {
        assignments.add(createAssignments(euDatasetId, custodian.getEmail(),
            ResourceGroupEnum.EUDATASET_CUSTODIAN));
      }

      // Assign EUDataset-%s-DATA_OBSERVER
      for (UserRepresentationVO observer : observers) {
        assignments.add(createAssignments(euDatasetId, observer.getEmail(),
            ResourceGroupEnum.EUDATASET_OBSERVER));
      }

      // Assign EUDataset-%s-STEWARD_SUPPORT
      for (UserRepresentationVO custodianSupport : custodiansSupport) {
        assignments.add(createAssignments(euDatasetId, custodianSupport.getEmail(),
            ResourceGroupEnum.EUDATASET_STEWARD_SUPPORT));
      }
    }

    for (Long testDatasetId : testDatasetIds) {

      // Create TestDataset-%s-DATA_STEWARD
      groups.add(
          createGroup(testDatasetId, ResourceTypeEnum.TEST_DATASET, SecurityRoleEnum.DATA_STEWARD));

      // Create TestDataset-%s-DATA_CUSTODIAN
      groups.add(createGroup(testDatasetId, ResourceTypeEnum.TEST_DATASET,
          SecurityRoleEnum.DATA_CUSTODIAN));

      // Create TestDataset-%s-STEWARD_SUPPORT
      groups.add(createGroup(testDatasetId, ResourceTypeEnum.TEST_DATASET,
          SecurityRoleEnum.STEWARD_SUPPORT));

      // Assign TestDataset-%s-DATA_STEWARD
      for (UserRepresentationVO steward : stewards) {
        assignments.add(createAssignments(testDatasetId, steward.getEmail(),
            ResourceGroupEnum.TESTDATASET_STEWARD));
      }

      // Assign TestDataset-%s-DATA_CUSTODIAN
      for (UserRepresentationVO custodian : custodians) {
        assignments.add(createAssignments(testDatasetId, custodian.getEmail(),
            ResourceGroupEnum.TESTDATASET_CUSTODIAN));
      }

      // Assign TestDataset-%s-STEWARD_SUPPORT
      for (UserRepresentationVO custodianSupport : custodiansSupport) {
        assignments.add(createAssignments(testDatasetId, custodianSupport.getEmail(),
            ResourceGroupEnum.TESTDATASET_STEWARD_SUPPORT));
      }
    }

    for (Long referenceDatasetId : referenceDatasetIds) {

      if (isCreation) {
        // Create ReferenceDataset-%s-DATA_STEWARD
        groups.add(createGroup(referenceDatasetId, ResourceTypeEnum.REFERENCE_DATASET,
            SecurityRoleEnum.DATA_STEWARD));

        // Create ReferenceDataset-%s-DATA_CUSTODIAN
        groups.add(createGroup(referenceDatasetId, ResourceTypeEnum.REFERENCE_DATASET,
            SecurityRoleEnum.DATA_CUSTODIAN));

        // Create ReferenceDataset-%s-DATA_OBSERVER
        groups.add(createGroup(referenceDatasetId, ResourceTypeEnum.REFERENCE_DATASET,
            SecurityRoleEnum.DATA_OBSERVER));

        // Create ReferenceDataset-%s-STEWARD_SUPPORT
        groups.add(createGroup(referenceDatasetId, ResourceTypeEnum.REFERENCE_DATASET,
            SecurityRoleEnum.STEWARD_SUPPORT));

        // Create ReferenceDataset-%s-LEAD_REPORTER
        groups.add(createGroup(referenceDatasetId, ResourceTypeEnum.REFERENCE_DATASET,
            SecurityRoleEnum.LEAD_REPORTER));

        // Assign ReferenceDataset-%s-DATA_STEWARD
        for (UserRepresentationVO steward : stewards) {
          assignments.add(createAssignments(referenceDatasetId, steward.getEmail(),
              ResourceGroupEnum.REFERENCEDATASET_STEWARD));
        }


        // Assign ReferenceDataset-%s-DATA_CUSTODIAN
        for (UserRepresentationVO custodian : custodians) {
          assignments.add(createAssignments(referenceDatasetId, custodian.getEmail(),
              ResourceGroupEnum.REFERENCEDATASET_CUSTODIAN));
        }

        // Observers
        for (UserRepresentationVO observer : observers) {
          assignments.add(createAssignments(referenceDatasetId, observer.getEmail(),
              ResourceGroupEnum.REFERENCEDATASET_OBSERVER));
        }

        // Assign ReferenceDataset-%s-STEWARD_SUPPORT
        for (UserRepresentationVO custodianSupport : custodiansSupport) {
          assignments.add(createAssignments(referenceDatasetId, custodianSupport.getEmail(),
              ResourceGroupEnum.REFERENCEDATASET_STEWARD_SUPPORT));
        }


      }

      // Assign reporters
      for (Map.Entry<Long, List<String>> entry : referenceDatasetIdsEmails.entrySet()) {
        if (null != entry.getValue()) {
          for (String email : entry.getValue()) {
            LOG.info("Assign to the user {} reference dataset {}", email, referenceDatasetId);
            assignments.add(createAssignments(referenceDatasetId, email,
                ResourceGroupEnum.REFERENCEDATASET_LEAD_REPORTER));

            // Assign Dataflow-%s-LEAD_REPORTER
            assignments.add(
                createAssignments(dataflowId, email, ResourceGroupEnum.DATAFLOW_LEAD_REPORTER));
          }
        }
      }
    }


    for (Map.Entry<Long, List<String>> entry : datasetIdsEmails.entrySet()) {

      // Create Dataset-%s-DATA_STEWARD
      groups.add(
          createGroup(entry.getKey(), ResourceTypeEnum.DATASET, SecurityRoleEnum.DATA_STEWARD));

      // Create Dataset-%s-DATA_CUSTODIAN
      groups.add(
          createGroup(entry.getKey(), ResourceTypeEnum.DATASET, SecurityRoleEnum.DATA_CUSTODIAN));

      // Create Dataset-%s-DATA_OBSERVER
      groups.add(
          createGroup(entry.getKey(), ResourceTypeEnum.DATASET, SecurityRoleEnum.DATA_OBSERVER));

      // Create Dataset-%s-STEWARD_SUPPORT
      groups.add(
          createGroup(entry.getKey(), ResourceTypeEnum.DATASET, SecurityRoleEnum.STEWARD_SUPPORT));

      // Create Dataset-%s-LEAD_REPORTER
      groups.add(
          createGroup(entry.getKey(), ResourceTypeEnum.DATASET, SecurityRoleEnum.LEAD_REPORTER));

      // Assign Dataset-%s-DATA_STEWARD
      for (UserRepresentationVO steward : stewards) {
        assignments.add(createAssignments(entry.getKey(), steward.getEmail(),
            ResourceGroupEnum.DATASET_STEWARD));
      }

      // Assign Dataset-%s-DATA_CUSTODIAN
      for (UserRepresentationVO custodian : custodians) {
        assignments.add(createAssignments(entry.getKey(), custodian.getEmail(),
            ResourceGroupEnum.DATASET_CUSTODIAN));
      }

      // Assign Dataset-%s-DATA_OBSERVER
      for (UserRepresentationVO observer : observers) {
        assignments.add(createAssignments(entry.getKey(), observer.getEmail(),
            ResourceGroupEnum.DATASET_OBSERVER));
      }

      // Assign Dataset-%s-STEWARD_SUPPORT
      for (UserRepresentationVO custodianSupport : custodiansSupport) {
        assignments.add(createAssignments(entry.getKey(), custodianSupport.getEmail(),
            ResourceGroupEnum.DATASET_STEWARD_SUPPORT));
      }

      if (null != entry.getValue()) {
        for (String email : entry.getValue()) {
          // Assign Dataset-%s-LEAD_REPORTER
          assignments.add(
              createAssignments(entry.getKey(), email, ResourceGroupEnum.DATASET_LEAD_REPORTER));

          // Assign Dataflow-%s-LEAD_REPORTER
          assignments
              .add(createAssignments(dataflowId, email, ResourceGroupEnum.DATAFLOW_LEAD_REPORTER));
        }
      }
    }
  }

  /**
   * Creates the group.
   *
   * @param datasetId the dataset id
   * @param type the type
   * @param role the role
   *
   * @return the resource info VO
   */
  private ResourceInfoVO createGroup(Long datasetId, ResourceTypeEnum type, SecurityRoleEnum role) {

    ResourceInfoVO resourceInfoVO = new ResourceInfoVO();
    resourceInfoVO.setResourceId(datasetId);
    resourceInfoVO.setResourceTypeEnum(type);
    resourceInfoVO.setSecurityRoleEnum(role);
    resourceInfoVO.setName(type + "-" + datasetId + "-" + role);

    return resourceInfoVO;
  }

  /**
   * Creates the assignments.
   *
   * @param id the id
   * @param email the email
   * @param group the group
   *
   * @return the resource assignation VO
   */
  private ResourceAssignationVO createAssignments(Long id, String email, ResourceGroupEnum group) {

    ResourceAssignationVO resource = new ResourceAssignationVO();
    resource.setResourceId(id);
    resource.setEmail(email);
    resource.setResourceGroup(group);

    return resource;
  }


  /**
   * Find id dataset destination.
   *
   * @param idDatasetSchemaDestination the id dataset schema destination
   * @param listFkData the list fk data
   *
   * @return the long
   */
  private Long findIdDatasetDestination(String idDatasetSchemaDestination,
      List<FKDataCollection> listFkData) {
    Long idDataset = 0L;
    Optional<FKDataCollection> fk = listFkData.stream()
        .filter(fkey -> fkey.getIdDatasetSchemaOrigin().equals(idDatasetSchemaDestination))
        .findFirst();
    if (fk.isPresent()) {
      idDataset = fk.get().getIdDatasetOrigin();
    }
    return idDataset;
  }

  /**
   * Adds the foreign relations from new reportings.
   *
   * @param datasetsRegistry the datasets registry
   */
  @Override
  public void addForeignRelationsFromNewReportings(List<FKDataCollection> datasetsRegistry) {
    List<ForeignRelations> foreignRelations = new ArrayList<>();
    Map<String, List<FKDataCollection>> groupByRepresentative = datasetsRegistry.stream()
        .collect(Collectors.groupingBy(FKDataCollection::getRepresentative));

    groupByRepresentative.forEach((representative, listFkData) -> {
      for (FKDataCollection fkData : listFkData) {
        if (fkData.getFks() != null && !fkData.getFks().isEmpty()) {
          for (ReferencedFieldSchema referenced : fkData.getFks()) {
            ForeignRelations foreign = new ForeignRelations();
            foreign.setIdPk(referenced.getIdPk().toString());
            DataSetMetabase dsOrigin = new DataSetMetabase();
            dsOrigin.setId(fkData.getIdDatasetOrigin());
            foreign.setIdDatasetOrigin(dsOrigin);
            DataSetMetabase dsDestination = new DataSetMetabase();
            // check if the FK points to a reference dataset
            ReferenceDataset referenceDataset = referenceDatasetRepository
                .findFirstByDatasetSchema(referenced.getIdDatasetSchema().toString()).orElse(null);
            if (referenceDataset != null) {
              dsDestination.setId(referenceDataset.getId());
            } else {
              dsDestination.setId(
                  findIdDatasetDestination(referenced.getIdDatasetSchema().toString(), listFkData));
            }
            foreign.setIdDatasetDestination(dsDestination);
            foreignRelations.add(foreign);
          }
        }
      }

    });
    // Save all the FK relations between datasets into the metabase
    if (!foreignRelations.isEmpty()) {
      foreignRelationsRepository.saveAll(foreignRelations);
    }
  }


  /**
   * Adds the foreign relations from new DC and EUs.
   *
   * @param newDCandEUsRegistry the new DC and EUs registry
   */
  private void addForeignRelationsFromNewDCandEUs(List<FKDataCollection> newDCandEUsRegistry) {
    List<ForeignRelations> foreignRelations = new ArrayList<>();

    for (FKDataCollection fkData : newDCandEUsRegistry) {
      if (fkData.getFks() != null && !fkData.getFks().isEmpty()) {
        for (ReferencedFieldSchema referenced : fkData.getFks()) {
          ForeignRelations foreign = new ForeignRelations();
          foreign.setIdPk(referenced.getIdPk().toString());
          DataSetMetabase dsOrigin = new DataSetMetabase();
          dsOrigin.setId(fkData.getIdDatasetOrigin());
          foreign.setIdDatasetOrigin(dsOrigin);
          DataSetMetabase dsDestination = new DataSetMetabase();
          // check if the FK points to a reference dataset
          ReferenceDataset referenceDataset = referenceDatasetRepository
              .findFirstByDatasetSchema(referenced.getIdDatasetSchema().toString()).orElse(null);
          if (referenceDataset != null) {
            dsDestination.setId(referenceDataset.getId());
          } else {
            dsDestination.setId(findIdDatasetDestination(referenced.getIdDatasetSchema().toString(),
                newDCandEUsRegistry));
          }
          foreign.setIdDatasetDestination(dsDestination);
          foreignRelations.add(foreign);
        }
      }
    }

    // Save all the FK relations between dc and eus into the metabase
    if (!foreignRelations.isEmpty()) {
      foreignRelationsRepository.saveAll(foreignRelations);
    }
  }


  /**
   * Release notification.
   *
   * @param eventType the event type
   * @param notificationVO the notification VO
   */
  private void releaseNotification(EventType eventType, NotificationVO notificationVO) {
    try {
      kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);
    } catch (EEAException e) {
      LOG.error("Unable to release notification: {}, {}", eventType, notificationVO);
    }
  }

  /**
   * Check if schemas have pk.
   *
   * @param designs the designs
   * @return true, if successful
   */
  public boolean checkIfSchemasHavePk(List<DesignDatasetVO> designs) {
    return designs.stream()
        .allMatch(design -> datasetSchemaService.getDataSchemaById(design.getDatasetSchema())
            .getTableSchemas().stream()
            .allMatch(tableSchema -> tableSchema.getRecordSchema().getFieldSchema().stream()
                .anyMatch(fieldSchema -> Boolean.TRUE.equals(fieldSchema.getPk()))));
  }

  /**
   * Gets the data collection id by dataset schema id
   *
   * @param datasetSchemaId the dataset schema id
   * @return the data collection id
   */
  @Override
  public Long findDataCollectionIdByDatasetSchemaId(String datasetSchemaId){
    Optional<DataCollection> dataCollectionOptional = dataCollectionRepository.findFirstByDatasetSchema(datasetSchemaId);
    if(dataCollectionOptional.isPresent()){
      return dataCollectionOptional.get().getId();
    }
    return null;
  }
}
