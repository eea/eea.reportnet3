package org.eea.dataset.controller;

import com.netflix.hystrix.contrib.javanica.annotation.HystrixCommand;
import com.netflix.hystrix.contrib.javanica.annotation.HystrixProperty;
import io.swagger.annotations.*;
import lombok.SneakyThrows;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.eea.dataset.persistence.metabase.domain.DatasetTable;
import org.eea.dataset.service.model.ImportFileInDremioInfo;
import org.eea.lock.redis.LockEnum;
import org.eea.lock.redis.RedisLockService;
import org.eea.utils.UtilityClass;
import org.eea.dataset.mapper.HelperMultipartFileMapper;
import org.eea.dataset.persistence.data.domain.AttachmentValue;
import org.eea.dataset.persistence.metabase.domain.DesignDataset;
import org.eea.dataset.service.*;
import org.eea.dataset.service.helper.DeleteHelper;
import org.eea.dataset.service.helper.FileTreatmentHelper;
import org.eea.dataset.service.helper.UpdateRecordHelper;
import org.eea.dataset.service.impl.ReferenceDatasetServiceImpl;
import org.eea.dataset.service.model.TruncateDataset;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.communication.NotificationController.NotificationControllerZuul;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetController;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.vo.communication.UserNotificationContentVO;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataflow.enums.IntegrationOperationTypeEnum;
import org.eea.interfaces.vo.dataset.*;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.enums.EntityTypeEnum;
import org.eea.interfaces.vo.dataset.enums.ErrorTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.*;
import org.eea.interfaces.vo.lock.LockVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.orchestrator.JobPresignedUrlInfo;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.interfaces.vo.orchestrator.enums.JobInfoEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobTypeEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.validation.TaskVO;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.domain.NotificationVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.annotation.LockCriteria;
import org.eea.lock.annotation.LockMethod;
import org.eea.lock.service.LockService;
import org.eea.thread.ThreadPropertiesManager;
import org.eea.utils.LiteralConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.task.DelegatingSecurityContextAsyncTaskExecutor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.DefaultMultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

import static org.eea.dataset.persistence.data.repository.RecordRepositoryImpl.isReservedSqlWord;
import static org.eea.interfaces.vo.dataset.enums.FileTypeEnum.CSV;
import static org.eea.utils.LiteralConstants.*;

/**
 * The Class DatasetControllerImpl.
 */
@RestController
@RequestMapping("/dataset")
@Api(tags = "Datasets : Dataset Manager")
public class DatasetControllerImpl implements DatasetController {

  /** The Constant LOG. */
  private static final Logger LOG = LoggerFactory.getLogger(DatasetControllerImpl.class);

  /** The dataset service. */
  @Autowired
  @Qualifier("proxyDatasetService")
  private DatasetService datasetService;

  /** The update record helper. */
  @Autowired
  private UpdateRecordHelper updateRecordHelper;

  /** The delete helper. */
  @Autowired
  private DeleteHelper deleteHelper;

  /** The dataset metabase service. */
  @Autowired
  private DatasetMetabaseService datasetMetabaseService;

  @Autowired
  private KafkaSenderUtils kafkaSenderUtils;

  /** The dataset schema service. */
  @Autowired
  private DatasetSchemaService datasetSchemaService;

  /** The Reference dataset service. */
  @Autowired
  private ReferenceDatasetServiceImpl referenceDatasetServiceImpl;

  /** The file treatment helper. */
  @Autowired
  private FileTreatmentHelper fileTreatmentHelper;

  /** The lock service. */
  @Autowired
  private LockService lockService;

  /** The notification controller zuul. */
  @Autowired
  private NotificationControllerZuul notificationControllerZuul;

  /** The job controller zuul */
  @Autowired
  private JobControllerZuul jobControllerZuul;

  /** The dataflow controller zuul */
  @Autowired
  private DataFlowControllerZuul dataFlowControllerZuul;

  /** The datalake service */
  @Autowired
  private DataLakeDataRetrieverFactory dataLakeDataRetrieverFactory;

  /** The big data dataset service */
  @Autowired
  private BigDataDatasetService bigDataDatasetService;

  @Autowired
  private DatasetTableService datasetTableService;

  @Autowired
  private TableDataRetriever tableDataRetriever;

  @Autowired
  private StatisticsService statisticsService;

  @Autowired
  private CreateEmptyTables createEmptyTables;

  @Autowired
  public RepresentativeControllerZuul representativeControllerZuul;

  @Autowired
  private RedisLockService redisLockService;

  private static final long conversionLockExpirationInMillis = 900000L;

  @Autowired
  private DatasetMetabaseControllerImpl datasetMetabaseControllerImpl;

  @Override
  @GetMapping("/list-imported-files")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Returns all imported files for a given dataset")
  @ApiResponses({
          @ApiResponse(code = 200, message = "List of imported files returned successfully"),
          @ApiResponse(code = 400, message = "Invalid request parameters"),
          @ApiResponse(code = 500, message = "Unexpected server error")}
  )
  public List<ImportedFilesDirectoriesVO> listImportedFiles(
          @RequestParam("datasetId") Long datasetId) {
    try {
      return fileTreatmentHelper.listImportedFiles(datasetId);
    } catch (EEAException e) {
      // return new ArrayList so the front-end doesn't show an error message if there was no import at this dataset
      return new ArrayList<>();
    } catch (Exception e) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              "Unable to complete request of listing files for dataset Id " + datasetId);
    }
  }

  @Override
  @GetMapping("/download-imported-file")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Downloads a specific imported file for a given dataset and a given filename")
  @ApiResponses({
          @ApiResponse(code = 200, message = "File downloaded successfully"),
          @ApiResponse(code = 404, message = "File not found"),
          @ApiResponse(code = 500, message = "Unexpected server error")
  })
  public ResponseEntity<?> downloadImportedFile(
          @RequestParam("dataflowId") Long dataflowId,
          @RequestParam("datasetId") Long datasetId,
          @RequestParam("fileName") String fileName) {
    NotificationVO notificationVO = new NotificationVO();
    notificationVO.setDataflowId(dataflowId);
    notificationVO.setDatasetId(datasetId);
    notificationVO.setUser(SecurityContextHolder.getContext().getAuthentication().getName());
    notificationVO.setFileName(fileName);
    EventType eventType = EventType.DOWNLOAD_IMPORTED_FILE_STARTED_EVENT;

    try {
      kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);

      return fileTreatmentHelper.downloadImportedFile(dataflowId, datasetId, fileName);
    } catch (EEAException e) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
    } catch (Exception e) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              "Unable to complete file download for datasetId " + datasetId);
    }
  }

  /**
   * Gets the data tables values.
   *
   * @param datasetId the dataset id
   * @param idTableSchema the id table schema
   * @param pageNum the page num
   * @param pageSize the page size
   * @param fields the fields
   * @param levelError the level error
   * @param idRules the id rules
   * @param fieldSchemaId the id field schema
   * @param fieldValue the field value
   * @return the data tables values
   */
  @Override
  @HystrixCommand
  @GetMapping("TableValueDataset/{id}")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Get table data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully get data"),
          @ApiResponse(code = 400, message = "Dataset id incorrect"),
          @ApiResponse(code = 404, message = "Dataset not found"),
          @ApiResponse(code = 500, message = "Error getting the data")})
  public TableVO getDataTablesValues(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("id") Long datasetId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam("idTableSchema") String idTableSchema,
          @ApiParam(type = "Integer", value = "Page number", example = "0") @RequestParam(
                  value = "pageNum", defaultValue = "0", required = false) Integer pageNum,
          @ApiParam(type = "Integer", value = "Page size",
                  example = "0") @RequestParam(value = "pageSize", required = false) Integer pageSize,
          @ApiParam(type = "String", value = "Field names",
                  example = "field1") @RequestParam(value = "fields", required = false) String fields,
          @ApiParam(value = "Level error to filter", example = "INFO,WARNING") @RequestParam(
                  value = "levelError", required = false) ErrorTypeEnum[] levelError,
          @ApiParam(value = "List of rule ids to filter",
                  example = "a,b,c") @RequestParam(value = "idRules", required = false) String[] idRules,
          @ApiParam(type = "String", value = "Field schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "fieldSchemaId",
                  required = false) String fieldSchemaId,
          @ApiParam(type = "String", value = "Value to filter",
                  example = "3") @RequestParam(value = "fieldValue", required = false) String fieldValue) {
    if (null == datasetId || null == idTableSchema) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              EEAErrorMessage.DATASET_INCORRECT_ID);
    }

    // check if the parameters received from the frontend are the needed to get the table values
    // WITHOUT PAGINATION
    Pageable pageable = null;
    if (pageSize != null) {
      pageable = PageRequest.of(pageNum, pageSize);
    }
    // else pageable will be null, it will be created inside the service
    TableVO result = null;
    try {
      result = datasetService.getTableValuesById(datasetId, idTableSchema, pageable, fields,
              levelError, idRules, fieldSchemaId, fieldValue);
    } catch (EEAException e) {
      LOG.error(e.getMessage());
      if (e.getMessage().equals(EEAErrorMessage.DATASET_NOTFOUND)) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.DATASET_NOTFOUND);
      }
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.OBTAINING_TABLE_DATA);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error retrieving dataTables values for datasetId {} and tableSchemaId {} Message: {}", datasetId, idTableSchema, e.getMessage());
      throw e;
    }

    return result;
  }

  @Override
  @HystrixCommand
  @GetMapping("TableValueDatasetDL/{id}")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Get table data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully get data"),
          @ApiResponse(code = 400, message = "Dataset id incorrect"),
          @ApiResponse(code = 404, message = "Dataset not found"),
          @ApiResponse(code = 500, message = "Error getting the data")})
  public TableVO getDataTablesValuesDL(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("id") Long datasetId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam("idTableSchema") String idTableSchema,
          @ApiParam(type = "Integer", value = "Page number", example = "0") @RequestParam(
                  value = "pageNum", defaultValue = "0", required = false) Integer pageNum,
          @ApiParam(type = "Integer", value = "Page size",
                  example = "0") @RequestParam(value = "pageSize", required = false) Integer pageSize,
          @ApiParam(type = "String", value = "Field names",
                  example = "field1") @RequestParam(value = "fields", required = false) String fields,
          @ApiParam(value = "Level error to filter", example = "INFO,WARNING") @RequestParam(
                  value = "levelError", required = false) ErrorTypeEnum[] levelError,
          @ApiParam(value = "List of rule ids to filter",
                  example = "a,b,c") @RequestParam(value = "idRules", required = false) String[] idRules,
          @ApiParam(type = "String", value = "Field schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "fieldSchemaId",
                  required = false) String fieldSchemaId,
          @ApiParam(type = "String", value = "Value to filter",
                  example = "3") @RequestParam(value = "fieldValue", required = false) String fieldValue,
          @ApiParam(value = "List of qc codes to filter") @RequestParam(value = "qcCodes", required = false) String[] qcCodes) {
    if (null == datasetId || null == idTableSchema) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              EEAErrorMessage.DATASET_INCORRECT_ID);
    }

    // check if the parameters received from the frontend are the needed to get the table values
    // WITHOUT PAGINATION
    Pageable pageable = null;
    if (pageSize != null) {
      pageable = PageRequest.of(pageNum, pageSize);
    }
    // else pageable will be null, it will be created inside the service
    TableVO result = null;
    try {
      DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
      String datasetSchemaId = dataset.getDatasetSchema();
      TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(idTableSchema, datasetSchemaId);
      result = dataLakeDataRetrieverFactory.getRetriever(datasetId).getTableResult(dataset, tableSchemaVO, pageable, fields, fieldSchemaId, fieldValue, levelError, qcCodes);
    } catch (EEAException e) {
      LOG.error(e.getMessage());
      if (e.getMessage().equals(EEAErrorMessage.DATASET_NOTFOUND)) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.DATASET_NOTFOUND);
      }
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.OBTAINING_TABLE_DATA);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error retrieving big data table values for datasetId {} and tableSchemaId {} Message: {}", datasetId, idTableSchema, e.getMessage());
      throw e;
    }

    return result;
  }

  /**
   * Update dataset.
   *
   * @param dataset the dataset
   */
  @Override
  @HystrixCommand
  @PreAuthorize("secondLevelAuthorize(#dataset.id,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @PutMapping("/update")
  @ApiOperation(value = "Update dataset", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully updated dataset"),
          @ApiResponse(code = 404, message = "Dataset not found"),
          @ApiResponse(code = 400, message = "Dataset not informed"),
          @ApiResponse(code = 500, message = "Error updating  dataset")})
  public void updateDataset(@ApiParam(value = "dataset object") @RequestBody DataSetVO dataset) {
    if (dataset == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.DATASET_NOTFOUND);
    }
    try {
      datasetService.updateDataset(dataset.getId(), dataset);
    } catch (EEAException e) {
      LOG.error(e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.UPDATING_DATASET);
    } catch (Exception e) {
      Long datasetId = (dataset != null) ? dataset.getId() : null;
      LOG.error("Unexpected error! Error updating dataset for datasetId {} Message: {}", datasetId, e.getMessage());
      throw e;
    }
  }

  @Override
  @HystrixCommand
  @PutMapping("/private/updateStatistics/{id}")
  public void updateStatistics(@PathVariable("id") Long datasetId,
                               @RequestParam("isBigDataflow") Boolean isBigDataflow) {
    try {
      datasetService.saveStatistics(datasetId, isBigDataflow);
    } catch (EEAException e) {
      LOG.error(
          "Error saving statistics. Error message: {}",
          e.getMessage(), e);
    }
  }

  /**
   * Import file data.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param file the file
   * @param replace the replace
   * @param integrationId the integration id
   * @param delimiter the delimiter
   * @param jobId the jobId
   * @param fmeJobId the fmeJobId
   */
  //@SneakyThrows
  @Override
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PostMapping("/v2/importFileData/{datasetId}")
  @ApiOperation(value = "Import file to dataset data (Large files)",
          notes = "Allowed roles: \n\n Reporting dataset: LEAD REPORTER, REPORTER WRITE, NATIONAL COORDINATOR \n\n Data collection: CUSTODIAN, STEWARD\n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully imported file"),
          @ApiResponse(code = 400, message = "Error importing file"),
          @ApiResponse(code = 500, message = "Error importing file")})
  public Map<String, Object> importBigFileData(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(value = "File to upload") @RequestParam(value = "file", required = false) MultipartFile file,
          @ApiParam(type = "boolean", value = "Replace current data",
                  example = "true") @RequestParam(value = "replace", required = false) boolean replace,
          @ApiParam(type = "Long", value = "Integration id", example = "0") @RequestParam(
                  value = "integrationId", required = false) Long integrationId,
          @ApiParam(type = "String", value = "File delimiter",
                  example = ",") @RequestParam(value = "delimiter", required = false) String delimiter,
          @ApiParam(type = "Long", value = "Job Id",
                  example = "9706378") @RequestParam(value = "jobId", required = false) Long jobId,
          @ApiParam(type = "String", value = "Fme Job Id",
                  example = "9706378") @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "0") @RequestParam(value = "code", required = false) String preparationCode) throws Exception {

    String originalFilename = (file != null) ? file.getOriginalFilename() : null;
    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);
    LOG.info("Import endpoint was called for datasetId {} dataflowId {} providerId {} integrationId {} delimiter {} replace {} jobId {} fmeJobId {} and file {}", datasetId, dataflowId, providerId, integrationId, delimiter, replace, jobId, fmeJobId, originalFilename);
    Map<String, Object> result = new HashMap<>();

    if(!isPreparationDataset) {
      // --- EDITING LOCK CHECK ---
      String userEditingDataset = datasetTableService.getDatasetEditingUsername(datasetId, null);

      if (userEditingDataset != null) {
        LOG.error("Can not private import for datasetId {} because the table is locked for username {} from   {} ", datasetId, userEditingDataset, userEditingDataset);
        datasetService.failImportJob(jobId, datasetId, EventType.DATASET_ENABLE_EDITING_FAILED_ACTIVE_EDITING_BY_OTHER_USER_EVENT, JobInfoEnum.ERROR_DATASET_IS_LOCKED_FOR_EDITING);

        throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                EEAErrorMessage.DATASET_IS_LOCKED_FOR_EDITING + userEditingDataset
        );
      }
      // --- END LOCK CHECK ---
    }

    if (dataflowId == null){
      dataflowId = datasetService.getDataFlowIdById(datasetId);
    }
    if(providerId == null){
      DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      providerId = dataSetMetabaseVO.getDataProviderId();
    }
    DataFlowVO dataFlowVO = dataFlowControllerZuul.getMetabaseById(dataflowId);
    //Datalakes import
    if (dataFlowVO.getBigData() != null && dataFlowVO.getBigData()) {
      try {
        if (!isPreparationDataset) {
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        if (StringUtils.isNotBlank(tableSchemaId)) {
          TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
          if (tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                  && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, null, tableSchemaVO.getIdTableSchema()))){
            LOG.error("Can not import for datasetId {} because the table is iceberg", datasetId);
            datasetService.failImportJob(jobId, datasetId, EventType.IMPORT_FAILED_EVENT_ICEBERG_EXISTS, JobInfoEnum.ERROR_ICEBERG_TABLE_EXISTS);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.IMPORTING_FILE_ICEBERG);
          }
        }
        else {
          List<TableSchemaIdNameVO> tableSchemaIdNameVOS =  datasetSchemaService.getTableSchemasIds(datasetId);
          for(TableSchemaIdNameVO tableSchemaIdNameVO: tableSchemaIdNameVOS){
            TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaIdNameVO.getIdTableSchema(), datasetSchemaId);
            if(tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                    && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, null, tableSchemaVO.getIdTableSchema()))){
              LOG.error("Can not import zip file for datasetId {} because a table is iceberg", datasetId);
              datasetService.failImportJob(jobId, datasetId, EventType.IMPORT_FAILED_EVENT_ICEBERG_EXISTS, JobInfoEnum.ERROR_ICEBERG_TABLE_EXISTS);
              throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.IMPORTING_FILE_ICEBERG);
            }
          }
         }
        }

        HelperMultipartFileMapper helperMultipartFileMapper = new HelperMultipartFileMapper();
        if (file != null) {
          helperMultipartFileMapper.setInputStream(file.getInputStream());
          helperMultipartFileMapper.setOriginalFilename(file.getOriginalFilename());
          helperMultipartFileMapper.setFileNull(false);
        }
        ImportFileInDremioInfo importFileInDremioInfo = new ImportFileInDremioInfo(jobId, datasetId, dataflowId, providerId, tableSchemaId, helperMultipartFileMapper.getOriginalFilename(), replace, delimiter, integrationId, null, preparationCode);
        JobVO job = bigDataDatasetService.retrieveOrAddImportJob(importFileInDremioInfo, fmeJobId, jobId);
        jobId = job.getId();


        importFileInDremioInfo.setPreparationCode(bigDataDatasetService.resolvePreparationCode(preparationCode, job));

        bigDataDatasetService.importBigData(datasetId, dataflowId, providerId, tableSchemaId, replace, integrationId, delimiter, jobId, fmeJobId, dataFlowVO, helperMultipartFileMapper, job, importFileInDremioInfo);
      } catch (Exception e) {
        LOG.error("Error when importing data to Dremio for datasetId {}", datasetId, e);
        throw e;
      }
    }
    else{// NON-Datalakes Import
      JobStatusEnum jobStatus = JobStatusEnum.IN_PROGRESS;
      jobId = null;
      try {
        if(file == null){
          throw new EEAException("Empty file and file path");
        }

        JobVO job = null;
        if (fmeJobId!=null) {
          jobControllerZuul.updateFmeCallbackJobParameter(fmeJobId, true);
          job = jobControllerZuul.findJobByFmeJobId(fmeJobId);
          if (job!=null && (job.getJobStatus().equals(JobStatusEnum.CANCELED) || job.getJobStatus().equals(JobStatusEnum.CANCELED_BY_ADMIN))) {
            LOG.info("Job {} is cancelled. Exiting import!", job.getId());
            String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + job.getId() + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
            if (providerId != null) {
              pollingUrl += "&providerId=" + providerId;
            }
            result.put("jobId", job.getId());
            result.put("pollingUrl", pollingUrl);
            return result;
          }
        }
        if(job!=null){
          jobId = job.getId();
          LOG.info("Incoming Fme Related Import job with fmeJobId {}, jobId {} and datasetId {}", fmeJobId, jobId, datasetId);
        }else{
          //check if there is already an import job with status IN_PROGRESS for the specific datasetId
          List<Long> datasetIds = new ArrayList<>();
          datasetIds.add(datasetId);
          jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.IMPORT.getValue(), false, dataflowId, providerId, datasetIds, null);
          jobId = jobControllerZuul.addImportJob(datasetId, dataflowId, providerId, tableSchemaId, file.getOriginalFilename(), replace, integrationId, null, delimiter, jobStatus, fmeJobId, null);
          if(jobStatus.getValue().equals(JobStatusEnum.REFUSED.getValue())){
            LOG.info("Added import job with id {} for datasetId {} with status REFUSED", jobId, datasetId);
            datasetService.releaseImportRefusedNotification(datasetId, dataflowId, tableSchemaId, file.getOriginalFilename());
            throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.IMPORTING_FILE_DATASET);
          }
        }

        LOG.info("Importing big file for dataflowId {}, datasetId {} and tableSchemaId {}. ReplaceData is {}", dataflowId, datasetId, tableSchemaId, replace);
        fileTreatmentHelper.importFileData(datasetId,dataflowId, tableSchemaId, file, replace, integrationId, delimiter, jobId);
        LOG.info("Successfully imported big file for dataflowId {}, datasetId {} and tableSchemaId {}. ReplaceData was {}", dataflowId, datasetId, tableSchemaId, replace);
      } catch (EEAException e) {
        LOG.error(
                "File import failed: dataflowId={} datasetId={}, tableSchemaId={}, fileName={}. Message: {}", dataflowId, datasetId,
                tableSchemaId, file.getOriginalFilename(), e.getMessage(), e);
        if (jobId!=null) {
          jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
        }
        Map<String, Object> importFileData = new HashMap<>();
        importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
        importFileData.put(LiteralConstants.DATASETID, datasetId);
        lockService.removeLockByCriteria(importFileData);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                EEAErrorMessage.IMPORTING_FILE_DATASET);
      } catch (Exception e) {
        String fileName = (file != null) ? file.getName() : null;
        LOG.error("Unexpected error! Error importing big file {} for datasetId {} providerId {} and tableSchemaId {} Message: {}", fileName, datasetId, providerId, tableSchemaId, e.getMessage());
        if (jobId!=null && jobStatus != JobStatusEnum.REFUSED) {
          jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
        }
        Map<String, Object> importFileData = new HashMap<>();
        importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
        importFileData.put(LiteralConstants.DATASETID, datasetId);
        lockService.removeLockByCriteria(importFileData);
        throw e;
      }
    }
    if(jobId != null) {
      String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
      if (providerId != null) {
        pollingUrl += "&providerId=" + providerId;
      }

      // Append the preparationCode as 'code' if it is present
      if (preparationCode != null && !preparationCode.isEmpty()) {
        pollingUrl += "&code=" + preparationCode;
      }

      result.put("jobId", jobId);
      result.put("pollingUrl", pollingUrl);
    }
    else{
      result.put("jobId", "Error: An import job was not created.");
    }

    LOG.info("In importBigFileData returning result with value {}", result);
    return result;
  }

  /**
   * Import file data private. This is a code duplication in order to resolve authentication issues in JobForRestartingLongRunningImportJobs
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param file the file
   * @param replace the replace
   * @param integrationId the integration id
   * @param delimiter the delimiter
   * @param jobId the jobId
   * @param fmeJobId the fmeJobId
   */
  @SneakyThrows
  @Override
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PostMapping("/private/importFileData/{datasetId}")
  @ApiOperation(value = "Import file to dataset data (Large files)",
          notes = "Allowed roles: \n\n Reporting dataset: LEAD REPORTER, REPORTER WRITE, NATIONAL COORDINATOR \n\n Data collection: CUSTODIAN, STEWARD\n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully imported file"),
          @ApiResponse(code = 400, message = "Error importing file"),
          @ApiResponse(code = 500, message = "Error importing file")})
  public void importBigFileDataPrivate(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(value = "File to upload") @RequestParam(value = "file", required = false) MultipartFile file,
          @ApiParam(type = "boolean", value = "Replace current data",
                  example = "true") @RequestParam(value = "replace", required = false) boolean replace,
          @ApiParam(type = "Long", value = "Integration id", example = "0") @RequestParam(
                  value = "integrationId", required = false) Long integrationId,
          @ApiParam(type = "String", value = "File delimiter",
                  example = ",") @RequestParam(value = "delimiter", required = false) String delimiter,
          @ApiParam(type = "Long", value = "Job Id",
                  example = "9706378") @RequestParam(value = "jobId", required = false) Long jobId,
          @ApiParam(type = "String", value = "Fme Job Id",
                  example = "9706378") @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "0") @RequestParam(value = "code", required = false) String preparationCode) {

    String originalFilename = (file != null) ? file.getOriginalFilename() : null;
    LOG.info("Private Import endpoint was called for datasetId {} preparationCode {} dataflowId {} providerId {} integrationId {} delimiter {} replace {} jobId {} fmeJobId {} and file {}", datasetId, preparationCode, dataflowId, providerId, integrationId, delimiter, replace, jobId, fmeJobId, originalFilename);

    if (dataflowId == null){
      dataflowId = datasetService.getDataFlowIdById(datasetId);
    }
    if(providerId == null){
      DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      providerId = dataSetMetabaseVO.getDataProviderId();
    }
    DataFlowVO dataFlowVO = dataFlowControllerZuul.getMetabaseById(dataflowId);
    if(dataFlowVO.getBigData() != null && dataFlowVO.getBigData()){
      try {
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        if(StringUtils.isNotBlank(tableSchemaId)){
          TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
          if(tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                  && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))){
            LOG.error("Can not private import for datasetId {} preparationCode because the table is iceberg", datasetId, preparationCode);
            datasetService.failImportJob(jobId, datasetId, EventType.IMPORT_FAILED_EVENT_ICEBERG_EXISTS, JobInfoEnum.ERROR_ICEBERG_TABLE_EXISTS);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.IMPORTING_FILE_ICEBERG);
          }
        }
        else{
          List<TableSchemaIdNameVO> tableSchemaIdNameVOS =  datasetSchemaService.getTableSchemasIds(datasetId);
          for(TableSchemaIdNameVO tableSchemaIdNameVO: tableSchemaIdNameVOS){
            TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaIdNameVO.getIdTableSchema(), datasetSchemaId);
            if(tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                    && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))){
              LOG.error("Can not private import zip file for datasetId {} preparationCode {} because a table is iceberg", datasetId, preparationCode);
              datasetService.failImportJob(jobId, datasetId, EventType.IMPORT_FAILED_EVENT_ICEBERG_EXISTS, JobInfoEnum.ERROR_ICEBERG_TABLE_EXISTS);
              throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.IMPORTING_FILE_ICEBERG);
            }
          }
        }

        HelperMultipartFileMapper helperMultipartFileMapper = new HelperMultipartFileMapper();
        if (file != null) {
          helperMultipartFileMapper.setInputStream(file.getInputStream());
          helperMultipartFileMapper.setOriginalFilename(file.getOriginalFilename());
          helperMultipartFileMapper.setFileNull(false);
        }
        ImportFileInDremioInfo importFileInDremioInfo = new ImportFileInDremioInfo(jobId, datasetId, dataflowId, providerId, tableSchemaId, helperMultipartFileMapper.getOriginalFilename(), replace, delimiter, integrationId, null, preparationCode);
        JobVO job = bigDataDatasetService.retrieveOrAddImportJob(importFileInDremioInfo, fmeJobId, jobId);
        jobId = job.getId();
        importFileInDremioInfo.setPreparationCode(bigDataDatasetService.resolvePreparationCode(preparationCode, job));
        bigDataDatasetService.importBigData(datasetId, dataflowId, providerId, tableSchemaId, replace, integrationId, delimiter, jobId, fmeJobId, dataFlowVO, helperMultipartFileMapper, job, importFileInDremioInfo);
      } catch (Exception e) {
        LOG.error("Error when privately importing data to Dremio for datasetId {}", datasetId, e);
        throw e;
      }
    }
    else{
      JobStatusEnum jobStatus = JobStatusEnum.IN_PROGRESS;
      jobId = null;
      try {
        if(file == null){
          throw new EEAException("Empty file and file path");
        }

        JobVO job = null;
        if (fmeJobId!=null) {
          jobControllerZuul.updateFmeCallbackJobParameter(fmeJobId, true);
          job = jobControllerZuul.findJobByFmeJobId(fmeJobId);
          if (job!=null && (job.getJobStatus().equals(JobStatusEnum.CANCELED) || job.getJobStatus().equals(JobStatusEnum.CANCELED_BY_ADMIN))) {
            LOG.info("Job {} is cancelled. Exiting private import!", job.getId());
            return;
          }
        }
        if(job!=null){
          jobId = job.getId();
          LOG.info("Private incoming Fme Related Import job with fmeJobId {}, jobId {} and datasetId {}", fmeJobId, jobId, datasetId);
        }else{
          //check if there is already an import job with status IN_PROGRESS for the specific datasetId
          List<Long> datasetIds = new ArrayList<>();
          datasetIds.add(datasetId);
          jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.IMPORT.getValue(), false, dataflowId, providerId, datasetIds, null);
          jobId = jobControllerZuul.addImportJob(datasetId, dataflowId, providerId, tableSchemaId, file.getOriginalFilename(), replace, integrationId, null, delimiter, jobStatus, fmeJobId, null);
          if(jobStatus.getValue().equals(JobStatusEnum.REFUSED.getValue())){
            LOG.info("Added private import job with id {} for datasetId {} with status REFUSED", jobId, datasetId);
            datasetService.releaseImportRefusedNotification(datasetId, dataflowId, tableSchemaId, file.getOriginalFilename());
            throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.IMPORTING_FILE_DATASET);
          }
        }

        LOG.info("Privately importing big file for dataflowId {}, datasetId {} and tableSchemaId {}. ReplaceData is {}", dataflowId, datasetId, tableSchemaId, replace);
        fileTreatmentHelper.importFileData(datasetId,dataflowId, tableSchemaId, file, replace, integrationId, delimiter, jobId);
        LOG.info("Successfully privately imported big file for dataflowId {}, datasetId {} and tableSchemaId {}. ReplaceData was {}", dataflowId, datasetId, tableSchemaId, replace);
      } catch (EEAException e) {
        LOG.error(
                "File private import failed: dataflowId={} datasetId={}, tableSchemaId={}, fileName={}. Message: {}", dataflowId, datasetId,
                tableSchemaId, file.getOriginalFilename(), e.getMessage(), e);
        if (jobId!=null) {
          jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
        }
        Map<String, Object> importFileData = new HashMap<>();
        importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
        importFileData.put(LiteralConstants.DATASETID, datasetId);
        lockService.removeLockByCriteria(importFileData);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                EEAErrorMessage.IMPORTING_FILE_DATASET);
      } catch (Exception e) {
        String fileName = (file != null) ? file.getName() : null;
        LOG.error("Unexpected error! Error privately importing big file {} for datasetId {} providerId {} and tableSchemaId {} Message: {}", fileName, datasetId, providerId, tableSchemaId, e.getMessage());
        if (jobId!=null && jobStatus != JobStatusEnum.REFUSED) {
          jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
        }
        Map<String, Object> importFileData = new HashMap<>();
        importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
        importFileData.put(LiteralConstants.DATASETID, datasetId);
        lockService.removeLockByCriteria(importFileData);
        throw e;
      }
    }
  }

  /**
   * Import file data.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param file the file
   * @param replace the replace
   * @param integrationId the integration id
   * @param delimiter the delimiter
   * @param jobId the jobId
   * @param fmeJobId the fmeJobId
   */
  @Override
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @LockMethod(removeWhenFinish = false)
  @PostMapping("/v1/{datasetId}/importFileData")
  @ApiOperation(value = "Import file to dataset data (Large files not allowed > 50 MB)",
          notes = "Allowed roles: \n\n Reporting dataset: LEAD REPORTER, REPORTER WRITE, NATIONAL COORDINATOR \n\n Data collection: CUSTODIAN, STEWARD\n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully imported file"),
          @ApiResponse(code = 400, message = "Error importing file"),
          @ApiResponse(code = 500, message = "Error importing file")})
  // @Deprecated but still called by FME
  public void importFileData(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(value = "File to upload") @RequestParam("file") MultipartFile file,
          @ApiParam(type = "boolean", value = "Replace current data",
                  example = "true") @RequestParam(value = "replace", required = false) boolean replace,
          @ApiParam(type = "Long", value = "Integration id", example = "0") @RequestParam(
                  value = "integrationId", required = false) Long integrationId,
          @ApiParam(type = "String", value = "File delimiter",
                  example = ",") @RequestParam(value = "delimiter", required = false) String delimiter,
          @ApiParam(type = "Long", value = "Job Id",
                  example = "9706378") @RequestParam(value = "jobId", required = false) Long jobId,
          @ApiParam(type = "String", value = "Fme Job Id",
                  example = ",") @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "0") @RequestParam(value = "code", required = false) String preparationCode
          ) throws Exception {

    this.importBigFileData(datasetId, dataflowId, providerId, tableSchemaId, file, replace,
            integrationId, delimiter, jobId, fmeJobId, preparationCode);
  }

  /**
   * Import file data legacy.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param file the file
   * @param replace the replace
   * @param integrationId the integration id
   * @param delimiter the delimiter
   * @param jobId the jobId
   * @param fmeJobId the fmeJobId
   */
  @Override
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PostMapping("/{datasetId}/importFileData")
  @ApiOperation(value = "Import file to dataset data", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully imported file"),
          @ApiResponse(code = 400, message = "Error importing file"),
          @ApiResponse(code = 500, message = "Error importing file")})
  // @Deprecated
  public void importFileDataLegacy(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(value = "File to upload") @RequestParam("file") MultipartFile file,
          @ApiParam(type = "boolean", value = "Replace current data",
                  example = "true") @RequestParam(value = "replace", required = false) boolean replace,
          @ApiParam(type = "Long", value = "Integration id", example = "0") @RequestParam(
                  value = "integrationId", required = false) Long integrationId,
          @ApiParam(type = "String", value = "File delimiter",
                  example = ",") @RequestParam(value = "delimiter", required = false) String delimiter,
          @ApiParam(type = "Long", value = "Job Id",
                  example = "9706378") @RequestParam(value = "jobId", required = false) Long jobId,
          @ApiParam(type = "String", value = "Fme Job Id",
                  example = ",") @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "0") @RequestParam(value = "code", required = false) String preparationCode) throws Exception {
    this.importBigFileData(datasetId, dataflowId, providerId, tableSchemaId, file, replace,
            integrationId, delimiter, jobId, fmeJobId, preparationCode);
  }

  /**
   * Gets the data flow id by id.
   *
   * @param datasetId the dataset id
   * @return the data flow id by id
   */
  @Override
  @HystrixCommand
  @GetMapping("/private/{id}/dataflow")
  @ApiOperation(value = "get Dataflow id by id", hidden = true)
  public Long getDataFlowIdById(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0") Long datasetId) {
    return datasetService.getDataFlowIdById(datasetId);
  }

  /**
   * Update records.
   *
   * @param datasetId the dataset id
   * @param records the records
   * @param updateCascadePK the update cascade PK
   * @param tableSchemaId the tableSchemaId
   */
  @Override
  @HystrixCommand
  @PutMapping("/{id}/updateRecord")
  @LockMethod
  @ApiOperation(value = "Update records", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD', 'TESTDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully updated record"),
          @ApiResponse(code = 404, message = "Record not found in dataset"),
          @ApiResponse(code = 400, message = "record informed not found or table is read only")})
  public void updateRecords(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0")
          @LockCriteria(name = "datasetId")
          @PathVariable("id") Long datasetId,

          @ApiParam(value = "list of records")
          @RequestBody List<RecordVO> records,

          @ApiParam(type = "boolean", value = "update cascade", example = "true")
          @RequestParam(value = "updateCascadePK", required = false) boolean updateCascadePK,

          @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,

          @ApiParam(type = "string", value = "preparation code", example = "dataset1-prepset1")
          @LockCriteria(name = "preparationCode")
          @RequestParam(value = "preparationCode", required = false) String preparationCode) throws Exception {

    if (datasetId == null || records == null || records.isEmpty()) {
      LOG.error("Error updating records. The datasetId or the records to update are emtpy or null");
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.RECORD_NOTFOUND);
    }
    if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId, records.get(0).getIdRecordSchema(),
            EntityTypeEnum.RECORD)) {
      LOG.error("Error updating records in the datasetId {}. The table is read only",
              datasetId);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
    }
    try {
      LOG.info("Updating records for datasetId {} preparationCode {}", datasetId, preparationCode);
      final Long dataflowId = datasetService.getDataFlowIdById(datasetId);
      final Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if (Boolean.TRUE.equals(isBigDataflow)) {
        final String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        final Long providerId = datasetService.getDataProviderIdById(datasetId);
        final TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);

        if (tableSchemaVO != null
                && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))) {
          bigDataDatasetService.updateRecords(dataflowId, providerId, datasetId, preparationCode, tableSchemaVO, records, updateCascadePK);
        }
        else {
          throw new Exception("The table data are not manually editable or the iceberg table has not been created");
        }
      }
      else {
        updateRecordHelper.executeUpdateProcess(datasetId, records, updateCascadePK);
      }
      LOG.info("Successfully updated records for datasetId {} preparationCode {}", datasetId, preparationCode);
    }
    catch (EEAException e) {
      LOG.error("Error updating records in the datasetId {} preparationCode {}. Message: {}",
              datasetId, preparationCode, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.UPDATING_TABLE_DATA);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error updating records for datasetId {} preparationCode {} Message: {}",
              datasetId, preparationCode, e.getMessage());
      throw e;
    }
  }

  /**
   * Delete record.
   *
   * @param datasetId the dataset id
   * @param recordId the record id
   * @param deleteCascadePK the delete cascade PK
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @DeleteMapping("/{id}/record/{recordId}")
  @LockMethod
  @ApiOperation(value = "Delete record", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 404, message = "record or dataset not found"), @ApiResponse(code = 400,
          message = "error because table is read only or fixed number of records is active")})
  public void deleteRecord(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0")
          @LockCriteria(name = "datasetId")
          @PathVariable("id") Long datasetId,

          @ApiParam(type = "String", value = "record Id", example = "19D0B971B7E0D2FB66B77F2A8DBA4964")
          @PathVariable("recordId") String recordId,

          @ApiParam(type = "boolean", value = "delete cascade", example = "true")
          @RequestParam(value = "deleteCascadePK", required = false) boolean deleteCascadePK,

          @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,

          @ApiParam(type = "string", value = "preparation code", example = "dataset1-prepset1")
          @LockCriteria(name = "preparationCode")
          @RequestParam(value = "preparationCode", required = false) String preparationCode) {

    try {
      final String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);

      final TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);

      if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId,
              tableSchemaVO.getRecordSchema().getIdRecordSchema(), EntityTypeEnum.RECORD)) {
        LOG.error("Error deleting record with id {} in the datasetId {} preparationCode {}. The table is read only",
                recordId, datasetId, preparationCode);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
      }

      LOG.info("Deleting record with id {} for datasetId {}", recordId, datasetId);
      final Long dataflowId = datasetService.getDataFlowIdById(datasetId);
      final Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if (Boolean.TRUE.equals(isBigDataflow)) {
        if (!DatasetTypeEnum.DESIGN.equals(datasetMetabaseService.getDatasetType(datasetId))
                && Boolean.TRUE.equals(tableSchemaVO.getFixedNumber())) {
          LOG.error(
                  "Error deleting record with id {} in the datasetId {} preparationCode {}. The table has a fixed number of records",
                  recordId, datasetId, preparationCode);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                  String.format(EEAErrorMessage.FIXED_NUMBER_OF_RECORDS,
                          datasetService.findRecordSchemaIdById(datasetId, recordId)));
        }
        Long providerId = datasetService.getDataProviderIdById(datasetId);

        if (tableSchemaVO != null
                && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))) {
          providerId = providerId != null ? providerId : 0L;
          bigDataDatasetService.deleteRecord(dataflowId, providerId, datasetId, preparationCode, tableSchemaVO, new ArrayList<>(Arrays.asList(recordId)), deleteCascadePK);
        }
        else {
          throw new Exception("The table data are not manually editable or the iceberg table has not been created");
        }
      }
      else {
        if (!DatasetTypeEnum.DESIGN.equals(datasetMetabaseService.getDatasetType(datasetId))
                && Boolean.TRUE.equals(datasetService.getTableFixedNumberOfRecords(datasetId,
                datasetService.findRecordSchemaIdById(datasetId, recordId), EntityTypeEnum.RECORD))) {
          LOG.error(
                  "Error deleting record with id {} in the datasetId {}. The table has a fixed number of records",
                  recordId, datasetId);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                  String.format(EEAErrorMessage.FIXED_NUMBER_OF_RECORDS,
                          datasetService.findRecordSchemaIdById(datasetId, recordId)));
        }
        updateRecordHelper.executeDeleteProcess(datasetId, recordId, deleteCascadePK);
      }
      LOG.info("Successfully deleted record with id {} for datasetId {}", recordId, datasetId);
    }
    catch (EEAException e) {
      LOG.error("Error deleting record with id {} in the datasetId {} preparationCode {}. Message: {}",
              recordId, datasetId, preparationCode, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.DELETING_TABLE_DATA);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error deleting record with id {} for datasetId {} preparationCode {} Message: {}",
              recordId, datasetId, preparationCode, e.getMessage());
      throw e;
    }
  }

  /**
   * Insert records.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the id table schema
   * @param records the records
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @PostMapping("/{datasetId}/table/{tableSchemaId}/record")
  @LockMethod
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD', 'TESTDATASET_STEWARD')")
  @ApiOperation(value = "Insert records in table", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully inserted"), @ApiResponse(
          code = 400,
          message = "error because table is read only or fixed number of records is active or inserting")})
  public void insertRecords(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0")
          @LockCriteria(name = "datasetId")
          @PathVariable("datasetId") Long datasetId,

          @ApiParam(type = "String", value = "table schema Id", example = "5cf0e9b3b793310e9ceca190")
          @PathVariable("tableSchemaId") String tableSchemaId,

          @ApiParam(type = "String", value = "preparation code", example = "dataset1-prepset1")
          @LockCriteria(name = "preparationCode")
          @RequestParam(value = "preparationCode", required = false) String preparationCode,

          @ApiParam(value = "list of records")
          @RequestBody List<RecordVO> records) {

    final String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
    final TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
    if (!DatasetTypeEnum.DESIGN.equals(datasetMetabaseService.getDatasetType(datasetId))
            && Boolean.TRUE.equals(tableSchemaVO.getFixedNumber())) {
      LOG.error("Error inserting record in the datasetId {} preparationCode {} and tableSchemaId {}. The table has a fixed number of records",
              datasetId, preparationCode, tableSchemaId);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String
              .format(EEAErrorMessage.FIXED_NUMBER_OF_RECORDS, records.get(0).getIdRecordSchema()));
    }
    try {
      if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId, records.get(0).getIdRecordSchema(),
              EntityTypeEnum.RECORD)) {
        LOG.error("Error inserting record in the datasetId {} preparationCode {} and tableSchemaId {}. The table is read only",
                datasetId, preparationCode, tableSchemaId);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
      }
      LOG.info("Inserting records for datasetId {} preparationCode {} and tableSchemaId {}", datasetId, preparationCode, tableSchemaId);
      final Long dataflowId = datasetService.getDataFlowIdById(datasetId);
      final Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if (Boolean.TRUE.equals(isBigDataflow)) {
        final Long providerId = datasetService.getDataProviderIdById(datasetId);
        if (tableSchemaVO != null
                && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode,tableSchemaVO.getIdTableSchema()))) {
          bigDataDatasetService.insertRecords(dataflowId, providerId, datasetId, preparationCode, tableSchemaVO.getNameTableSchema(), records);
        }
        else {
          throw new Exception("The table data are not manually editable or the iceberg table has not been created");
        }
      }
      else {
        updateRecordHelper.executeCreateProcess(datasetId, records, tableSchemaId);
      }
      LOG.info("Successfully inserted records for datasetId {} preparationCode {} and tableSchemaId {}", datasetId, preparationCode, tableSchemaId);
    }
    catch (EEAException e) {
      LOG.error("Error inserting records for datasetId {} preparationCode {} and tableSchemaId {} Message: {}", datasetId, preparationCode, tableSchemaId, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              EEAErrorMessage.INSERTING_TABLE_DATA);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error inserting records for datasetId {} preparationCode {} and tableSchemaId {} Message: {}", datasetId, preparationCode, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Insert records multi table.
   *
   * @param datasetId the dataset id
   * @param tableRecords the table records
   */
  @Override
  @HystrixCommand(commandProperties = {@HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "120000")})
  @PostMapping("/{datasetId}/insertRecordsMultiTable")
  @LockMethod
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Insert records in different tables", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully inserted"),
          @ApiResponse(code = 400, message = "error inserting records")})
  public void insertRecordsMultiTable(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(value = "table Records") @RequestBody List<TableVO> tableRecords) throws Exception {
    try {
      LOG.info("PaM/Entity group save: Inserting multiple records for datasetId {}", datasetId);
      DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      //send init event for frontend
      UserNotificationContentVO userNotificationContentVO = new UserNotificationContentVO();
      userNotificationContentVO.setDatasetId(datasetId);
      notificationControllerZuul.createUserNotificationPrivate("INSERT_RECORDS_MULTI_TABLES_INIT", userNotificationContentVO);
      if(dataFlowControllerZuul.isBigDataflow(dataSetMetabaseVO.getDataflowId())){
        bigDataDatasetService.insertRecordsInMultipleTables(dataSetMetabaseVO, tableRecords);
      }
      else{
        updateRecordHelper.executeMultiCreateProcess(dataSetMetabaseVO, tableRecords);
      }
    } catch (EEAException e) {
      LOG.error("Error inserting records for datasetId {} Message : {}", datasetId, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              EEAErrorMessage.INSERTING_TABLE_DATA);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error inserting records to multiple tables for datasetId {} Message: {}", datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Delete import data.
   *
   * @param datasetId the data set id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param deletePrefilledTables the delete prefilled tables
   */
  @SneakyThrows
  @Override
  @LockMethod(removeWhenFinish = false)
  @DeleteMapping("/v1/{datasetId}/deleteDatasetData")
  @PreAuthorize("secondLevelAuthorize(#datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId, #datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Delete dataset data",
          notes = "Allowed roles: \n\n Reporting dataset: REPORTER WRITE, LEAD REPORTER \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 403, message = "Dataset not belong dataflow"),
          @ApiResponse(code = 401, message = "Unauthorize"),
          @ApiResponse(code = 500, message = "Error deleting data")})
  public Map<String, Object> deleteDatasetData(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Preparation Code", example = "section_a") @LockCriteria(
                  name = "preparationCode") @RequestParam(value = "preparationCode", required = false)  String preparationCode,
          @ApiParam(type = "boolean", value = "Delete prefilled tables",
                  example = "true") @RequestParam(value = "deletePrefilledTables", defaultValue = "false",
                  required = false) Boolean deletePrefilledTables) {
    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);
    Long expectedDataflowId = datasetService.getDataFlowIdById(datasetId);
    Long resolvedDataflowId = dataflowId != null ? dataflowId : expectedDataflowId;

    sendDeleteInitNotification(datasetId, resolvedDataflowId, providerId, preparationCode, "DELETE_DATASET_DATA_INIT");

    validateDatasetBelongsToDataflow(datasetId, resolvedDataflowId, expectedDataflowId);

    Long jobId = null;
    JobStatusEnum jobStatus = JobStatusEnum.IN_PROGRESS;

    try {
      if (isPreparationDataset) {
        jobStatus = jobControllerZuul.checkEligibilityOfPreparationJob(JobTypeEnum.DELETE.getValue(), datasetId, preparationCode);
      } else {
        jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.DELETE.getValue(), false, resolvedDataflowId, providerId, Collections.singletonList(datasetId), null);
      }

      jobId = jobControllerZuul.addDeleteDataJob(datasetId, null, resolvedDataflowId, providerId, preparationCode, deletePrefilledTables, jobStatus);

      if (JobStatusEnum.REFUSED.equals(jobStatus)) {
        throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.DELETING_DATASET_DATA_REFUSED);
      }

      // Capture SecurityContext to pass it to the background thread.
      // This prevents subsequent Feign calls in executeDeleteDatasetProcess from failing with 401 Unauthorized.
      SecurityContext securityContext = SecurityContextHolder.getContext();
      final Long finalJobId = jobId;

      // Fire and forget the heavy process using Spring Boot's managed Thread Pool
      // and Instantiate a local executor to protect the JVM commonPool
      SimpleAsyncTaskExecutor localExecutor = new SimpleAsyncTaskExecutor("dataset-delete-");
      Executor securityExecutor = new DelegatingSecurityContextAsyncTaskExecutor(localExecutor);

      // Pass it to the CompletableFuture
      CompletableFuture.runAsync(() -> {
        SecurityContextHolder.setContext(securityContext);
        try {
          executeDeleteDatasetProcess(datasetId, preparationCode, resolvedDataflowId, providerId, finalJobId, deletePrefilledTables);
          LOG.info("Successfully deleted dataset data for dataflowId {} and datasetId {}", resolvedDataflowId, datasetId);
        } catch (Exception e) {
          LOG.error("Unexpected error! Message: {}", e.getMessage());
        } finally {
          // MUST release lock here when the background task finishes.
          deleteLocksToDeleteProcess(datasetId, null, preparationCode);
          SecurityContextHolder.clearContext();
        }
      }, securityExecutor);

      // Return immediately to the frontend.
      return buildDeleteResponse(jobId, datasetId, resolvedDataflowId, providerId);
    } catch (Exception e) {
      // If the synchronous setup fails (e.g. REFUSED), release lock immediately.
      deleteLocksToDeleteProcess(datasetId, null, preparationCode);
      LOG.error("Unexpected error during synchronous setup for dataflowId {} datasetId {} Message: {}", resolvedDataflowId, datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Private delete dataset data.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param technicallyAccepted the technically accepted
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @LockMethod(removeWhenFinish = true)
  @DeleteMapping("/private/{datasetId}/deleteDatasetData")
  @ApiOperation(value = "Private Delete dataset data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 403, message = "Dataset not belong dataflow"),
          @ApiResponse(code = 401, message = "Unauthorize"),
          @ApiResponse(code = 500, message = "Error deleting data")})
  public void privateDeleteDatasetData(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Boolean", value = "Technically Accepted") @RequestParam(
                  value = "technicallyAccepted", required = true) boolean technicallyAccepted) {

    // Rest API only: Check if the dataflow belongs to the dataset
    if (null != dataflowId && !dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }
    try {
      if (dataflowId == null) {
        dataflowId = datasetService.getDataFlowIdById(datasetId);
      }
      Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if(Boolean.TRUE.equals(isBigDataflow)){
        LOG.info("Privately deleting dataset data for big data dataflowId {} and datasetId {} ", dataflowId, datasetId);
        bigDataDatasetService.deleteDatasetData(datasetId, dataflowId, null, null, false, technicallyAccepted, null);
      }
      else {
        LOG.info("Privately deleting dataset data for dataflowId {} and datasetId {}", dataflowId, datasetId);
        deleteHelper.executeDeleteDatasetProcess(datasetId, false, technicallyAccepted, null);
      }
      LOG.info("Successfully privately deleted dataset data for dataflowId {} and datasetId {}", dataflowId, datasetId);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error privately deleting dataset data for dataflowId {} and datasetId {} Message: {}", dataflowId, datasetId, e.getMessage());
      throw e;
    }
    finally {
      // Release the lock manually
      deleteLocksToDeleteProcess(datasetId, null, null);
    }
  }

  /**
   * Delete import data legacy.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param deletePrefilledTables the delete prefilled tables
   */
  @Override
  @HystrixCommand
  @DeleteMapping("/{datasetId}/deleteImportData")
  @PreAuthorize("secondLevelAuthorize(#datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId, #datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Delete dataset data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 403, message = "Dataset not belong dataflow"),
          @ApiResponse(code = 401, message = "Unauthorize"),
          @ApiResponse(code = 500, message = "Error deleting data")})
  public void deleteImportDataLegacy(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "section_a") @RequestParam(value = "preparationCode", required = false) String preparationCode,
          @ApiParam(type = "boolean", value = "Delete prefilled tables",
                  example = "true") @RequestParam(value = "deletePrefilledTables", defaultValue = "false",
                  required = false) Boolean deletePrefilledTables) {
    this.deleteDatasetData(datasetId, dataflowId, providerId, preparationCode, deletePrefilledTables);
  }

  /**
   * Delete import table.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @LockMethod(removeWhenFinish = false)
  @DeleteMapping("/v1/{datasetId}/deleteTableData/{tableSchemaId}")
  @PreAuthorize("secondLevelAuthorize(#datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId, #datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Delete table data",
          notes = "Allowed roles: \n\n Reporting dataset: REPORTER WRITE, LEAD REPORTER \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 403, message = "Dataset not belong dataflow"),
          @ApiResponse(code = 401, message = "Unauthorize"),
          @ApiResponse(code = 500, message = "Error deleting data")})
  public Map<String, Object> deleteTableData(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @LockCriteria(
                  name = "tableSchemaId") @PathVariable("tableSchemaId") String tableSchemaId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "section_a") @RequestParam(value = "preparationCode", required = false) @LockCriteria(
                  name = "preparationCode") String preparationCode) {

    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);

    sendDeleteInitNotification(datasetId, dataflowId, providerId, preparationCode, "DELETE_TABLE_DATA_INIT");

    Long expectedDataflowId = datasetService.getDataFlowIdById(datasetId);
    Long resolvedDataflowId = (dataflowId != null) ? dataflowId : expectedDataflowId;

    validateDatasetBelongsToDataflow(datasetId, resolvedDataflowId, expectedDataflowId);

    Long jobId = null;
    JobStatusEnum jobStatus = JobStatusEnum.IN_PROGRESS;

    try {
      if (isPreparationDataset) {
        jobStatus = jobControllerZuul.checkEligibilityOfPreparationJob(JobTypeEnum.DELETE.getValue(), datasetId, preparationCode);
       } else {
        jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.DELETE.getValue(), false, resolvedDataflowId, providerId, Collections.singletonList(datasetId), null);
      }

      jobId = jobControllerZuul.addDeleteDataJob(datasetId, tableSchemaId, resolvedDataflowId, providerId, preparationCode, null, jobStatus);

      if (JobStatusEnum.REFUSED.equals(jobStatus)) {
        throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.DELETING_TABLE_DATA_REFUSED);
      }

      executeDeleteTableProcess(datasetId, tableSchemaId, preparationCode, resolvedDataflowId, providerId, jobId);
      LOG.info("Successfully deleted table data for dataflowId {}, datasetId {}, tableSchemaId {} and preparationCode {}", resolvedDataflowId, datasetId, tableSchemaId, preparationCode);

      return buildDeleteResponse(jobId, datasetId, resolvedDataflowId, providerId);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error deleting table data for dataflowId {} datasetId {} tableSchemaId {} and providerId {} Message: {}", resolvedDataflowId, datasetId, tableSchemaId, providerId, e.getMessage());
      throw e;
    } finally {
      // Release the lock manually
      deleteLocksToDeleteProcess(datasetId, tableSchemaId, preparationCode);
    }
  }

  private void sendDeleteInitNotification(Long datasetId, Long dataflowId, Long providerId, String preparationCode, String eventType) {

    UserNotificationContentVO content = new UserNotificationContentVO();
    content.setDatasetId(datasetId);
    content.setDataflowId(dataflowId);
    content.setProviderId(providerId);
    content.setPreparationCode(preparationCode);

    notificationControllerZuul.createUserNotificationPrivate(eventType, content);
  }

  private void validateDatasetBelongsToDataflow(Long datasetId, Long resolvedDataflowId, Long expectedDataflowId) {

    if (resolvedDataflowId == null || !resolvedDataflowId.equals(expectedDataflowId)) {
      String errorMessage = String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, resolvedDataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, errorMessage);
    }
  }

  private void executeDeleteTableProcess(Long datasetId, String tableSchemaId, String preparationCode, Long dataflowId, Long providerId, Long jobId) throws Exception {

    Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);

    if (Boolean.TRUE.equals(isBigDataflow)) {
      LOG.info("Deleting table data for big data dataflowId {}, datasetId {}, tableSchemaId {} and preparationCode {}", dataflowId, datasetId, tableSchemaId, preparationCode);
      bigDataDatasetService.deleteTableData(datasetId, dataflowId, providerId, preparationCode, tableSchemaId, jobId, true);
    } else {
      LOG.info("Deleting table data for dataflowId {}, datasetId {} and tableSchemaId {}", dataflowId, datasetId, tableSchemaId);
      // This method will release the lock
      deleteHelper.executeDeleteTableProcess(datasetId, tableSchemaId, jobId);
    }
  }

  private void executeDeleteDatasetProcess(Long datasetId, String preparationCode, Long dataflowId, Long providerId, Long jobId, Boolean deletePrefilledTables) throws Exception {

    Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);

    if(Boolean.TRUE.equals(isBigDataflow)){
      LOG.info("Deleting dataset data for big data dataflowId {}, datasetId {} and preparation code {}", dataflowId, datasetId, preparationCode);
      bigDataDatasetService.deleteDatasetData(datasetId, dataflowId, providerId, preparationCode, deletePrefilledTables, false, jobId);
    } else if (!isPreparationDataset && Boolean.TRUE.equals(isBigDataflow)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Preparation dataset deletion cannot be performed for a non Big Data dataset.");
    } else {
      LOG.info("Deleting dataset data for dataflowId {} and datasetId {}", dataflowId, datasetId);
      // This method will release the lock
      deleteHelper.executeDeleteDatasetProcess(datasetId, deletePrefilledTables, false, jobId);
    }
  }

  private Map<String, Object> buildDeleteResponse(Long jobId, Long datasetId, Long dataflowId, Long providerId) {
    Map<String, Object> result = new HashMap<>();
    String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;

    if (providerId != null) {
      pollingUrl += "&providerId=" + providerId;
    }

    result.put("jobId", jobId);
    result.put("pollingUrl", pollingUrl);

    return result;
  }
  /**
   * Delete import table legacy.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   */
  @Override
  @HystrixCommand
  @DeleteMapping("/{datasetId}/deleteImportTable/{tableSchemaId}")
  @PreAuthorize("secondLevelAuthorize(#datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId, #datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Delete table data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 403, message = "Dataset not belong dataflow"),
          @ApiResponse(code = 401, message = "Unauthorize"),
          @ApiResponse(code = 500, message = "Error deleting data")})
  public void deleteImportTableLegacy(
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(
                  name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @LockCriteria(
                  name = "tableSchemaId") @PathVariable("tableSchemaId") String tableSchemaId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "section_a") @RequestParam(value = "preparationCode", required = false) String preparationCode) {
    this.deleteTableData(datasetId, tableSchemaId, dataflowId, providerId, preparationCode);
  }

  /**
   * Export file.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param mimeType the mime type
   * @param exportFilterVO the export filter VO
   */
  @Override
  @HystrixCommand
  @PostMapping(value = "/exportFile")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASCHEMA_CUSTODIAN','DATASET_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Export file with data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully export"),
          @ApiResponse(code = 400, message = "Id table schema is incorrect"),
          @ApiResponse(code = 500, message = "Error exporting file")})
  public void exportFile(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @RequestParam("datasetId") Long datasetId,
          @ApiParam(type = "String", value = "table schema Id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "String", value = "mimeType (file extension)",
                  example = "csv") @RequestParam("mimeType") String mimeType,
          @RequestBody ExportFilterVO exportFilterVO) {
    String tableName =
            null != tableSchemaId ? datasetSchemaService.getTableSchemaName(null, tableSchemaId)
                    : datasetMetabaseService.findDatasetMetabase(datasetId).getDataSetName();
    if (null == tableName) {
      LOG.error("tableSchemaId not found: {}", tableSchemaId);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              EEAErrorMessage.IDTABLESCHEMA_INCORRECT);
    }
    try {
      LOG.info("Exporting table data for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
      fileTreatmentHelper.exportFile(datasetId, mimeType, tableSchemaId, tableName, exportFilterVO);
      LOG.info("Successfully exported table data for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
    } catch (EEAException | IOException e) {
      LOG.error("Error exporting table data from dataset id {} and tableSchemaId {}. Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.EXECUTION_ERROR);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting file for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Export file DL.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param mimeType the mime type
   * @param exportFilterVO the export filter VO
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @PostMapping(value = "/exportFileDL")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASCHEMA_CUSTODIAN','DATASET_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Export file with data", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully export"),
          @ApiResponse(code = 400, message = "Id table schema is incorrect"),
          @ApiResponse(code = 500, message = "Error exporting file")})
  public void exportFileDL(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @RequestParam("datasetId") Long datasetId,
          @ApiParam(type = "String", value = "table schema Id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "String", value = "mimeType (file extension)",
                  example = "csv") @RequestParam("mimeType") String mimeType,
          @RequestBody ExportFilterVO exportFilterVO,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "section_a") @RequestParam(value = "code", required = false) String preparationCode) {

    String tableName =
            null != tableSchemaId ? datasetSchemaService.getTableSchemaName(null, tableSchemaId)
                    : datasetMetabaseService.findDatasetMetabase(datasetId).getDataSetName();
    if (null == tableName) {
      LOG.error("tableSchemaId not found: {}", tableSchemaId);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              EEAErrorMessage.IDTABLESCHEMA_INCORRECT);
    }
    try {
      LOG.info("Exporting table data for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
      fileTreatmentHelper.exportFileDL(datasetId, mimeType, tableSchemaId, tableName, exportFilterVO, preparationCode);
      LOG.info("Successfully exported table data for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
    } catch (EEAException | IOException e) {
      LOG.error("Error exporting table data from dataset id {} and tableSchemaId {}. Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.EXECUTION_ERROR);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting file for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  @Override
  @HystrixCommand
  @GetMapping(value = "/tablesUpdated")
  @PreAuthorize("isAuthenticated()")
  @ApiOperation(value = "Tables updated since last release", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully result returned"),
      @ApiResponse(code = 500, message = "Error finding tables"),
      @ApiResponse(code = 400, message = "Bad request")})
  public ResponseEntity<?> tablesUpdatedAfterRelease(
      @ApiParam(type = "Long", value = "Reporting Dataset Id", example = "0") @RequestParam("datasetId") Long datasetId) {

    return tableDataRetriever.getTablesUpdatedAfterRelease(datasetId);
  }


  @Override
  @HystrixCommand
  @GetMapping(value = "/private/datasetsUpdated")
  @ApiOperation(value = "Datasets updated since last release")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully result returned"),
      @ApiResponse(code = 500, message = "Error finding tables"),
      @ApiResponse(code = 400, message = "Bad request")})
  public ResponseEntity<?> datasetsUpdatedAfterRelease(Long datasetId) {

    return tableDataRetriever.checkDatasetEditedAfterRelease(datasetId);
  }

  /**
   * Export file through integration.
   *
   * @param datasetId the dataset id
   * @param integrationId the integration id
   * @param preparationCode the preparation code
   */
  @Override
  @HystrixCommand
  @GetMapping("/exportFileThroughIntegration")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASCHEMA_CUSTODIAN','DATASET_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
  @ApiOperation(value = "Export file through integration", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting file")})
  public void exportFileThroughIntegration(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @RequestParam("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Integration id",
                  example = "0") @RequestParam("integrationId") Long integrationId,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "0") @RequestParam(value = "code", required = false) String preparationCode) {

    UserNotificationContentVO userNotificationContentVO = new UserNotificationContentVO();
    userNotificationContentVO.setDatasetId(datasetId);
    DataSetMetabaseVO datasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
    userNotificationContentVO.setDatasetName(datasetMetabaseVO.getDataSetName());
    notificationControllerZuul.createUserNotificationPrivate("EXTERNAL_EXPORT_DESIGN_INIT",
            userNotificationContentVO);

    try {
      LOG.info("Exporting data through integration for datasetId {} and integrationId {} and preparationCode {}", datasetId, integrationId, preparationCode);
      datasetService.exportFileThroughIntegration(datasetId, integrationId, preparationCode);
      LOG.info("Successfully exported data through integration for datasetId {} and integrationId {}", datasetId, integrationId);
    } catch (EEAException e) {
      LOG.error("Error exporting file through integration for datasetId {} and integrationId {} Message: {}", datasetId, integrationId, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.EXPORTING_FILE_INTEGRATION);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting file through integration  with id {} for datasetId {} Message: {}", integrationId, datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Insert id data schema.
   *
   * @param datasetId the dataset id
   * @param idDatasetSchema the id dataset schema
   */
  @Override
  @HystrixCommand
  @PostMapping("/private/{id}/insertIdSchema")
  @ApiOperation(value = "Insert dataschema id", hidden = true)
  public void insertIdDataSchema(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @PathVariable("id") Long datasetId,
          @ApiParam(type = "String", value = "dataset schema Id",
                  example = "19D0B971B7E0D2FB66B77F2A8DBA4964") @RequestParam("idDatasetSchema") String idDatasetSchema) {
    try {
      LOG.info("Inserting dataSchema for datasetId {} and dataSchemaId {}", datasetId, idDatasetSchema);
      datasetService.insertSchema(datasetId, idDatasetSchema);
      LOG.info("Successfully inserted dataSchema for datasetId {} and dataSchemaId {}", datasetId, idDatasetSchema);
    } catch (EEAException e) {
      LOG.error("Error inserting dataSchema for datasetId {} and dataSchemaId {} Message: {}", datasetId, idDatasetSchema, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.INSERTING_DATASCHEMA);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error inserting dataSchema with id {} for datasetId {} Message: {}", idDatasetSchema, datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Update field.
   *
   * @param datasetId the dataset id
   * @param field the field
   * @param updateCascadePK the update cascade PK
   * @param recordId the recordId
   * @param tableSchemaId the tableSchemaId
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @PutMapping("/{id}/updateField")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD', 'TESTDATASET_STEWARD')")
  @ApiOperation(value = "Update field", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully updated field"),
          @ApiResponse(code = 404, message = "Error updating field, field not found"),
          @ApiResponse(code = 400, message = "Error updating field, table is read only")})
  public void updateField(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @PathVariable("id") Long datasetId,
          @ApiParam(value = "Field Object") @RequestBody FieldVO field,
          @ApiParam(type = "boolean", value = "update cascade", example = "true") @RequestParam(
                  value = "updateCascadePK", required = false) boolean updateCascadePK,
          @RequestParam(value = "recordId", required = false) String recordId,
          @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId) {
    if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId, field.getIdFieldSchema(),
            EntityTypeEnum.FIELD)) {
      LOG.error("Error updating a field in the dataset {}. The table is read only",
              datasetId);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
    }
    try {
      Long dataflowId = datasetService.getDataFlowIdById(datasetId);
      Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if(Boolean.TRUE.equals(isBigDataflow)){
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        Long providerId = datasetService.getDataProviderIdById(datasetId);
        TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
        //TODO APBO Preparation code should be added here when edit functionality is implemented for prep sets.
        if(tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, null, tableSchemaVO.getIdTableSchema()))) {
          bigDataDatasetService.updateField(dataflowId, providerId, datasetId, field, recordId, tableSchemaVO, updateCascadePK);
        }
        else{
          throw new Exception("The table data are not manually editable or the iceberg table has not been created");
        }
      }
      else {
        updateRecordHelper.executeFieldUpdateProcess(datasetId, field, updateCascadePK);
      }
    } catch (EEAException e) {
      LOG.error("Error updating a field in the dataset {}. Message: {}", datasetId,
              e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.UPDATING_FIELD);
    } catch (Exception e) {
      String fieldId = (field != null) ? field.getId() : null;
      LOG.error("Unexpected error! Error updating field with id {} for datasetId {} Message: {}", fieldId, datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Update field.
   *
   * @param datasetId the dataset id
   * @param fields the fields
   * @param updateCascadePK the update cascade PK
   * @param recordId the recordId
   * @param tableSchemaId the tableSchemaId
   */
  @SneakyThrows
  @Override
  @HystrixCommand
  @PutMapping("/{id}/updateWebformFields")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD', 'TESTDATASET_STEWARD')")
  @ApiOperation(value = "Update field", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully updated field"),
      @ApiResponse(code = 404, message = "Error updating field, field not found"),
      @ApiResponse(code = 400, message = "Error updating field, table is read only")})
  public void updateWebformFields(
      @ApiParam(type = "Long", value = "Dataset Id",
          example = "0") @PathVariable("id") Long datasetId,
      @ApiParam(value = "Field Object") @RequestBody List<FieldVO> fields,
      @ApiParam(type = "boolean", value = "update cascade", example = "true") @RequestParam(
          value = "updateCascadePK", required = false) boolean updateCascadePK,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId) {

    for (FieldVO field : fields) {
      if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId, field.getIdFieldSchema(),
          EntityTypeEnum.FIELD)) {
        LOG.error("Error updating a field in the dataset {}. The table is read only",
            datasetId);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
      }
    }

    try {
      Long dataflowId = datasetService.getDataFlowIdById(datasetId);
      Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if(Boolean.TRUE.equals(isBigDataflow)){
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        Long providerId = datasetService.getDataProviderIdById(datasetId);
        TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
        //TODO APBO Preparation code should be added here when edit functionality is implemented for prep sets.
        if(tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
            && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, null, tableSchemaVO.getIdTableSchema()))) {
          bigDataDatasetService.updateFields(dataflowId, providerId, datasetId, fields, recordId, tableSchemaVO, updateCascadePK);
        }
        else{
          throw new Exception("The table data are not manually editable or the iceberg table has not been created");
        }
      }
      else {
        for (FieldVO field : fields) {
          updateRecordHelper.executeFieldUpdateProcess(datasetId, field, updateCascadePK);
        }
      }
    } catch (EEAException e) {
      LOG.error("Error updating a field in the dataset {}. Message: {}", datasetId,
          e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.UPDATING_FIELD);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error updating fields for datasetId {} Message: {}", datasetId, e.getMessage());
      throw e;
    }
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
   */
  @Override
  @PreAuthorize("isAuthenticated()")
  @ApiOperation(value = "Get field values referenced", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully get data"),
          @ApiResponse(code = 500, message = "Error getting data")})
  @GetMapping("/{id}/datasetSchemaId/{datasetSchemaId}/fieldSchemaId/{fieldSchemaId}/getFieldsValuesReferenced")
  public List<FieldVO> getFieldValuesReferenced(@PathVariable("id") Long datasetIdOrigin,
                                                @PathVariable("datasetSchemaId") String datasetSchemaId,
                                                @PathVariable("fieldSchemaId") String fieldSchemaId,
                                                @RequestParam(value = "conditionalValue", required = false) String conditionalValue,
                                                @RequestParam(value = "searchValue", required = false) String searchValue,
                                                @RequestParam(value = "resultsNumber", required = false) Integer resultsNumber) {
    List<FieldVO> fieldVOs;
    try {
      Long dataflowId = datasetService.getDataFlowIdById(datasetIdOrigin);
      Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if(Boolean.TRUE.equals(isBigDataflow)){
        fieldVOs = bigDataDatasetService.getFieldValuesReferencedDL(datasetIdOrigin, datasetSchemaId,
                fieldSchemaId, conditionalValue, searchValue, resultsNumber);
      }
      else{
        fieldVOs = datasetService.getFieldValuesReferenced(datasetIdOrigin, datasetSchemaId,
                fieldSchemaId, conditionalValue, searchValue, resultsNumber);
      }
      return fieldVOs;
    } catch (EEAException e) {
      LOG.error("Error with dataset id {}  caused {}", datasetIdOrigin, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.RETRIEVING_REFERENCED_FIELD);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error retrieving field values referenced for datasetSchemaId {} and fieldSchemaId {} Message: {}", datasetSchemaId, fieldSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Etl export dataset.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param limit the limit
   * @param offset the offset
   * @param filterValue the filter value
   * @param columnName the column name
   * @param dataProviderCodes the data provider codes
   * @return the ETL dataset VO
   */
  @Override
  @GetMapping("/v1/{datasetId}/etlExport")
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
  @ApiOperation(value = "Export data by dataset id",
          notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting data"),
          @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public ResponseEntity<StreamingResponseBody> etlExportDataset(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam("dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "Integer", value = "Limit", example = "0") @RequestParam(value = "limit",
                  defaultValue = "10000") Integer limit,
          @ApiParam(type = "Integer", value = "Offset", example = "0") @RequestParam(value = "offset",
                  defaultValue = "0") Integer offset,
          @ApiParam(type = "String", value = "Filter value", example = "value") @RequestParam(
                  value = "filterValue", required = false) String filterValue,
          @ApiParam(type = "String", value = "Filter column name", example = "column") @RequestParam(
                  value = "columnName", required = false) String columnName,
          @ApiParam(type = "String", value = "Data provider codes", example = "BE,DK") @RequestParam(
                  value = "dataProviderCodes", required = false) String dataProviderCodes,
          @ApiParam(type = "String", value = "Preparation code", example = "Austria_a") @RequestParam(
                  value = "code", required = false) String preparationCode) {

    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }
    try {
      LOG.info("Calling etlExport for dataflowId {} and datasetId {}", dataflowId, datasetId);
      StreamingResponseBody responsebody = outputStream -> datasetService.etlExportDataset(datasetId,
              outputStream, tableSchemaId, limit, offset, filterValue, columnName, dataProviderCodes, preparationCode);
      LOG.info("Successfully called etlExport for dataflowId {} and datasetId {}",dataflowId, datasetId);
      return ResponseEntity.ok().contentType(MediaType.APPLICATION_STREAM_JSON).body(responsebody);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in etlExportDataset for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }


  @Override
  @GetMapping("/v2/etlExport/{datasetId}")
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
  @ApiOperation(value = "Export data by dataset id",
          notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting data"),
          @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public ResponseEntity<StreamingResponseBody> etlExportDatasetV2(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam("dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "Integer", value = "Limit", example = "0") @RequestParam(value = "limit",
                  defaultValue = "10000") Integer limit,
          @ApiParam(type = "Integer", value = "Offset", example = "0") @RequestParam(value = "offset",
                  defaultValue = "0") Integer offset,
          @ApiParam(type = "String", value = "Filter value", example = "value") @RequestParam(
                  value = "filterValue", required = false) String filterValue,
          @ApiParam(type = "String", value = "Filter column name", example = "column") @RequestParam(
                  value = "columnName", required = false) String columnName,
          @ApiParam(type = "String", value = "Data provider codes", example = "BE,DK") @RequestParam(
                  value = "dataProviderCodes", required = false) String dataProviderCodes,
          @ApiParam(type = "String", value = "Preparation code", example = "Austria_a") @RequestParam(
                  value = "code", required = false) String preparationCode) {

    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }

    try {
      LOG.info("Calling etlExport v2 for dataflowId {} and datasetId {} and preparation code {}", dataflowId, datasetId,preparationCode);
      StreamingResponseBody responsebody = outputStream -> datasetService.etlExportDataset(datasetId,
              outputStream, tableSchemaId, limit, offset, filterValue, columnName, dataProviderCodes, preparationCode);
      LOG.info("Successfully called etlExport v2 for dataflowId {} and datasetId {} and preparation code {}", dataflowId, datasetId, preparationCode);

      return ResponseEntity.ok().contentType(MediaType.APPLICATION_STREAM_JSON).body(responsebody);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in etlExportDatasetV2 for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Etl export dataset legacy.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param limit the limit
   * @param offset the offset
   * @param filterValue the filter value
   * @param columnName the column name
   * @return the response entity
   */
  @Override
  @GetMapping("/{datasetId}/etlExport")
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT')")
  @ApiOperation(value = "Export data by dataset id", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting data"),
          @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public ResponseEntity<StreamingResponseBody> etlExportDatasetLegacy(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam("dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "Integer", value = "Limit", example = "0") @RequestParam(value = "limit",
                  defaultValue = "10000") Integer limit,
          @ApiParam(type = "Integer", value = "Offset", example = "0") @RequestParam(value = "offset",
                  defaultValue = "0") Integer offset,
          @ApiParam(type = "String", value = "Filter value", example = "value") @RequestParam(
                  value = "filterValue", required = false) String filterValue,
          @ApiParam(type = "String", value = "Filter column name", example = "column") @RequestParam(
                  value = "columnName", required = false) String columnName,
          @ApiParam(type = "String", value = "Preparation code", example = "Austria_a") @RequestParam(
                  value = "code", required = false) String preparationCode) {
    return this.etlExportDatasetV2(datasetId, dataflowId, providerId, tableSchemaId, limit, offset,
            filterValue, columnName, null, preparationCode);
  }

  /**
   * Etl export dataset.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param limit the limit
   * @param offset the offset
   * @param filterValue the filter value
   * @param columnName the column name
   * @param dataProviderCodes the data provider codes
   * @return the ETL dataset VO
   */
  @Override
  @GetMapping("/v3/etlExport/{datasetId}")
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
  @ApiOperation(value = "Export data by dataset id",
          notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting data"),
          @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public Map<String, Object> etlExportDatasetWithJob(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam("dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "Integer", value = "Limit", example = "0") @RequestParam(value = "limit", required = false) Integer limit,
          @ApiParam(type = "Integer", value = "Offset", example = "0") @RequestParam(value = "offset", required = false,
                  defaultValue = "0") Integer offset,
          @ApiParam(type = "String", value = "Filter value", example = "value") @RequestParam(
                  value = "filterValue", required = false) String filterValue,
          @ApiParam(type = "String", value = "Filter column name", example = "column") @RequestParam(
                  value = "columnName", required = false) String columnName,
          @ApiParam(type = "String", value = "Data provider codes", example = "BE,DK") @RequestParam(
                  value = "dataProviderCodes", required = false) String dataProviderCodes,
          @ApiParam(type = "String", value = "Preparation code", example = "Austria_a") @RequestParam(
                  value = "code", required = false) String preparationCode) {

    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }
    //we validate the request parms before processing to the job
    validateEtlExportFilter(datasetId, tableSchemaId, filterValue, columnName);
    try {
      Long jobId = jobControllerZuul.addFileExportJob(datasetId, dataflowId, providerId, tableSchemaId, limit, offset, filterValue, columnName, dataProviderCodes, false, false ,false, preparationCode);
      Map<String, Object> result = new HashMap<>();
      String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
      if(providerId != null){
        pollingUrl+= "&providerId=" + providerId;
      }
      result.put("pollingUrl", pollingUrl);
      result.put("status", "Preparing file");
      return result;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in v3 etlExportDataset for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Validates the filter parameters of an ETL export request before the export job is created.
   * Refs #303359: previously these checks only ran inside the asynchronous export, so invalid
   * requests produced FAILED jobs ("Param column is illegal") or silently empty tables (Dremio
   * PARSE/VALIDATION errors for unknown or unquoted columns) with no feedback to the caller.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id (optional)
   * @param filterValue the filter value (optional)
   * @param columnName the column name (optional)
   */
  private void validateEtlExportFilter(Long datasetId, String tableSchemaId, String filterValue,
                                       String columnName) {
    // 1. reserved SQL words (e.g. the example "column") => 422
    if (isReservedSqlWord(columnName) || isReservedSqlWord(filterValue)) {
      String message = String.format(
              "Invalid etlExport request for datasetId %s: columnName '%s' / filterValue '%s' is a reserved SQL word",
              datasetId, columnName, filterValue);
      LOG.warn(message);
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
    // the job applies the column filter only when both columnName and filterValue are given
    // (columnName alone stays ignored, as before)
    boolean hasColumnFilter = StringUtils.isNotBlank(columnName) && StringUtils.isNotEmpty(filterValue);
    // no table and no column filter => nothing more to check
    if (!hasColumnFilter && StringUtils.isBlank(tableSchemaId)) {
      return;
    }
    // 2. load the dataset schema
    List<TableSchemaVO> tables;
    try {
      String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
      DataSetSchemaVO schema = datasetSchemaService.getDataSchemaById(datasetSchemaId);
      tables = schema != null && schema.getTableSchemas() != null ? schema.getTableSchemas()
              : new ArrayList<>();
    } catch (EEAException e) {
      LOG.error("Could not validate etlExport filter for datasetId {}", datasetId, e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.SCHEMA_NOT_FOUND);
    }
    // 3. restrict to the requested table, if any => 400 if it doesn't exist
    if (StringUtils.isNotBlank(tableSchemaId)) {
      tables = tables.stream().filter(t -> tableSchemaId.equals(t.getIdTableSchema()))
              .collect(Collectors.toList());
      if (tables.isEmpty()) {
        String message = String.format("Invalid etlExport request for datasetId %s: tableSchemaId %s not found",
                datasetId, tableSchemaId);
        LOG.warn(message);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
      }
    }
    if (!hasColumnFilter) {
      return;
    }
    // 4. column must exist (trimmed, case-insensitive) in that table / at least one table => else 400
    String requested = columnName.trim();
    boolean columnExists = tables.stream()
            .filter(t -> t.getRecordSchema() != null && t.getRecordSchema().getFieldSchema() != null)
            .flatMap(t -> t.getRecordSchema().getFieldSchema().stream())
            .map(FieldSchemaVO::getName)
            .anyMatch(name -> name != null && name.trim().equalsIgnoreCase(requested));
    if (!columnExists) {
      String message = String.format(
              "Invalid etlExport request for datasetId %s: column '%s' does not exist in %s",
              datasetId, columnName,
              StringUtils.isNotBlank(tableSchemaId) ? "table " + tables.get(0).getNameTableSchema()
                      : "any table of the dataset");
      LOG.warn(message);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
  }

  /**
   * V4 Etl export dataset. Exports zip which include csv with record id
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the table schema id
   * @param includeAttachments includeAttachments if true, returns attachments in the zip
   * @return a hashmap
   */
  @Override
  @GetMapping("/v4/etlExport/{datasetId}")
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
  @ApiOperation(value = "Export data by dataset id",
          notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting data"),
          @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public Map<String, Object> etlExportZipCsv(@ApiParam(type = "Long", value = "Dataset id",
                                              example = "0") @PathVariable("datasetId") Long datasetId,
                                      @ApiParam(type = "Long", value = "Dataflow id",
                                              example = "0") @RequestParam("dataflowId") Long dataflowId,
                                      @ApiParam(type = "Long", value = "Provider id",
                                              example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
                                      @ApiParam(type = "String", value = "Table schema id",
                                              example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                                              required = false) String tableSchemaId,
                                      @ApiParam(type = "String", value = "Data provider codes", example = "BE,DK") @RequestParam(
                                              value = "dataProviderCodes", required = false) String dataProviderCodes,
                                      @ApiParam(type = "Boolean", value = "includeAttachments", example = "0")
                                               @RequestParam(value = "includeAttachments", required = false) Boolean includeAttachments,
                                      @ApiParam(type = "String", value = "Preparation code", example = "Austria_a") @RequestParam(
                                              value = "code", required = false) String preparationCode){
    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }
    try {
      Long jobId = jobControllerZuul.addFileExportJob(datasetId, dataflowId, providerId, tableSchemaId, null, null, null, null, dataProviderCodes, true, false ,includeAttachments, preparationCode);
      Map<String, Object> result = new HashMap<>();
      String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
      if(providerId != null){
        pollingUrl+= "&providerId=" + providerId;
      }
      result.put("pollingUrl", pollingUrl);
      result.put("status", "Preparing file");
      return result;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in v4 etlExportDataset for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  @Override
  @GetMapping("/v5/etlExport/{datasetId}")
  @HystrixCommand(commandProperties = {@HystrixProperty(
      name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
  @ApiOperation(value = "Export parquet data by dataset id",
      notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
      @ApiResponse(code = 500, message = "Error exporting data"),
      @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public Map<String, Object> etlExportZipParquet(@ApiParam(type = "Long", value = "Dataset id",
                                                       example = "0") @PathVariable("datasetId") Long datasetId,
                                                 @ApiParam(type = "Long", value = "Dataflow id",
                                                     example = "0") @RequestParam("dataflowId") Long dataflowId,
                                                 @ApiParam(type = "Long", value = "Provider id",
                                                     example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
                                                 @ApiParam(type = "String", value = "Table schema id",
                                                     example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                                                     required = false) String tableSchemaId,
                                                 @ApiParam(type = "String", value = "Data provider codes", example = "BE,DK") @RequestParam(
                                                     value = "dataProviderCodes", required = false) String dataProviderCodes,
                                                 @ApiParam(type = "Boolean", value = "includeAttachments", example = "0")
                                                   @RequestParam(value = "includeAttachments", required = false) Boolean includeAttachments,
                                                 @ApiParam(type = "String", value = "Preparation code", example = "Austria_a")
                                                   @RequestParam(value = "code", required = false) String preparationCode) {
    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
          String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
          String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }
    try {
      Long jobId = jobControllerZuul.addFileExportJob(datasetId, dataflowId, providerId, tableSchemaId, null, null, null, null, dataProviderCodes, false, true , includeAttachments, preparationCode);
      Map<String, Object> result = new HashMap<>();
      String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
      if(providerId != null){
        pollingUrl+= "&providerId=" + providerId;
      }
      result.put("pollingUrl", pollingUrl);
      result.put("status", "Preparing file");
      return result;
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in v4 etlExportDataset for datasetId {} and tableSchemaId {} Message: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Etl import dataset.
   *
   * @param datasetId the dataset id
   * @param etlDatasetVO the etl dataset VO
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param replaceData
   */
  @Override
  @PostMapping("/v1/{datasetId}/etlImport")
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Import data by dataset id",
          notes = "Allowed roles: \n\n Reporting dataset: REPORTER WRITE, LEAD REPORTER \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully imported"),
      @ApiResponse(code = 500, message = "Error importing data"),
      @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public Map<String, Object> etlImportDataset(
      @ApiParam(type = "Long", value = "Dataset id",
          example = "0") @PathVariable("datasetId") Long datasetId,
      @ApiParam(value = "Data object") @RequestBody ETLDatasetVO etlDatasetVO,
      @ApiParam(type = "Long", value = "Dataflow id",
          example = "0") @RequestParam("dataflowId") Long dataflowId,
      @ApiParam(type = "Long", value = "Provider id",
          example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
      @ApiParam(type = "Boolean", value = "Replace Data",
              example = "0") @RequestParam(value = "replaceData", required = false, defaultValue = "false") Boolean replaceData) {

    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }
    // check if dataset is reportable
    if (!datasetService.isDatasetReportable(datasetId)) {
      LOG.error("The dataset {} is not reportable", datasetId);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              String.format(EEAErrorMessage.DATASET_NOT_REPORTABLE, datasetId));
    }
    Long jobId = null;
    try {
      //check eligibility of new job
      List<Long> datasetIds = new ArrayList<>();
      datasetIds.add(datasetId);
      JobStatusEnum jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.ETL_IMPORT.getValue(), false, dataflowId, providerId, datasetIds, null);
      if(jobStatus.getValue().equals(JobStatusEnum.REFUSED.getValue())){
        LOG.info("Added etl import job with id {} for datasetId {} with status REFUSED", jobId, datasetId);
        throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.IMPORTING_REFUSED);
      }
      jobId = jobControllerZuul.addEtlImportJob(datasetId, dataflowId, providerId, jobStatus, replaceData, null, null, null, null);

      LOG.info("Calling etlImport for jobId {} dataflowId {} datasetId {} and replaceData {}", jobId, dataflowId, datasetId, replaceData);
      fileTreatmentHelper.etlImportDataset(datasetId, etlDatasetVO, providerId, replaceData, jobId);

      Map<String, Object> result = new HashMap<>();
      String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
      if(providerId != null){
        pollingUrl+= "&providerId=" + providerId;
      }
      result.put("jobId", jobId);
      result.put("pollingUrl", pollingUrl);

      return result;
    } catch (EEAException e) {
      if (jobId != null){
        jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
      }
      LOG.error("The etlImportDataset failed on dataflowId {} and datasetId {} Message: {}", dataflowId, datasetId,
          e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.IMPORTING_DATA_DATASET);
    } catch (Exception e) {
      if (jobId != null){
        jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
      }
      LOG.error("Unexpected error! Error in etlImportDataset for dataflowId {} datasetId {} and providerId {} Message: {}", dataflowId, datasetId, providerId, e.getMessage());
      throw e;
    }
  }

  /**
   * Etl import dataset legacy.
   *
   * @param datasetId the dataset id
   * @param etlDatasetVO the etl dataset VO
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param replaceData
   */
  @Override
  @PostMapping("/{datasetId}/etlImport")
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiOperation(value = "Import data by dataset id", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully imported"),
      @ApiResponse(code = 500, message = "Error importing data"),
      @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public Map<String, Object> etlImportDatasetLegacy(
      @ApiParam(type = "Long", value = "Dataset id",
          example = "0") @PathVariable("datasetId") Long datasetId,
      @ApiParam(value = "Data object") @RequestBody ETLDatasetVO etlDatasetVO,
      @ApiParam(type = "Long", value = "Dataflow id",
          example = "0") @RequestParam("dataflowId") Long dataflowId,
      @ApiParam(type = "Long", value = "Provider id",
          example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
      @ApiParam(type = "Boolean", value = "Replace Data",
              example = "0") @RequestParam(value = "replaceData", required = false, defaultValue = "false") Boolean replaceData) {
    return this.etlImportDataset(datasetId, etlDatasetVO, dataflowId, providerId, replaceData);
  }

  /**
   * Etl import dataset Big Data.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param replaceData the provider id
   * @param tableSchemaId the table schema id
   * @param delimiter
   * @param filePathInS3
   */
  @Override
  @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @PostMapping("/{datasetId}/etlImportDL")
  public Map<String, Object> etlImportDatasetDL(@PathVariable("datasetId") Long datasetId, @RequestParam("dataflowId") Long dataflowId,
                                         @RequestParam(value = "providerId", required = false) Long providerId,
                                         @RequestParam(value = "replaceData", required = false, defaultValue = "false") Boolean replaceData,
                                         @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                                         @RequestParam(value = "delimiter") String delimiter,
                                         @RequestBody String filePathInS3,
                                         @RequestParam(value = "code", required = false) String preparationCode) throws Exception {
    Long jobId = null;
    try{
      LOG.info("Called etlImportDatasetDL for dataflowId {} datasetId {} and providerId {} and filePathInS3 {} and preparationCode {}", dataflowId, datasetId, providerId, filePathInS3, preparationCode);
      filePathInS3 = filePathInS3.trim();
      // check if dataset belongs to dataflow
      if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
        String errorMessage = String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
        LOG.error(errorMessage);
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
      }
      DataFlowVO dataFlowVO = dataFlowControllerZuul.getMetabaseById(dataflowId);
      // check if dataflow is big data
      if(!dataFlowVO.getBigData()){
        LOG.error("Dataflow {} is not big data", dataflowId);
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, String.format(EEAErrorMessage.DATAFLOW_NOT_BIG_DATA, datasetId, dataflowId));
      }
      // check if dataset is reportable
      if (!datasetService.isDatasetReportable(datasetId)) {
        LOG.error("The dataset {} is not reportable", datasetId);
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                String.format(EEAErrorMessage.DATASET_NOT_REPORTABLE, datasetId));
      }

      //check if iceberg is enabled
      String userEditingDataset;
      if (StringUtils.isBlank(tableSchemaId)) {
        userEditingDataset = datasetTableService.getDatasetEditingUsername(datasetId, preparationCode);

      }
      else {
        userEditingDataset = datasetTableService.getDatasetEditingUsernameForTable(datasetId, preparationCode, tableSchemaId);
      }
      if (userEditingDataset != null) {
        LOG.error("Can not etl import for datasetId {} because the table is locked for username {}", datasetId, userEditingDataset);
        throw new ResponseStatusException(HttpStatus.CONFLICT, EEAErrorMessage.DATASET_IS_LOCKED_FOR_EDITING + userEditingDataset);
      }

      JobStatusEnum jobStatus;
      //check eligibility of new job

      if (StringUtils.isBlank(preparationCode)) { // NOT Preparation eligibility check
        List<Long> datasetIds = new ArrayList<>();
        datasetIds.add(datasetId);
        jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.ETL_IMPORT.getValue(), false, dataflowId, providerId, datasetIds, null);
      }
      else {
        jobStatus = jobControllerZuul.checkEligibilityOfPreparationJob(JobTypeEnum.ETL_IMPORT.getValue(),  datasetId, preparationCode);
      }

      if(jobStatus.getValue().equals(JobStatusEnum.REFUSED.getValue())){
        LOG.info("Added etl import job with id {} for datasetId {} with status REFUSED", jobId, datasetId);
        throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.IMPORTING_REFUSED);
      }
      jobId = jobControllerZuul.addEtlImportJob(datasetId, dataflowId, providerId, jobStatus, replaceData, tableSchemaId, delimiter, filePathInS3, preparationCode);

      DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      providerId = (providerId != null) ? providerId : dataSetMetabaseVO.getDataProviderId();
      providerId = (providerId != null) ? providerId : 0L;
      LOG.info("Calling etlImport for jobId {} dataflowId {} datasetId {} and replaceData {}", jobId, dataflowId, datasetId, replaceData);
      bigDataDatasetService.etlImportDataset(datasetId, dataflowId, providerId, replaceData, tableSchemaId, delimiter, filePathInS3, jobId, dataFlowVO, dataSetMetabaseVO, preparationCode);

      Map<String, Object> result = new HashMap<>();
      String pollingUrl = "/orchestrator/jobs/pollForJobStatus/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
      // Avoid including providerId in polling URL if null or 0 due to 403 http response.
      if(providerId != null && providerId != 0L){
        pollingUrl+= "&providerId=" + providerId;
      }
      result.put("jobId", jobId);
      result.put("pollingUrl", pollingUrl);

      return result;
    }
    catch(Exception e){
      LOG.error("Unexpected error! Error in etlImportDatasetDL for dataflowId {} datasetId {} and providerId {} and filePathInS3 {} Message: {}", dataflowId, datasetId, providerId, filePathInS3, e.getMessage());
      throw e;
    }
  }

  /**
   * Gets the attachment.
   *
   * @param datasetId the dataset id
   * @param idField the field id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param fileName the file name
   * @param recordId the recordId
   * @return the attachment
   */
  @Override
  @HystrixCommand
  @GetMapping(value = "/v1/{datasetId}/field/{fieldId}/attachment",
          produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  @ApiOperation(value = "Download attachment by field id",
          notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully getted"),
          @ApiResponse(code = 500, message = "Error getting attachment"),
          @ApiResponse(code = 404, message = "Error downloading attachment from dataset")})
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD')")
  public ResponseEntity<byte[]> getAttachment(
          @ApiParam(type = "Long", value = "Dataset id", example = "0")
          @PathVariable("datasetId") Long datasetId,

          @ApiParam(type = "String", value = "Field id", example = "19D0B971B7E0D2FB66B77F2A8DBA4964")
          @PathVariable("fieldId") String idField,

          @ApiParam(type = "Long", value = "Dataflow id", example = "0")
          @RequestParam(value = "dataflowId") Long dataflowId,

          @ApiParam(type = "Long", value = "Provider id", example = "0")
          @RequestParam(value = "providerId", required = false) Long providerId,

          @ApiParam(type = "String", value = "Table schema name", example = "table")
          @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,

          @ApiParam(type = "String", value = "Field name", example = "table")
          @RequestParam(value = "fieldName", required = false) String fieldName,

          @ApiParam(type = "String", value = "File name", example = "file")
          @RequestParam(value = "fileName", required = false) String fileName,

          @ApiParam(type = "String", value = "Record id", example = "SDHFKSD792812")
          @RequestParam(value = "recordId", required = false) String recordId,

          @ApiParam(type = "String", value = "Provider code", example = "AT")
          @RequestParam(value = "providerCode", required = false) String providerCode,

          @ApiParam(type = "String", value = "Preparation code", example = "dataset1-prepset1")
          @RequestParam(value = "preparationCode", required = false) String preparationCode) {

    LOG.info("Downloading attachment from the datasetId {} preparationCode {}", datasetId, preparationCode);
    try {
      if (providerId == null) {
        final DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
        providerId = dataset.getDataProviderId();
      }
      final Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      byte[] file;
      String filename;
      if (Boolean.TRUE.equals(isBigDataflow)) {
        final AttachmentDLVO attachment = bigDataDatasetService.getAttachmentDL(datasetId, preparationCode, dataflowId, providerId, tableSchemaName, fieldName, fileName, recordId, providerCode);
        file = attachment.getContent();
        filename = attachment.getFileName();
      }
      else {
        final AttachmentValue attachment = datasetService.getAttachment(datasetId, idField);
        file = attachment.getContent();
        filename = attachment.getFileName();
      }
      final HttpHeaders httpHeaders = new HttpHeaders();
      httpHeaders.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename);
      return new ResponseEntity<>(file, httpHeaders, HttpStatus.OK);
    }
    catch (EEAException | IOException e) {
      LOG.error("Error downloading attachment from the datasetId {} preparationCode {} and fieldId {}, with message: {}",
              datasetId, preparationCode, idField, e.getMessage());
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, EEAErrorMessage.DOWNLOADING_ATTACHMENT_IN_A_DATAFLOW);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error retrieving attachment for dataflowId {} datasetId {} preparationCode {} fieldId {} and providerId {} Message: {}",
              dataflowId, datasetId, preparationCode, idField, providerId, e.getMessage());
      throw e;
    }
  }

  /**
   * Gets the attachment legacy.
   *
   * @param datasetId the dataset id
   * @param idField the field id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param fileName the file name
   * @param recordId the recordId
   * @return the attachment legacy
   */
  @Override
  @HystrixCommand
  @GetMapping(value = "/{datasetId}/field/{fieldId}/attachment",
          produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  @ApiOperation(value = "Download attachment by field id", hidden = true)
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully getted"),
          @ApiResponse(code = 500, message = "Error getting attachments"),
          @ApiResponse(code = 404, message = "Error downloading attachment from dataset")})
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD')")
  public ResponseEntity<byte[]> getAttachmentLegacy(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "String", value = "Field id",
                  example = "19D0B971B7E0D2FB66B77F2A8DBA4964") @PathVariable("fieldId") String idField,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema name", example = "table") @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
          @ApiParam(type = "String", value = "Field name", example = "table") @RequestParam(value = "fieldName", required = false) String fieldName,
          @ApiParam(type = "String", value = "File name", example = "file") @RequestParam(value = "fileName", required = false) String fileName,
          @ApiParam(type = "String", value = "Record id", example = "SDHFKSD792812") @RequestParam(value = "recordId", required = false) String recordId,
          @ApiParam(type = "String", value = "Provider code", example = "AT") @RequestParam(value = "providerCode", required = false) String providerCode) {
    return this.getAttachment(datasetId, idField, dataflowId, providerId, tableSchemaName, fieldName, fileName, recordId, providerCode, null);
  }

  /**
   * Update attachment.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param idField the id field
   * @param file the file
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param recordId the recordId
   * @param previousFileName the previousFileName
   */
  @Override
  @HystrixCommand
  @PutMapping("/v1/{datasetId}/field/{fieldId}/attachment")
  @ApiOperation(value = "Update attachment by field id",
          notes = "Allowed roles: \n\n Reporting dataset: LEAD REPORTER, REPORTER WRITE, NATIONAL COORDINATOR \n\n Data collection: CUSTODIAN, STEWARD\n\n Test dataset: CUSTODIAN, STEWARD , STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully getted"),
          @ApiResponse(code = 500, message = "Error updating attachment"),
          @ApiResponse(code = 400, message = "Table is read only or file format is invalid")})
  public void updateAttachment(
          @ApiParam(type = "Long", value = "Dataset id", example = "0")
          @PathVariable("datasetId") Long datasetId,

          @ApiParam(type = "Long", value = "Dataflow id", example = "0")
          @RequestParam(value = "dataflowId", required = false) Long dataflowId,

          @ApiParam(type = "Long", value = "Provider id", example = "0")
          @RequestParam(value = "providerId", required = false) Long providerId,

          @ApiParam(type = "String", value = "Field id", example = "19D0B971B7E0D2FB66B77F2A8DBA4964")
          @PathVariable("fieldId") String idField,

          @ApiParam(value = "file")
          @RequestParam("file") MultipartFile file,

          @ApiParam(type = "String", value = "Table schema name", example = "table")
          @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,

          @ApiParam(type = "String", value = "Field name", example = "table")
          @RequestParam(value = "fieldName", required = false) String fieldName,

          @ApiParam(type = "String", value = "Record id", example = "SDHFKSD792812")
          @RequestParam(value = "recordId", required = false) String recordId,

          @ApiParam(type = "String", value = "Previous File Name", example = "file.txt")
          @RequestParam(value = "previousFileName", required = false) String previousFileName,

          @ApiParam(type = "String", value = "Preparation code", example = "dataset1-prepset1")
          @RequestParam(value = "preparationCode", required = false) String preparationCode) {

    try {
      LOG.info("Method updateAttachment was called for dataflowId {} datasetId {} preparationCode {} and fieldId {}", dataflowId, datasetId, preparationCode, idField);

      if (providerId == null) {
        final DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
        providerId = dataset.getDataProviderId();
      }

      // Remove comma "," character to avoid error with special characters
      String fileName = file.getOriginalFilename();
      fileName = StringUtils.isNotBlank(fileName) ? fileName.replace(",", "") : "";

      if (!UtilityClass.containsOnlyLatinCharacters(fileName)) {
        LOG.info("Update attachment filename for dataflowId {} datasetId {} preparationCode {} and fieldId {}. File is denied because filename contains non-Latin letters: {}",
                dataflowId, datasetId, preparationCode, idField, fileName);

        final EventType eventType = EventType.IMPORT_FILENAME_CONTAINS_NON_LATIN_CHARACTERS_ERROR_EVENT;
        NotificationVO notificationVO = new NotificationVO();
        notificationVO.setDataflowId(dataflowId);
        notificationVO.setDatasetId(datasetId);
        notificationVO.setPreparationCode(preparationCode);
        notificationVO.setUser(SecurityContextHolder.getContext().getAuthentication().getName());
        notificationVO.setFileName(fileName);
        notificationVO.setNonLatinCharacters(UtilityClass.extractNonLatinCharacters(fileName));
        kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);

        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.FILENAME_CONTAINS_NON_LATIN_CHARACTERS);
      }

      LOG.info("Updating attachment for dataflowId {} and datasetId {} preparationCode {}", dataflowId, datasetId, preparationCode);
      final Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if (Boolean.TRUE.equals(isBigDataflow)) {
        //check if table is read only
        final String fieldSchemaId = datasetSchemaService.getFieldSchemaIdByDatasetIdTableNameAndFieldName(datasetId, tableSchemaName, fieldName);
        if (StringUtils.isNotBlank(fieldSchemaId)) {
          if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId, fieldSchemaId, EntityTypeEnum.FIELD)) {
            LOG.error("Error updating an attachment in the datasetId {} preparationCode {}. In table {} field {} is read only",
                    datasetId, preparationCode, tableSchemaName, fieldName);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
          }
        }

        //validate attachment
        if (!validateAttachment(datasetId, preparationCode, idField, fileName, file.getSize(), tableSchemaName, fieldName, true)
                || fileName.isEmpty()) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.FILE_FORMAT);
        }

        //upload attachment
        bigDataDatasetService.updateAttachmentDL(datasetId, preparationCode, dataflowId, providerId, tableSchemaName, fieldName, file, recordId, previousFileName);
      }
      else {
        // Not allow insert attachment if the table is marked as read only. This not applies to design datasets
        if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId,
                datasetService.findFieldSchemaIdById(datasetId, idField), EntityTypeEnum.FIELD)) {
          LOG.error("Error updating an attachment in the datasetId {}. The table is read only",
                  datasetId);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
        }
        if (!validateAttachment(datasetId, null, idField, fileName, file.getSize(), tableSchemaName, fieldName, false)
                || fileName.equals("")) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.FILE_FORMAT);
        }
        InputStream is = file.getInputStream();
        datasetService.updateAttachment(datasetId, idField, fileName, is);
      }

      LOG.info("Successfully updated attachment for dataflowId {} and datasetId {} preparationCode {}", dataflowId, datasetId, preparationCode);
    }
    catch (EEAException | IOException e) {
      LOG.error("Error updating attachment from the dataflowId {} and datasetId {} preparationCode {}, with message: {}",
              dataflowId, datasetId, preparationCode, e.getMessage());
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
              EEAErrorMessage.UPDATING_ATTACHMENT_IN_A_DATAFLOW);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error retrieving attachment for dataflowId {} datasetId {} preparationCode {} fieldId {} and providerId {} Message: {}",
              dataflowId, datasetId, preparationCode, idField, providerId, e.getMessage());
      throw e;
    }
  }


  /**
   * Update attachment.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param idField the id field
   * @param file the file
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param recordId the recordId
   * @param previousFileName the previousFileName
   */
  @Override
  @HystrixCommand
  @PutMapping("/{datasetId}/field/{fieldId}/attachment")
  @ApiOperation(value = "Update attachment by field id", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully getted"),
          @ApiResponse(code = 500, message = "Error updating attachment"),
          @ApiResponse(code = 400, message = "Table is read only or file format is invalid ")})
  public void updateAttachmentLegacy(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Field id",
                  example = "19D0B971B7E0D2FB66B77F2A8DBA4964") @PathVariable("fieldId") String idField,
          @ApiParam(value = "file") @RequestParam("file") MultipartFile file,
          @ApiParam(type = "String", value = "Table schema name", example = "table") @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
          @ApiParam(type = "String", value = "Field name", example = "table") @RequestParam(value = "fieldName", required = false) String fieldName,
          @ApiParam(type = "String", value = "Record id", example = "SDHFKSD792812") @RequestParam(value = "recordId", required = false) String recordId,
          @ApiParam(type = "String", value = "Previous File Name", example = "file.txt") @RequestParam(value = "previousFileName", required = false) String previousFileName) {
    this.updateAttachment(datasetId, dataflowId, providerId, idField, file, tableSchemaName, fieldName, recordId, previousFileName, null);
  }

  /**
   * Delete attachment.
   *
   * @param datasetId the dataset id
   * @param idField the field id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param fileName the file name
   * @param recordId the recordId
   */
  @Override
  @HystrixCommand
  @ApiOperation(value = "Delete attachment by field id",
          notes = "Allowed roles: \n\n Reporting dataset: LEAD REPORTER, REPORTER WRITE, NATIONAL COORDINATOR \n\n Data collection: CUSTODIAN, STEWARD, OBSERVER\n\n Test dataset: CUSTODIAN, STEWARD ,OBSERVER, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @DeleteMapping("/v1/{datasetId}/field/{fieldId}/attachment")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 404, message = "Error deleting attachment from dataset"),
          @ApiResponse(code = 400, message = "Table is read only")})
  public void deleteAttachment(
          @ApiParam(type = "Long", value = "Dataset id", example = "0")
          @PathVariable("datasetId") Long datasetId,

          @ApiParam(type = "Long", value = "Dataflow id", example = "0")
          @RequestParam(value = "dataflowId", required = false) Long dataflowId,

          @ApiParam(type = "Long", value = "Provider id", example = "0")
          @RequestParam(value = "providerId", required = false) Long providerId,

          @ApiParam(type = "String", value = "Field id", example = "19D0B971B7E0D2FB66B77F2A8DBA4964")
          @PathVariable("fieldId") String idField,

          @ApiParam(type = "String", value = "Table schema name", example = "table")
          @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,

          @ApiParam(type = "String", value = "Field name", example = "table")
          @RequestParam(value = "fieldName", required = false) String fieldName,

          @ApiParam(type = "String", value = "File name", example = "file")
          @RequestParam(value = "fileName", required = false) String fileName,

          @ApiParam(type = "String", value = "Record id", example = "SDHFKSD792812")
          @RequestParam(value = "recordId", required = false) String recordId,

          @ApiParam(type = "String", value = "Preparation code", example = "dataset1-prepset1")
          @RequestParam(value = "preparationCode", required = false) String preparationCode) {

    try {
      LOG.info("Deleting attachment for dataflowId {}, datasetId {} preparationCode {} and fieldId {}", dataflowId, datasetId, preparationCode, idField);
      if (providerId == null) {
        final DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
        providerId = dataset.getDataProviderId();
      }
      final Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);
      if (Boolean.TRUE.equals(isBigDataflow)) {
        //check if table is read only
        final String fieldSchemaId = datasetSchemaService.getFieldSchemaIdByDatasetIdTableNameAndFieldName(datasetId, tableSchemaName, fieldName);
        if (StringUtils.isNotBlank(fieldSchemaId)) {
          if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId, fieldSchemaId, EntityTypeEnum.FIELD)) {
            LOG.error("Error deleting an attachment in the datasetId {} preparationCode {}. In table {} field {} is read only",
                    datasetId, preparationCode, tableSchemaName, fieldName);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
          }
        }
        bigDataDatasetService.deleteAttachmentDL(datasetId, preparationCode, dataflowId, providerId, tableSchemaName, fieldName, fileName, recordId);
      }
      else {
        if (datasetService.checkIfDatasetLockedOrReadOnly(datasetId,
                datasetService.findFieldSchemaIdById(datasetId, idField), EntityTypeEnum.FIELD)) {
          LOG.error("Error deleting an attachment in the datasetId {}. The table is read only",
                  datasetId);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.TABLE_READ_ONLY);
        }
        datasetService.deleteAttachment(datasetId, idField);
      }
      LOG.info("Successfully deleted attachment for dataflowId {}, datasetId {} preparationCode {} and fieldId {}", dataflowId, datasetId, preparationCode, idField);
    }
    catch (EEAException e) {
      LOG.error("Error deleting attachment from dataflowId {}, datasetId {} preparationCode {} and fieldId {}, with message: {}",
              dataflowId, datasetId, preparationCode, idField, e.getMessage(), e);
      throw new ResponseStatusException(HttpStatus.NOT_FOUND,
              EEAErrorMessage.DELETING_ATTACHMENT_IN_A_DATAFLOW);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error deleting attachment for dataflowId {} datasetId {} preparationCode {} fieldId {} and providerId {} Message: {}",
              dataflowId, datasetId, preparationCode, idField, providerId, e.getMessage());
      throw e;
    }
  }


  /**
   * Delete attachment legacy.
   *
   * @param datasetId the dataset id
   * @param idField the field id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param fileName the file name
   * @param recordId the recordId
   */
  @Override
  @HystrixCommand
  @ApiOperation(value = "Delete attachment by field id", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @DeleteMapping("/{datasetId}/field/{fieldId}/attachment")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully deleted"),
          @ApiResponse(code = 404, message = "Error deleting attachment from dataset"),
          @ApiResponse(code = 400, message = "Table is read only")})
  public void deleteAttachmentLegacy(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Field id",
                  example = "19D0B971B7E0D2FB66B77F2A8DBA4964") @PathVariable("fieldId") String idField,
          @ApiParam(type = "String", value = "Table schema name", example = "table") @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
          @ApiParam(type = "String", value = "Field name", example = "table") @RequestParam(value = "fieldName", required = false) String fieldName,
          @ApiParam(type = "String", value = "File name", example = "file") @RequestParam(value = "fileName", required = false) String fileName,
          @ApiParam(type = "String", value = "Record id", example = "SDHFKSD792812") @RequestParam(value = "recordId", required = false) String recordId) {
    this.deleteAttachment(datasetId, dataflowId, providerId, idField, tableSchemaName, fieldName, fileName, recordId, null);
  }

  /**
   * Gets the referenced dataset id.
   *
   * @param datasetIdOrigin the dataset id origin
   * @param idFieldSchema the id field schema
   * @return the referenced dataset id
   */
  @Override
  @GetMapping("/private/getReferencedDatasetId")
  @ApiOperation(value = "Get referenced by dataset id", hidden = true)
  public Long getReferencedDatasetId(
          @ApiParam(type = "Long", value = "Dataset Id origin",
                  example = "0") @PathVariable("dataflowId") @RequestParam("id") Long datasetIdOrigin,
          @ApiParam(type = "String", value = "Field Schema Id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam("idFieldSchema") String idFieldSchema) {
    return datasetService.getReferencedDatasetId(datasetIdOrigin, idFieldSchema);
  }

  /**
   * Gets the dataset type.
   *
   * @param datasetId the dataset id
   * @return the dataset type
   */
  @Override
  @GetMapping("/private/datasetType/{datasetId}")
  @ApiOperation(value = "Get Dataset Type by dataset Id", hidden = true)
  public DatasetTypeEnum getDatasetType(@ApiParam(type = "Long", value = "Dataset Id",
          example = "0") @PathVariable("datasetId") Long datasetId) {
    return datasetMetabaseService.getDatasetType(datasetId);
  }



  /**
   * Delete data before replacing.
   *
   * @param datasetId the dataset id
   * @param integrationId the integration id
   * @param operation the operation
   */
  @Override
  @DeleteMapping("/private/{id}/deleteForReplacing")
  @ApiOperation(value = "delete data before replacing", hidden = true)
  public void deleteDataBeforeReplacing(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @PathVariable("id") Long datasetId,
          @ApiParam(type = "Long", value = "Integration Id",
                  example = "0") @RequestParam("integrationId") Long integrationId,
          @ApiParam(
                  value = "Operation Object") @RequestParam("operation") IntegrationOperationTypeEnum operation) {
    // When deleting the data finishes, we send a kafka event to make the FME call to import data
    ThreadPropertiesManager.setVariable("user",
            SecurityContextHolder.getContext().getAuthentication().getName());
    try {
      LOG.info("Deleting data before replacing for datasetId {} and integrationId {}", datasetId, integrationId);
      deleteHelper.executeDeleteImportDataAsyncBeforeReplacing(datasetId, integrationId, operation);
      LOG.info("Successfully deleting data before replacing for datasetId {} and integrationId {}", datasetId, integrationId);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error deleting data before replacing for datasetId {} and integrationId {} Message: {}", datasetId, integrationId, e.getMessage());
      throw e;
    }
  }


  /**
   * Export public file.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider I
   * @param fileName the file name
   * @return the http entity
   */
  @Override
  @ApiOperation(value = "export public file", hidden = true)
  @GetMapping("/exportPublicFile/dataflow/{dataflowId}/dataProvider/{dataProviderId}")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported file"),
          @ApiResponse(code = 404, message = "File doesn't exist")})
  public ResponseEntity<InputStreamResource> exportPublicFile(
          @ApiParam(type = "Long", value = "Dataflow Id", example = "0") @PathVariable Long dataflowId,
          @ApiParam(type = "Long", value = "provider Id",
                  example = "0") @PathVariable Long dataProviderId,
          @ApiParam(type = "String", value = "File Name",
                  example = "value") @RequestParam String fileName) {

    try {
      LOG.info("Exporting public file {} for dataflowId {}", fileName, dataflowId);
      File zipContent = datasetService.exportPublicFile(dataflowId, dataProviderId, fileName);
      LOG.info("Successfully exported public file {} for dataflowId {}", fileName, dataflowId);
      return createResponseEntity(fileName, zipContent);
    } catch (IOException | EEAException e) {
      LOG.error("File doesn't exist in the route {} for dataflowId {} ", fileName, dataflowId);
      return new ResponseEntity<>(HttpStatus.NOT_FOUND);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting public file {} for dataflowId {} and dataProviderId {} Message: {}", fileName, dataflowId, dataProviderId, e.getMessage());
      throw e;
    }
  }


  /**
   * Export reference dataset file.
   *
   * @param dataflowId the dataflow id
   * @param fileName the file name
   * @return the response entity
   */
  @Override
  @ApiOperation(value = "export reference public file", hidden = true)
  @GetMapping("/exportPublicFile/dataflow/{dataflowId}")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported file"),
          @ApiResponse(code = 404, message = "File doesn't exist")})
  public ResponseEntity<InputStreamResource> exportReferenceDatasetFile(
          @ApiParam(type = "Long", value = "Dataflow Id", example = "0") @PathVariable Long dataflowId,
          @ApiParam(type = "String", value = "File name",
                  example = "filename") @RequestParam String fileName) {

    try {
      LOG.info("Exporting reference public file {} for dataflowId {}", fileName, dataflowId);
      File zipContent = datasetService.exportPublicFile(dataflowId, null, fileName);
      LOG.info("Successfully exported reference public file {} for dataflowId {}", fileName, dataflowId);
      return createResponseEntity(fileName, zipContent);
    } catch (IOException | EEAException e) {
      LOG.error("File doesn't exist in the route {} for dataflowId {} ", fileName, dataflowId);
      return new ResponseEntity<>(HttpStatus.NOT_FOUND);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting public file {} for dataflowId {}  Message: {}", fileName, dataflowId, e.getMessage());
      throw e;
    }
  }


  /**
   * Check any schema available in public.
   *
   * @param dataflowId the dataflow id
   * @return true, if successful
   */
  @Override
  @ApiOperation(value = "Check if any schema is public", hidden = true)
  @GetMapping("/private/checkAnySchemaAvailableInPublic")
  public boolean checkAnySchemaAvailableInPublic(@ApiParam(type = "Long", value = "Dataflow Id",
          example = "0") @RequestParam("dataflowId") Long dataflowId) {
    return datasetService.checkAnySchemaAvailableInPublic(dataflowId);
  }


  /**
   * Export dataset file.
   *
   * @param datasetId the dataset id
   * @param mimeType the mime type
   */
  @Override
  @HystrixCommand
  @GetMapping(value = "/{datasetId}/exportDatasetFile")
  @ApiOperation(value = "Export dataset file", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','DATACOLLECTION_CUSTODIAN','DATACOLLECTION_STEWARD','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  public void exportDatasetFile(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "String", value = "mime type (extension file)",
                  example = "csv") @RequestParam("mimeType") String mimeType) {
    LOG.info("Exporting dataset data for datasetId {}, with type {}", datasetId, mimeType);
    Long dataflowId = datasetService.getDataFlowIdById(datasetId);
    UserNotificationContentVO userNotificationContentVO = new UserNotificationContentVO();
    userNotificationContentVO.setDataflowId(dataflowId);
    userNotificationContentVO.setDatasetId(datasetId);
    notificationControllerZuul.createUserNotificationPrivate("EXPORT_DATASET_DATA",
            userNotificationContentVO);

    try {
      String[] parts = mimeType.trim().toLowerCase().split(" ");

      if (Arrays.asList(parts).contains(CSV.getValue())) {
        // Use streaming version for csv and zip csv
        fileTreatmentHelper.exportDatasetFileByStreaming(datasetId, mimeType);
      } else {
        // xlsx, validations
         fileTreatmentHelper.exportDatasetFile(datasetId, mimeType);
      }

      LOG.info("Successfully exported dataset data from datasetId {}, with type {}", datasetId, mimeType);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting dataset file for datasetId {} Message: {}", datasetId, e.getMessage());
      throw e;
    }
  }


  /**
   * Export dataset file DL.
   *
   * @param datasetId the dataset id
   * @param mimeType the mime type
   */
  @Override
  @HystrixCommand
  @GetMapping(value = "/{datasetId}/exportDatasetFileDL")
  @ApiOperation(value = "Export dataset file", hidden = true)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','DATACOLLECTION_CUSTODIAN','DATACOLLECTION_STEWARD','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  public void exportDatasetFileDL(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0") @PathVariable("datasetId")
          Long datasetId,
          @ApiParam(type = "String", value = "mime type (extension file)", example = "csv")
          @RequestParam("mimeType") String mimeType,
          @ApiParam(type = "String", value = "Preparation Code",
                  example = "section_a") @RequestParam(value = "code", required = false) String preparationCode) {
    LOG.info("Exporting dataset data for datasetId {}, with type {}", datasetId, mimeType);
    Long dataflowId = datasetService.getDataFlowIdById(datasetId);
    UserNotificationContentVO userNotificationContentVO = new UserNotificationContentVO();
    userNotificationContentVO.setDataflowId(dataflowId);
    userNotificationContentVO.setDatasetId(datasetId);
    notificationControllerZuul.createUserNotificationPrivate("EXPORT_DATASET_DATA",
            userNotificationContentVO);

    try {
      fileTreatmentHelper.exportDatasetFileDL(datasetId, mimeType, preparationCode);
      LOG.info("Successfully exported dataset data from datasetId {}, with type {}", datasetId, mimeType);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error exporting dataset file for datasetId {} Message: {}", datasetId, e.getMessage());
    }
  }

  /**
   * Download file.
   *
   * @param datasetId the dataset id
   * @param fileName the file name
   * @param response the response
   */
  @Override
  @GetMapping(value = "/{datasetId}/downloadFile",
          produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASCHEMA_CUSTODIAN','DATASET_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','DATACOLLECTION_CUSTODIAN','DATACOLLECTION_STEWARD','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Download file", hidden = true)
  public void downloadFile(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0") @PathVariable Long datasetId,
          @ApiParam(type = "String", value = "File name",
                  example = "file.csv") @RequestParam String fileName,
          @ApiParam(value = "response") HttpServletResponse response) {
    try {
      LOG.info("Downloading file generated from export dataset. DatasetId {} Filename {}",
              datasetId, fileName);
      File file = datasetService.downloadExportedFile(datasetId, fileName);
      LOG.info("Successfully downloaded file generated from export dataset. DatasetId {} Filename {}",
              datasetId, fileName);
      response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + fileName);

      OutputStream out = response.getOutputStream();
      try (FileInputStream in = new FileInputStream(file)) {
        // copy from in to out
        IOUtils.copyLarge(in, out);
        out.close();
        in.close();
        // delete the file after downloading it
        FileUtils.forceDelete(file);
      } catch (Exception e) {
        LOG.error("Unexpected error! Error in copying large file {} for datasetId {}. Message: {}", fileName, datasetId, e.getMessage());
        throw e;
      }
    } catch (IOException | EEAException e) {
      LOG.error(
              "Error downloading file generated from export from the datasetId {}. Filename {}. Message: {}",
              datasetId, fileName, e.getMessage());
    } catch (Exception e) {
      LOG.error("Unexpected error! Error downloading file {} for datasetId {} Message: {}", fileName, datasetId, e.getMessage());
      throw e;
    }
  }



  /**
   * Download file DL.
   *
   * @param datasetId the dataset id
   * @param fileName the file name
   * @param response the response
   */
  @Override
  @GetMapping(value = "/{datasetId}/downloadFileDL",
          produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASET_REQUESTER','DATASCHEMA_CUSTODIAN','DATASET_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','DATACOLLECTION_CUSTODIAN','DATACOLLECTION_STEWARD','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Download file", hidden = true)
  public void downloadFileDL(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0") @PathVariable Long datasetId,
          @ApiParam(type = "String", value = "File name", example = "file.csv") @RequestParam
          String fileName, @ApiParam(value = "response") HttpServletResponse response,
          @ApiParam(type = "String", value = "Preparation Code", example = "Austria_a") @RequestParam(
                  value = "code", required = false) String preparationCode) {
    try {
      LOG.info("Downloading file generated from export dataset. DatasetId {} Filename {}",
              datasetId, fileName);
      File file = datasetService.downloadExportedFileDL(datasetId, fileName, preparationCode);
      LOG.info("Successfully downloaded file generated from export dataset. DatasetId {} Filename {}",
              datasetId, fileName);
      response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + fileName);

      OutputStream out = response.getOutputStream();
      try (FileInputStream in = new FileInputStream(file)) {
        // copy from in to out
        IOUtils.copyLarge(in, out);
        out.close();
        in.close();
      } catch (Exception e) {
        LOG.error("Unexpected error! Error in copying large file {} for datasetId {}. Message: {}", fileName, datasetId, e.getMessage(), e);
        throw e;
      }
    } catch (IOException | EEAException e) {
      LOG.error(
              "Error downloading file generated from export from the datasetId {}. Filename {}. Message: {}",
              datasetId, fileName, e.getMessage(), e);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error downloading file {} for datasetId {} Message: {}", fileName, datasetId, e.getMessage(), e);
      throw e;
    }
  }

  /**
   * Update check view.
   *
   * @param datasetId the dataset id
   * @param updated the updated
   */
  @Override
  @PutMapping("/private/viewUpdated/{datasetId}")
  @ApiOperation(value = "Mark the view as updated or not", hidden = true)
  public void updateCheckView(
          @ApiParam(type = "Long", value = "Dataset Id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Boolean", value = "Updated",
                  example = "true/false") @RequestParam Boolean updated) {
    LOG.info("Updating check view for datasetId {}. Value is {}", datasetId, updated);
    datasetService.updateCheckView(datasetId, updated);
    LOG.info("Successfully updated check view for datasetId {}. Value is {}", datasetId, updated);
  }

  /**
   * Gets the check view.
   *
   * @param datasetId the dataset id
   * @return the check view
   */
  @Override
  @GetMapping("/{datasetId}/viewUpdated")
  @PreAuthorize("isAuthenticated()")
  @ApiOperation(value = "Mark the view as updated or not", hidden = true)
  public Boolean getCheckView(@ApiParam(type = "Long", value = "Dataset Id",
          example = "0") @PathVariable("datasetId") Long datasetId) {
    return datasetService.getCheckView(datasetId);
  }

  /**
   * Delete temp etl export.
   *
   * @param datasetId the dataset id
   */
  @Override
  @DeleteMapping("/private/deleteTempEtlExport/{datasetId}")
  @ApiOperation(value = "Empty the temporary etlExport table from the dataset schema DB",
          hidden = true)
  public void deleteTempEtlExport(@PathVariable("datasetId") Long datasetId) {
    try {
      LOG.info("Deleting everything from temp_etlexport table for datasetId {}", datasetId);
      datasetService.deleteTempEtlExport(datasetId);
      LOG.info("Successfully deleted everything from temp_etlexport table for datasetId {}", datasetId);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error deleting tempEtlExport table for datasetId {} Message: {}", datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Test import process.
   *
   * @param datasetId the dataset id
   */
  @HystrixCommand
  @GetMapping(value = "/checkImportProcess/{datasetId}", produces = MediaType.APPLICATION_JSON_VALUE)
  @ApiOperation(value = "Test import file to dataset data (Large files)", notes = "Allowed roles: \n\n Reporting dataset: LEAD REPORTER, REPORTER WRITE, NATIONAL COORDINATOR \n\n Data collection: CUSTODIAN, STEWARD\n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
  @PreAuthorize("isAuthenticated()")
  @ApiResponses(value = {
          @ApiResponse(code = 200, message = "There is no import process in progress"),
          @ApiResponse(code = 400, message = "Error testing import process"),
          @ApiResponse(code = 500, message = "Error testing import process")})
  public ResponseEntity<CheckLockVO> checkImportProcess(
          @ApiParam(type = "Long", value = "Dataset id", example = "0")
          @LockCriteria(name = "datasetId") @PathVariable("datasetId") Long datasetId) {

    LOG.info("Method testImportProcess called for dataset id: {}", datasetId);
    CheckLockVO checkLockVO = new CheckLockVO();

    try {
      Map<String, Object> importData = new HashMap<>();

      // Check if the IMPORT_FILE_DATA process is running and locked
      importData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_FILE_DATA.getValue());
      importData.put(LiteralConstants.DATASETID, datasetId);
      LockVO importDataCriteria = lockService.findByCriteria(importData);

      //Clear map
      importData.clear();

      // Check if the IMPORT_BIG_FILE_DATA process is running and locked
      importData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
      importData.put(LiteralConstants.DATASETID, datasetId);
      LockVO importBigDataCriteria = lockService.findByCriteria(importData);

      if (importDataCriteria == null && importBigDataCriteria == null) {
        checkLockVO.setImportInProgress(Boolean.FALSE);
        checkLockVO.setMessage(LiteralConstants.NO_IMPORT_IN_PROGRESS);
      } else {
        checkLockVO.setImportInProgress(Boolean.TRUE);
        checkLockVO.setMessage(LiteralConstants.IMPORT_LOCKED);
      }

      LOG.info("Method testImportProcess result for dateset id: {}, checkLockVO: {}", datasetId, checkLockVO);
    } catch (Exception e) {
      LOG.error("Error while executing method testImportProcess for dataset id: {} with exception: {}", datasetId, e);
      return new ResponseEntity<>(HttpStatus.NOT_FOUND);
    }

    return new ResponseEntity<>(checkLockVO, HttpStatus.OK);
  }


  /**
   * Check all locks with criteria
   *
   * @param datasetId
   * @param dataflowId
   * @param dataProviderId
   * @return ResponseEntity<List<LockVO>>
   */
  @PostMapping(value = "/checkLocks", produces = MediaType.APPLICATION_JSON_VALUE)
  @ApiOperation(value = "Get Locks for input data", hidden = true)
  public ResponseEntity<List<LockVO>> checkLocks(
          @ApiParam(type = "Long", value = "Dataset id", example = "0" )@RequestParam("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @RequestParam("dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @RequestParam("dataProviderId") Long dataProviderId) {

    LOG.info("Method checkLocks called for datasetId: {}, dataflowId: {}, dataProviderId: {}", datasetId, dataflowId, dataProviderId);

    List<LockVO> results = new ArrayList<>();
    try {

      List<LockVO> locks = lockService.findAll();

      //Get locks by dataset id
      if (datasetId != null) {
        results.addAll(lockService.findAllByCriteria(locks, datasetId));
      }

      //Get locks by dataflow id and then parse these results by data provider id
      if (dataflowId != null) {
        List<LockVO> dataflowLocks = lockService.findAllByCriteria(locks, dataflowId);
        if (dataProviderId != null) {
          results.addAll(lockService.findAllByCriteria(dataflowLocks, dataProviderId));
        } else {
          results.addAll(dataflowLocks);
        }
      }

      LOG.info("Method checkLocks results: {},", results);
    } catch (Exception e) {
      LOG.error("Error while executing method checkLocks for datasetId: {}, dataflowId: {}, dataProviderId: {}", datasetId, dataflowId, dataProviderId, e);
      return new ResponseEntity<>(HttpStatus.NOT_FOUND);
    }

    return new ResponseEntity<>(results, HttpStatus.OK);
  }


  /**
   * Gets dataset Data to be truncated
   *
   * @param datasetId
   * @param dataProviderId
   * @return
   */
  @PostMapping("/private/getDatasetData")
  @ApiOperation(value = "Get dataset data to be truncated", hidden = true)
  public TruncateDataset getDatasetData(
          @RequestParam(value = "datasetId") Long datasetId,
          @RequestParam(value = "dataProviderId") Long dataProviderId) {
    LOG.info("Method getDatasetData called for datasetId: {} and dataProviderId {}", datasetId, dataProviderId);
    if (datasetId == null || dataProviderId == null) {
      return null;
    }

    TruncateDataset datasetDataToBeDeleted = new TruncateDataset();
    try {
      datasetDataToBeDeleted = datasetService.getDatasetDataToBeDeleted(datasetId, dataProviderId);
    } catch (Exception e) {
      LOG.error("Error while executing method getDatasetData for datasetId: {}, dataProviderId: {}", datasetId, dataProviderId, e);
    }

    LOG.info("Method getDatasetData returns truncateDataset: {}", datasetDataToBeDeleted);
    return datasetDataToBeDeleted;
  }

  @PostMapping("/v2/getDatasetData")
  @PreAuthorize("hasAnyRole('ADMIN')")
  @ApiOperation(value = "Get dataset data to be truncated", hidden = true)
  public TruncateDataset getDatasetDataV2(
          @RequestParam(value = "datasetId") Long datasetId,
          @RequestParam(value = "dataProviderId") Long dataProviderId) {
    LOG.info("Method getDatasetData called for datasetId: {} and dataProviderId {}", datasetId, dataProviderId);
    if (datasetId == null || dataProviderId == null) {
      return null;
    }

    TruncateDataset datasetDataToBeDeleted = new TruncateDataset();
    try {
      datasetDataToBeDeleted = datasetService.getDatasetDataToBeDeleted(datasetId, dataProviderId);
    } catch (Exception e) {
      LOG.error("Error while executing method getDatasetData for datasetId: {}, dataProviderId: {}", datasetId, dataProviderId, e);
    }

    LOG.info("Method getDatasetData returns truncateDataset: {}", datasetDataToBeDeleted);
    return datasetDataToBeDeleted;
  }

  @DeleteMapping("/private/truncateDataset")
  @ApiOperation(value = "Truncate dataset by dataset id", hidden = true)
  public Boolean truncateDataset(@RequestParam("datasetId") Long datasetId) {
    LOG.info("Method truncateDataset called for datasetId: {}", datasetId);
    if (datasetId == null) {
      return null;
    }
    return datasetService.truncateDataset(datasetId);
  }

  @DeleteMapping("/v2/truncateDataset")
  @PreAuthorize("hasAnyRole('ADMIN')")
  @ApiOperation(value = "Truncate dataset by dataset id", hidden = true)
  public Boolean truncateDatasetV2(@RequestParam("datasetId") Long datasetId) {
    LOG.info("Method truncateDataset called for datasetId: {}", datasetId);
    if (datasetId == null) {
      return null;
    }
    return datasetService.truncateDataset(datasetId);
  }

  /**
   * Creates the response entity.
   *
   * @param fileName the file name
   * @param content the content
   * @return the response entity
   * @throws IOException Signals that an I/O exception has occurred.
   */
  private ResponseEntity<InputStreamResource> createResponseEntity(String fileName, File content)
          throws IOException {

    InputStreamResource resource = new InputStreamResource(FileUtils.openInputStream(content));
    HttpHeaders header = new HttpHeaders();
    header.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + fileName);
    return ResponseEntity.ok().headers(header).contentLength(content.length())
            .contentType(MediaType.APPLICATION_OCTET_STREAM).body(resource);
  }


  /**
   * Validate attachment.
   *
   * @param datasetId the dataset id
   * @param idField the id field
   * @param originalFilename the original filename
   * @param size the size
   * @return true, if successful
   * @throws EEAException the EEA exception
   */
  private boolean validateAttachment(Long datasetId, String preparationCode, String idField, String originalFilename,
                                     Long size, String tableSchemaName, String fieldName, Boolean isBigDataDataflow) throws EEAException {

    LOG.info("Validating attachment for datasetId {}, preparationCode {} fieldId {} and fileName {}", datasetId, preparationCode, idField, originalFilename);

    Boolean result = true;
    final String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
    if (datasetSchemaId == null) {
      throw new EEAException(EEAErrorMessage.DATASET_SCHEMA_ID_NOT_FOUND);
    }
    String fieldSchemaId = null;
    if (isBigDataDataflow) {
      fieldSchemaId = datasetSchemaService.getFieldSchemaIdByDatasetIdTableNameAndFieldName(datasetId, tableSchemaName, fieldName);
    }
    else {
      final FieldVO fieldVO = datasetService.getFieldById(datasetId, idField);
      fieldSchemaId = fieldVO.getIdFieldSchema();
    }

    final FieldSchemaVO fieldSchema =
            datasetSchemaService.getFieldSchema(datasetSchemaId, fieldSchemaId);
    if (fieldSchema == null || fieldSchema.getId() == null) {
      throw new EEAException(EEAErrorMessage.FIELD_SCHEMA_ID_NOT_FOUND);
    }
    // Validate property maxSize of the file. If the size is 0, it's ok, continue
    if (fieldSchema.getMaxSize() != null && fieldSchema.getMaxSize() != 0
            && fieldSchema.getMaxSize() * 1048576 < size) {
      result = false;
    }
    // Validate property extensions of the file. If no extensions provided, it's ok, continue
    if (fieldSchema.getValidExtensions() != null) {
      final List<String> extensions = Arrays.asList(fieldSchema.getValidExtensions());
      if (!extensions.isEmpty()
              && !extensions.contains(datasetService.getExtension(originalFilename))) {
        result = false;
      }
    }
    LOG.info("Successfully validated attachment for datasetId {}, preparationCode {} fieldId {} and fileName {} Result: {}", datasetId, preparationCode, idField, originalFilename, result);
    return result;
  }

  /**
   * Deletes the locks related to import
   * @param datasetId
   * @return
   */
  @Override
  @DeleteMapping(value = "/deleteLocksToImportProcess/{datasetId}")
  @PreAuthorize("isAuthenticated()")
  @ApiOperation(value = "Deletes the locks related to import", hidden = true)
  public void deleteLocksToImportProcess(@ApiParam(value = "Dataset id from which locks should be removed",
          example = "15") @PathVariable("datasetId") Long datasetId) {
    try {
      datasetService.deleteLocksToImportProcess(datasetId);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error deleting locks related to import process for datasetId {} Message: {}",  datasetId, e.getMessage());
      throw e;
    }
  }

  /**
   * Deletes the locks related to delete
   * @param datasetId
   * @return
   */
  @Override
  @DeleteMapping(value = "/private/deleteLocksToDeleteProcess/{datasetId}")
  public void deleteLocksToDeleteProcess(
          @PathVariable("datasetId") Long datasetId,
          @RequestParam(value="tableSchemaId", required = false) String tableSchemaId,
          @RequestParam(value="preparationCode", required = false) String preparationCode
    ){
    try {
      if(StringUtils.isNotBlank(tableSchemaId)){
        Map<String, Object> deleteImportTable = new HashMap<>();
        deleteImportTable.put(LiteralConstants.SIGNATURE, LockSignature.DELETE_IMPORT_TABLE.getValue());
        deleteImportTable.put(LiteralConstants.DATASETID, datasetId);
        deleteImportTable.put(LiteralConstants.TABLESCHEMAID, tableSchemaId);
        deleteImportTable.put(LiteralConstants.PREPARATION_CODE, preparationCode);
        lockService.removeLockByCriteria(deleteImportTable);
      }
      else{
        Map<String, Object> deleteDatasetValues = new HashMap<>();
        deleteDatasetValues.put(LiteralConstants.SIGNATURE,
                LockSignature.DELETE_DATASET_VALUES.getValue());
        deleteDatasetValues.put(LiteralConstants.DATASETID, datasetId);
        deleteDatasetValues.put(LiteralConstants.PREPARATION_CODE, preparationCode);
        lockService.removeLockByCriteria(deleteDatasetValues);
      }
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error deleting locks related to delete process for datasetId {} Message: {}",  datasetId, e.getMessage());
      throw e;
    }
  }


  /**
   * Finds tasks by processId and status
   * @param processId
   * @param status
   * @return
   */
  @Override
  @GetMapping("/private/findTasksByProcessIdAndStatusIn/{processId}")
  public List<TaskVO> findTasksByProcessIdAndStatusIn(@PathVariable("processId") String processId, @RequestParam("status") List<ProcessStatusEnum> status) {
    try {
      return datasetService.findTasksByProcessIdAndStatusIn(processId, status);
    } catch (Exception e) {
      LOG.error("Error while finding tasks for processId {}, error is {}", processId, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates public files
   *
   * @param dataflowId the dataset id
   * @param providerId the provider id
   */
  @Override
  @PreAuthorize("hasAnyRole('ADMIN')")
  @PostMapping("/createPublicFiles")
  public void createPublicFiles(@RequestParam(value = "dataflowId", required=true) Long dataflowId, @RequestParam(value = "providerId", required=false) Long providerId
          , @RequestParam(value = "createReferenceDataset", required=false) Boolean createReferenceDataset){
    DataFlowVO dataflowVO = dataFlowControllerZuul.getMetabaseById(dataflowId);
    if (dataflowVO.isShowPublicInfo()) {
      try {
        if(providerId!=null) {
          fileTreatmentHelper.savePublicFiles(dataflowId, providerId);
        }

        if (Boolean.TRUE.equals(createReferenceDataset)) {
          List<ReferenceDatasetVO> referenceDatasets = referenceDatasetServiceImpl.getReferenceDatasetByDataflowId(dataflowId);

          for (ReferenceDatasetVO referenceDataset : referenceDatasets) {
            DataSetSchemaVO schema = datasetSchemaService.getDataSchemaById(referenceDataset.getDatasetSchema());

            if (schema != null && schema.getReferenceDataset() != null
                    && Boolean.TRUE.equals(schema.getReferenceDataset())) {


              fileTreatmentHelper.createReferenceDatasetPublicFiles(referenceDataset.getId(), dataflowVO);

            }
          }
        }
        LOG.info("Successfully created public files for for dataflow {} with dataprovider {}", dataflowId, providerId);
      } catch (Exception e) {
        LOG.error("Unexpected error! Error creating folder for dataflow {} with dataprovider {}", dataflowId, providerId, e);
      }
    }
    else{
      LOG.info("Could not create public files because show public info is false for dataflow with id {}", dataflowId);
    }
  }

  @ExceptionHandler(Exception.class)
  public void handleGenericException(Exception exception, WebRequest webRequest) throws Exception {
    HttpServletRequest request = ((ServletWebRequest) webRequest).getRequest();
    String requestUri = request.getRequestURI();
    LOG.error("For request {} ", requestUri);
    request.getParameterMap().forEach((k, v) -> LOG.error("parameter:{}={}", k, v));
    if (requestUri.contains("importFileData")) {
      try {
        DefaultMultipartHttpServletRequest multipartRequest = (DefaultMultipartHttpServletRequest) ((ServletWebRequest) webRequest).getRequest();
        multipartRequest.getMultiFileMap().forEach((k, v) -> LOG.error("multipart parameter:{}={}", k, v.get(0).getOriginalFilename()));
      } catch (Exception e1) {
        LOG.error("Error while extracting multipart parameters: ", e1);
      }
    }
    LOG.error("the following exception occurred: ", exception);
    throw exception;
  }
  @Override
  @GetMapping("/private/etlExport/createFile/{datasetId}")
  @HystrixCommand(commandProperties = {@HystrixProperty(
          name = "execution.isolation.thread.timeoutInMilliseconds", value = "7200000")})
  @ApiOperation(value = "Export data by dataset id",
          notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
  @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
          @ApiResponse(code = 500, message = "Error exporting data"),
          @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
  public void createFileForEtlExport(
          @ApiParam(type = "Long", value = "Dataset id",
                  example = "0") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id",
                  example = "0") @RequestParam("dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id",
                  example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id",
                  example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                  required = false) String tableSchemaId,
          @ApiParam(type = "Integer", value = "Limit", example = "0") @RequestParam(value = "limit", required = false) Integer limit,
          @ApiParam(type = "Integer", value = "Offset", example = "0") @RequestParam(value = "offset", required = false,
                  defaultValue = "0") Integer offset,
          @ApiParam(type = "String", value = "Filter value", example = "value") @RequestParam(
                  value = "filterValue", required = false) String filterValue,
          @ApiParam(type = "String", value = "Filter column name", example = "column") @RequestParam(
                  value = "columnName", required = false) String columnName,
          @ApiParam(type = "String", value = "Data provider codes", example = "BE,DK") @RequestParam(
                  value = "dataProviderCodes", required = false) String dataProviderCodes,
          @ApiParam(type = "Boolean", value = "Csv will be exported", example = "true") @RequestParam(
                  value = EXPORT_CSV, required = false) Boolean exportCsv,
          @ApiParam(type = "Boolean", value = "Parquet will be exported", example = "true") @RequestParam(
              value = EXPORT_PARQUET, required = false) Boolean exportParquet,
          @ApiParam(type = "Boolean", value = "Attachments are included", example = "true") @RequestParam(
                  value = "includeAttachments", required = false) Boolean includeAttachments,
          @ApiParam(type = "Long", value = "Job id", example = "1") @RequestParam(
                  name = "jobId", required = false) Long jobId,
          @ApiParam(type = "String", value = "Preparation Code", example = "Austria_a") @RequestParam(
                  value = "code", required = false) String preparationCode) throws Exception {

    JobVO jobVO = null;
    if (jobId!=null) {
      jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.IN_PROGRESS);
      jobVO = jobControllerZuul.findJobById(jobId);
    }

    String user = jobVO!=null ? jobVO.getCreatorUsername() : SecurityContextHolder.getContext().getAuthentication().getName();

    if (!dataflowId.equals(datasetService.getDataFlowIdById(datasetId))) {
      String errorMessage =
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId);
      LOG.error(errorMessage);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              String.format(EEAErrorMessage.DATASET_NOT_BELONG_DATAFLOW, datasetId, dataflowId));
    }

    try {
      LOG.info("Creating etlExport File for dataflowId {} and datasetId {} and preparation {}", dataflowId, datasetId, preparationCode);
      DataFlowVO dataFlowVO = dataFlowControllerZuul.getMetabaseById(dataflowId);
      if(dataFlowVO.getBigData() != null && dataFlowVO.getBigData()) {
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        if (StringUtils.isNotBlank(tableSchemaId)) {
          TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
          if (tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                  && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))) {
            LOG.error("Can not import for datasetId {} preparationCode {} because the table is iceberg", datasetId, preparationCode);
            jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_ICEBERG_TABLE_EXISTS, null);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.EXPORTING_FILE_ICEBERG);
          }
        }
        else {
          List<TableSchemaIdNameVO> tableSchemaIdNameVOS = datasetSchemaService.getTableSchemasIds(datasetId);
          for (TableSchemaIdNameVO tableSchemaIdNameVO : tableSchemaIdNameVOS) {
            TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaIdNameVO.getIdTableSchema(), datasetSchemaId);
            if (tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                    && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))
                    ) {
              LOG.error("Can not import zip file for datasetId {} preparationCode {} because a table is iceberg", datasetId, preparationCode);
              jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_ICEBERG_TABLE_EXISTS, null);
              throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.EXPORTING_FILE_ICEBERG);
            }
          }
        }
      }
      else{
        if(BooleanUtils.isTrue(exportCsv)){
          jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_ETL_EXPORT_V4_CITUS, null);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.ERROR_ETL_EXPORTING_FILE_CITUS);
        } else if (BooleanUtils.isTrue(exportParquet)) {
          jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_ETL_EXPORT_V5_CITUS, null);
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.ERROR_ETL_EXPORTING_FILE_CITUS);
        }
      }
      SecurityContext ctx = SecurityContextHolder.getContext();

      Runnable work = () -> {
        try {
          if (BooleanUtils.isTrue(exportCsv)) {
            String processUUID = UUID.randomUUID().toString();
            bigDataDatasetService.etlExportCsv(datasetId, dataflowId, tableSchemaId, jobId, user, processUUID, includeAttachments, dataProviderCodes, preparationCode);
          } else if (BooleanUtils.isTrue(exportParquet)) {
            String processUUID = UUID.randomUUID().toString();
            bigDataDatasetService.etlExportParquet(datasetId, dataflowId, tableSchemaId, jobId, user, processUUID, includeAttachments, dataProviderCodes, preparationCode);
          } else {
            datasetService.createFileForEtlExport(datasetId, tableSchemaId, limit, offset, filterValue, columnName, dataProviderCodes, jobId, dataflowId, user, exportCsv, includeAttachments, preparationCode);
          }
          LOG.info("Successfully called method for creating etlExport file for dataflowId {} and datasetId {}", dataflowId, datasetId);
        } catch (Exception e) {
          LOG.error("Async ETL export failed for datasetId {} jobId {}", datasetId, jobId, e);
          jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
        }
      };

      new Thread(new DelegatingSecurityContextRunnable(work, ctx)).start();

    } catch (Exception e) {
      LOG.error("Unexpected error! Error in createFileForEtlExport for datasetId {} and jobId {} Message: ", datasetId, jobId, e);
      jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
      throw e;
    }
  }


  @Override
  @HystrixCommand
  @PutMapping("/{datasetId}/updateGeometry")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD', 'TESTDATASET_STEWARD')")
  public void updateGeometry(@PathVariable("datasetId") Long datasetId) {
    try {
      updateRecordHelper.executeGeometrypdateProcess(datasetId);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error updating geometry field withfor datasetId {}", datasetId, e);
    }
  }

  @Override
  @HystrixCommand
  @PutMapping("/v2/{datasetId}/updateGeometry")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD', 'TESTDATASET_STEWARD')")
  public void updateGeometryV2(@PathVariable("datasetId") Long datasetId) {
    try {
      LOG.info("Updating geometries v2 for datasetId {} started. This method is asynchronous.", datasetId);
      updateRecordHelper.executeGeometryUpdateProcessV2(datasetId);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error updating geometries v2 for datasetId {}", datasetId, e);
    }
  }

  /**
   * Generate s3 presigned Url for import
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaId the tableSchemaId
   * @param replace the replace
   * @param integrationId the integrationId
   * @param delimiter the delimiter
   * @param etlImport
   *
   */
  @Override
  @GetMapping("/{datasetId}/generateImportPresignedUrl")
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  public JobPresignedUrlInfo generateImportPresignedUrl (
          @ApiParam(type = "Long", value = "Dataset id", example = "0") @LockCriteria(name = "datasetId") @PathVariable("datasetId") Long datasetId,
          @ApiParam(type = "Long", value = "Dataflow id", example = "0") @RequestParam(value = "dataflowId") Long dataflowId,
          @ApiParam(type = "Long", value = "Provider id", example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
          @ApiParam(type = "String", value = "Table schema id", example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
          @ApiParam(type = "boolean", value = "Replace current data", example = "true") @RequestParam(value = "replace", required = false) boolean replace,
          @ApiParam(type = "Long", value = "Integration id", example = "0") @RequestParam(value = "integrationId", required = false) Long integrationId,
          @ApiParam(type = "String", value = "File delimiter", example = ",") @RequestParam(value = "delimiter", required = false) String delimiter,
          @ApiParam(type = "String", value = "File name", example = "fileName") @RequestParam(value = "fileName", required = false) String fileName,
          @ApiParam(type = "Boolean", value = "Etl Import", example = "false") @RequestParam(value = "etlImport", required = false, defaultValue = "false") Boolean etlImport,
          @ApiParam(type = "String", value = "Preparation Code", example = "0") @RequestParam(value = "code", required = false) String preparationCode){
    JobPresignedUrlInfo info;
    JobStatusEnum jobStatus;
    boolean isPreparationDataset = StringUtils.isNotBlank(preparationCode);
    try{
      if (isPreparationDataset) {
        info = bigDataDatasetService.generatePreparationImportPreSignedUrl(datasetId, dataflowId, providerId, fileName, preparationCode);
        LOG.info("Created presigned url for dataflowId {}, datasetId {} and preparation set {} and etlImport {} and preparation code {}", dataflowId, datasetId, preparationCode, etlImport, preparationCode);

      } else {
        info = bigDataDatasetService.generateImportPreSignedUrl(datasetId, dataflowId, providerId, fileName);
        LOG.info("Created presigned url for dataflowId {}, datasetId {} and providerId {} and etlImport {}", dataflowId, datasetId, providerId, etlImport);
      }

      if(!BooleanUtils.isTrue(etlImport)) {
        //check eligibility of job and add new import job
        List<Long> datasetIds = new ArrayList<>();
        datasetIds.add(datasetId);

        if (isPreparationDataset) {
          jobStatus = jobControllerZuul.checkEligibilityOfPreparationJob(JobTypeEnum.IMPORT.getValue(), datasetId, preparationCode);
        } else {
          jobStatus = jobControllerZuul.checkEligibilityOfJob(JobTypeEnum.IMPORT.getValue(), false, dataflowId, providerId, datasetIds, null);
        }

        if (jobStatus == JobStatusEnum.IN_PROGRESS) {
          //if this endpoint is called we want to iniatialize an import job with status QUEUED instead of IN_PROGRESS
          jobStatus = JobStatusEnum.QUEUED;
        }

        Long jobId = jobControllerZuul.addImportJob(datasetId, dataflowId, providerId, tableSchemaId, null, replace, integrationId, preparationCode, delimiter,  jobStatus, null, info.getFilePathInS3());
        if (jobStatus.getValue().equals(JobStatusEnum.REFUSED.getValue())) {
          LOG.info("Added import job with id {} for datasetId {} with status REFUSED", jobId, datasetId);
          datasetService.releaseImportRefusedNotification(datasetId, dataflowId, tableSchemaId, null);
          throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.IMPORTING_FILE_DATASET);
        }
        info.setJobId(jobId);
        LOG.info("For jobId {} sending presigned url for dataflowId {}, datasetId {} and providerId {}", jobId, dataflowId, datasetId, providerId);
      }
    }
    catch (Exception e){
      LOG.error("Could not generate import presigned url for datasetId {}, dataflowId {} and providerId {}", datasetId, dataflowId, providerId);
      throw e;
    }
    return info;
  }

  @Override
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @PostMapping("/convertParquetToIcebergTables/{datasetId}")
  public void convertParquetToIcebergTables(@PathVariable("datasetId") Long datasetId,
                                           @RequestParam(value = "dataflowId") Long dataflowId,
                                           @RequestParam(value = "providerId", required = false) Long providerId,
                                           @RequestParam(value = "tableSchemaIds", required = false) List<String> tableSchemaIds,
                                           @RequestParam(value = "preparationCode", required = false) String preparationCode) throws Exception {

    final String username = SecurityContextHolder.getContext().getAuthentication().getName();
    String lockKey;
    String lockValue;
    if (StringUtils.isBlank(preparationCode)) {
      lockKey = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId;
      lockValue = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + username + "_" + UUID.randomUUID();
    }
    else {
      lockKey = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + preparationCode;
      lockValue = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + preparationCode + "_" + username + "_" + UUID.randomUUID();
    }

    final DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
    final String datasetName = dataSetMetabaseVO.getDataSetName();

    final String currentEditor = datasetTableService.getDatasetEditingUsername(datasetId, preparationCode);
    if (currentEditor != null && !currentEditor.equals(username)) {
      LOG.warn("User {} attempted Parquet to Iceberg conversion for dataset {} preparationCode {} but {} is editing.",
              username, datasetId, preparationCode, currentEditor);

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.PARQUET_TO_ICEBERG_FAILED_ACTIVE_EDITING_BY_OTHER_USER,
              null,
              NotificationVO.builder()
                      .user(username)
                      .dataflowId(dataflowId)
                      .datasetId(datasetId)
                      .datasetName(datasetName)
                      .preparationCode(preparationCode)
                      .error("Dataset is currently being edited by user " + currentEditor)
                      .build()
      );
      return;
    }


    if (providerId == null) {
      providerId = dataSetMetabaseVO.getDataProviderId();
    }

    final List<JobVO> activeJobsForDatasetId = new ArrayList<>(jobControllerZuul
            .findActiveJobsRelatedToADatasetId(datasetId, dataflowId, providerId, preparationCode));

    if (!activeJobsForDatasetId.isEmpty()){
      List<Long> jobIds = activeJobsForDatasetId.stream()
              .map(JobVO::getId)
              .collect(Collectors.toList());
      LOG.info("Can not convert tables from parquet to iceberg for dataflowId {} datasetId {} preparationCode {} providerId {} and user {} because there are active jobs related to the same dataset id. Job ids: {}", dataflowId, datasetId, preparationCode, providerId, username, jobIds);
      kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.PARQUET_TO_ICEBERG_FAILED_ACTIVE_JOBS_EVENT, null,
              NotificationVO.builder()
                      .user(username)
                      .dataflowId(dataflowId)
                      .datasetId(datasetId)
                      .datasetName(datasetName)
                      .preparationCode(preparationCode)
                      .build());
      return;
    }

    try {
      if (redisLockService.checkAndAcquireLock(lockKey, lockValue, conversionLockExpirationInMillis)){
        LOG.info("User {} has triggered the parquet to iceberg conversion for dataflowId {} datasetId {} preparationCode {} providerId {} and tableSchemaIds {} LockValue {}", username, dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, lockValue);
        bigDataDatasetService.initiateParquetToIcebergConversion(datasetId, preparationCode, dataflowId, providerId, tableSchemaIds, lockValue);
      }
      else {
        final Map<String, String> activeLocks = redisLockService.listActiveLocks(lockKey);
        LOG.info("User {} has triggered the parquet to iceberg conversion for dataflowId {} datasetId {} preparationCode {} providerId {} and tableSchemaIds {} but another parquet to iceberg conversion for the same dataset is in progress {}",
                username, dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, activeLocks);
        kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.ANOTHER_CONVERSION_IS_RUNNING_FAILED_EVENT, null,
                NotificationVO.builder()
                        .user(username)
                        .dataflowId(dataflowId)
                        .datasetId(datasetId)
                        .datasetName(datasetName)
                        .preparationCode(preparationCode)
                        .build());

      }
    } catch (Exception e) {
      LOG.error("Failed to initiate Parquet to Iceberg conversion for dataflowId {} datasetId {} preparationCode {} providerId {} tableSchemaIds {} and username {} : {} - Releasing lock with value {}",
              dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, username, e.getMessage(), lockValue);
      redisLockService.releaseLock(lockKey, lockValue);
      throw e;
    }
  }

  @Override
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @PostMapping("/convertIcebergToParquetTables/{datasetId}")
  public void convertIcebergToParquetTables(@PathVariable("datasetId") Long datasetId,
                                           @RequestParam(value = "dataflowId") Long dataflowId,
                                           @RequestParam(value = "providerId", required = false) Long providerId,
                                           @RequestParam(value = "tableSchemaIds", required = false) List<String> tableSchemaIds,
                                           @RequestParam(value = "preparationCode", required = false) String preparationCode) throws Exception {

    final String username = SecurityContextHolder.getContext().getAuthentication().getName();
    String lockKey;
    String lockValue;
    if (StringUtils.isBlank(preparationCode)) {
      lockKey = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId;
      lockValue = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + username + "_" + UUID.randomUUID();
    }
    else {
      lockKey = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + preparationCode;
      lockValue = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + preparationCode + "_" + username + "_" + UUID.randomUUID();
    }
    final DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
    final String datasetName = dataSetMetabaseVO.getDataSetName();
    if (providerId == null) {
      providerId = dataSetMetabaseVO.getDataProviderId();
    }

    final String currentEditor = datasetTableService.getDatasetEditingUsername(datasetId, preparationCode);
    if (currentEditor != null && !currentEditor.equals(username)) {
      LOG.warn("User {} attempted Iceberg to Parquet Iceberg conversion for dataset {} preparationCode {} but {} is editing.",
              username, datasetId, preparationCode, currentEditor);

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.ICEBERG_TO_PARQUET_FAILED_ACTIVE_EDITING_BY_OTHER_USER,
              null,
              NotificationVO.builder()
                      .user(username)
                      .dataflowId(dataflowId)
                      .datasetId(datasetId)
                      .datasetName(datasetName)
                      .preparationCode(preparationCode)
                      .error("Dataset is currently being edited by user " + currentEditor)
                      .build()
      );
      return;
    }

    final List<JobVO> activeJobsForDatasetId = new ArrayList<>(jobControllerZuul
            .findActiveJobsRelatedToADatasetId(datasetId, dataflowId, providerId, preparationCode));

    if (!activeJobsForDatasetId.isEmpty()) {
      final List<Long> jobIds = activeJobsForDatasetId.stream()
              .map(JobVO::getId)
              .collect(Collectors.toList());
      LOG.info("Can not convert tables from iceberg to parquet for dataflowId {} datasetId {} preparationCode {} providerId {} and user {} because there are active jobs related to the same dataset id. Job ids: {}", dataflowId, datasetId, preparationCode, providerId, username, jobIds);
      kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.ICEBERG_TO_PARQUET_FAILED_ACTIVE_JOBS_EVENT, null,
              NotificationVO.builder()
                      .user(username)
                      .dataflowId(dataflowId)
                      .datasetId(datasetId)
                      .datasetName(datasetName)
                      .preparationCode(preparationCode)
                      .build());
      return;
    }

    try {
      if (redisLockService.checkAndAcquireLock(lockKey, lockValue, conversionLockExpirationInMillis)){
        LOG.info("User {} has triggered the iceberg to parquet conversion for dataflowId {} datasetId {} preparationCode {} providerId {} and tableSchemaIds {} LockValue {}", username, dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, lockValue);
        bigDataDatasetService.initiateIcebergToParquetConversion(datasetId, preparationCode, dataflowId, providerId, tableSchemaIds, lockValue);
      }
      else {
        final Map<String, String> activeLocks = redisLockService.listActiveLocks(lockKey);
        LOG.info("User {} has triggered the iceberg to parquet conversion for dataflowId {} datasetId {} preparationCode {} providerId {} and tableSchemaIds {} but another iceberg to parquet conversion for the same dataset is in progress {}",
                username, dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, activeLocks);
        kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.ANOTHER_CONVERSION_IS_RUNNING_FAILED_EVENT, null,
                NotificationVO.builder()
                        .user(username)
                        .dataflowId(dataflowId)
                        .datasetId(datasetId)
                        .datasetName(datasetName)
                        .preparationCode(preparationCode)
                        .build());
      }
    } catch (Exception e) {
      LOG.error("Failed to initiate Iceberg to Parquet conversion for dataflowId {} datasetId {} preparationCode {} providerId {} tableSchemaIds {} and username {} : {} - Releasing lock with value {}",
              dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, username, e.getMessage(), lockValue);
      redisLockService.releaseLock(lockKey, lockValue);
      throw e;
    }
  }

  /**
   * Check if iceberg table is created
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the tableSchemaId
   * @param preparationCode the code that identifies a preparation dataset
   * @return if the iceberg table is created
   */
  @Override
  @PreAuthorize("isAuthenticated()")
  @GetMapping("/isIcebergTableCreated/{datasetId}/{tableSchemaId}")
  public Boolean isIcebergTableCreated(@PathVariable("datasetId") Long datasetId,
                             @PathVariable("tableSchemaId") String tableSchemaId,
                             @RequestParam(value = "preparationCode", required = false) String preparationCode){
    try {
      return datasetTableService.icebergTableIsCreated(datasetId, tableSchemaId, preparationCode);
    }
    catch (Exception e){
      LOG.error("Could not find if the icebergTableCreated option was enabled for datasetId {}, preparationCode {} tableSchemaId {}", datasetId, preparationCode, tableSchemaId);
      throw e;
    }
  }

  /**
   * Get iceberg tables in dataflow
   *
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param datasetId the dataset id
   * @param preparationCode the code that identifies the preparation set.
   * @return list of tables info
   *
   */
  @Override
  @PreAuthorize("isAuthenticated()")
  @GetMapping("/getIcebergTables")
  public List<DatasetTableVO> getIcebergTables(@RequestParam(value = "dataflowId") Long dataflowId,
                                               @RequestParam(value = "providerId", required = false) Long providerId,
                                               @RequestParam(value = "datasetId", required = false) Long datasetId,
                                               @RequestParam(value = "preparationCode", required = false) String preparationCode) {
    try{
      return datasetTableService.getIcebergTablesForDataflow(dataflowId, providerId, datasetId, preparationCode);
    }
    catch (Exception e){
      LOG.error("Could not retrieve iceberg tables for dataflowId {}, providerId {} datasetId {} and preparationCode {}",
              dataflowId, providerId, datasetId, preparationCode);
      throw e;
    }
  }

  /**
   * Get available for manual editing tables in dataflow
   *
   * @param datasetId the dataset id
   * @return list of tables info
   *
   */
  @Override
  @PreAuthorize("isAuthenticated()")
  @GetMapping("/getAvailableForManualEditingTables/{datasetId}")
  public List<TableSchemaIdNameVO> getAvailableForManualEditingTables(@PathVariable("datasetId") Long datasetId) throws Exception {
    try{
      return bigDataDatasetService.getAvailableForManualEditingTables(datasetId);
    }
    catch (Exception e){
      LOG.error("Could not retrieve available for manual editing tables for datasetId {}", datasetId);
      throw e;
    }
  }

  /**
   * Get available for manual editing tables in dataflow
   *
   * @param dataflowId the dataset id
   */
  @Override
  @DeleteMapping("/private/bigDataFolder/dataflow/{dataflowId}")
  public void deleteBigDataRootFolder(@PathVariable("dataflowId") Long dataflowId) {
    try{
      bigDataDatasetService.removeRootDataflowFolderFromS3(dataflowId);
    }
    catch (Exception e){
      LOG.error("Could not remove root folder in S3 {}", dataflowId);
      throw e;
    }
  }

  @Override
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
  @PostMapping("/restorePrefilledTables/{datasetId}")
  public void restorePrefilledTables(@PathVariable("datasetId") Long datasetId, @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId) throws Exception {
    try{
      DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      String datasetSchemaId = dataSetMetabaseVO.getDatasetSchema();
      DesignDataset designDataset = datasetMetabaseService.getDesignDatasetByDataflowIdAndDatasetSchemaId(dataSetMetabaseVO.getDataflowId(), datasetSchemaId);
      Long designDatasetId = designDataset.getId();
      Long providerId = (dataSetMetabaseVO.getDataProviderId() != null) ? dataSetMetabaseVO.getDataProviderId() : 0L;

      bigDataDatasetService.createPrefilledTables(designDatasetId, datasetSchemaId, datasetId, providerId, tableSchemaId);
    }
    catch (Exception e){
      LOG.error("Could not restore prefilled tables for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
      throw e;
    }
  }

  /**
   * Get import date and imported number of records
   *
   * @param datasetId the dataset id
   * @return a hashmap where key is tableSchemaId and value are the statistics
   *
   */
  @Override
  @PreAuthorize("isAuthenticated()")
  @GetMapping("/getImportRelatedStatistics/{datasetId}")
  public Map<String, ImportStatisticsVO> getImportRelatedStatistics(@PathVariable("datasetId") Long datasetId) throws Exception{
    try{
      List<TableSchemaIdNameVO> tableSchemaIdNameVOList = datasetSchemaService.getTableSchemasIds(datasetId);
      return statisticsService.getImportRelatedStatistics(datasetId, tableSchemaIdNameVOList);
    }
    catch (Exception e){
      LOG.error("Could not retrieve import statistics for dataset id {} Error {}", datasetId, e.getMessage());
      throw e;
    }
  }

  @Override
  @PostMapping("/private/createEmptyTables")
  @HystrixCommand(commandProperties = {
      @HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "650000")})
  public void createEmptyTables(@RequestBody DataSetMetabaseVO datasetMetabaseVO) throws Exception {
    createEmptyTables.runCreationForOneDataset(datasetMetabaseVO);
  }

  @PostMapping("/private/{tableSchemaId}/createEmptyTablesV2")
  @HystrixCommand(commandProperties = {
      @HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "650000")})
  @Override
  public void createEmptyTablesV2(@RequestBody DataSetMetabaseVO datasetMetabaseVO, @PathVariable String tableSchemaId) {
    try {
      createEmptyTables.runCreationForSpecificTableSchema(datasetMetabaseVO, tableSchemaId);
    } catch (EEAException e) {
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage(), e);
    }
  }

  /*This endpoint was implemented as part of #297461 to create empty tables if needed via postman or curl command*/
  @PostMapping("/{datasetId}/createEmptyTablesV3")
  @HystrixCommand(commandProperties = {@HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "650000")})
  @PreAuthorize("hasAnyRole('ADMIN')")
  @Override
  public void createEmptyTablesV3(@PathVariable Long datasetId, @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId) throws Exception {
    try {
      LOG.info("Creating empty tables for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
      DataSetMetabaseVO datasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      if(StringUtils.isNotBlank(tableSchemaId)){
        createEmptyTables.runCreationForSpecificTableSchema(datasetMetabaseVO, tableSchemaId);
      }
      else {
        createEmptyTables.runCreationForOneDataset(datasetMetabaseVO);
      }
      LOG.info("Created empty tables for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
    } catch (Exception e) {
      LOG.error("Could not create empty tables for datasetId {} and tableSchemaId {} Error: {}", datasetId, tableSchemaId, e.getMessage());
      throw e;
    }
  }

  /**
   * Get released dataset data info
   *
   * @param collectionDatasetId the dataset id
   * @param providerCode the provider code
   * @param tableSchemaId the table schema id
   * @return a ReleasedDatasetDataInfoVO object
   *
   */
  @Override
  @PreAuthorize("isAuthenticated()")
  @GetMapping("/getReleasedDatasetDataInfo")
  public ReleasedDatasetDataInfoVO getReleasedDatasetDataInfo(@RequestParam("collectionDatasetId") Long collectionDatasetId, @RequestParam(value = "providerCode") String providerCode, @RequestParam(value = "tableSchemaId") String tableSchemaId) throws Exception{
    ReleasedDatasetDataInfoVO releasedDatasetDataInfoVO;
    try{
      DataSetMetabaseVO collectionDatasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(collectionDatasetId);
      DatasetTypeEnum datasetType = datasetService.getDatasetType(collectionDatasetId);
      Long dataProviderGroupId = dataFlowControllerZuul.findDataProviderGroupIdById(collectionDatasetMetabaseVO.getDataflowId());
      DataProviderVO providerVO = representativeControllerZuul.findDataProviderByCodeAndGroupId(providerCode, dataProviderGroupId);
      Long reportingDatasetId = datasetMetabaseService.getDatasetIdByDatasetSchemaIdAndDataProviderId(collectionDatasetMetabaseVO.getDatasetSchema(), providerVO.getId());
      if(reportingDatasetId == null){
        throw new Exception("Could not find reporting dataset for dataflowId " + collectionDatasetMetabaseVO.getDataflowId() + " and providerCode " + providerCode);
      }
      DataSetMetabaseVO reportingDatasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(reportingDatasetId);

      if(dataFlowControllerZuul.isBigDataflow(reportingDatasetMetabaseVO.getDataflowId())){
        releasedDatasetDataInfoVO = bigDataDatasetService.getReleasedDatasetDataInfoDL(collectionDatasetMetabaseVO, reportingDatasetMetabaseVO, reportingDatasetMetabaseVO.getDataflowId(), providerVO, tableSchemaId, datasetType);
      }
      else{
        releasedDatasetDataInfoVO = datasetService.getReleasedDatasetDataInfo(collectionDatasetId, reportingDatasetId, reportingDatasetMetabaseVO.getDataflowId(), providerVO, tableSchemaId, datasetType);
      }
    }
    catch (Exception e){
      LOG.error("Could not retrieve release dataset data info for collectionDatasetId {}, provider code {} and tableSchemaId {}", collectionDatasetId, providerCode, tableSchemaId);
      throw e;
    }
    return releasedDatasetDataInfoVO;
  }

  @Override
  @PostMapping("/private/clearOldLocks")
  public int clearOldLocks() {
    return lockService.deletePreviousDayLocks();
  }

  /**
   * Enable editing for a dataset.
   *
   * <p>If no one else is currently editing the dataset, the current user becomes the editor.
   * Otherwise, a 409 Conflict is returned with the current editor username in the error message.</p>
   *
   * @param datasetId the dataset id
   */
  @SneakyThrows
  @PutMapping("/{datasetId}/enableEditing")
  @Override
  @HystrixCommand
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Enable dataset editing", hidden = true)
  @ApiResponses(value = {
          @ApiResponse(code = 200, message = "Editing enabled successfully"),
          @ApiResponse(code = 403, message = "User not authorized to enable editing"),
          @ApiResponse(code = 409, message = "Another user is already editing this dataset"),
          @ApiResponse(code = 500, message = "Unexpected error enabling editing")
  })
  public void enableEditing(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0")
          @PathVariable("datasetId") Long datasetId,
          @RequestParam(value = "tableSchemaIds", required = false) List<String> tableSchemaIds) {

    String username = SecurityContextHolder.getContext().getAuthentication().getName();
    if (username == null || username.isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not authenticated");
    }

    DataSetMetabaseVO datasetVO = datasetMetabaseService.findDatasetMetabase(datasetId);
    Long dataflowId = datasetVO.getDataflowId();
    String datasetName = datasetVO.getDataSetName();

    // BigData cannot use this feature
    if (Boolean.TRUE.equals(dataFlowControllerZuul.isBigDataflow(dataflowId))) {
      throw new ResponseStatusException(
              HttpStatus.BAD_REQUEST,
              "Enable editing is not supported for Big Data dataflows"
      );
    }

    // Check if another user is editing
    String currentEditor = datasetTableService.getDatasetEditingUsername(datasetId, null);

    if (currentEditor != null && !currentEditor.equals(username)) {
      LOG.warn("User {} attempted to enable editing for dataset {}, but {} is already editing.",
              username, datasetId, currentEditor);

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_ENABLE_EDITING_FAILED_ACTIVE_EDITING_BY_OTHER_USER_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .datasetName(datasetName)
                      .error("Dataset is being edited by user " + currentEditor)
                      .build()
      );

      throw new ResponseStatusException(
              HttpStatus.CONFLICT,
              "Dataset is currently being edited by user " + currentEditor
      );
    }

    // Enable editing
    try {

      boolean isEnableEditing = datasetTableService.enableEditingForDatasetTableWithUser(
              datasetId, username, false, tableSchemaIds
      );

      if (!isEnableEditing) {
        kafkaSenderUtils.releaseNotificableKafkaEvent(
                EventType.DATASET_ENABLE_EDITING_FAILED_ACTIVE_EDITING_BY_OTHER_USER_EVENT,
                null,
                NotificationVO.builder()
                        .user(username)
                        .datasetId(datasetId)
                        .dataflowId(dataflowId)
                        .datasetName(datasetName)
                        .error("Editing could not be enabled.")
                        .build()
        );

        throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Editing could not be enabled."
        );
      }

      // SUCCESS
      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_ENABLE_EDITING_COMPLETED_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .datasetName(datasetName)
                      .build()
      );

      LOG.info("User {} successfully enabled editing for dataset {} (dataflow {}).",
              username, datasetId, dataflowId);

    } catch (EEAException eeaException) {

      LOG.error("Error enabling editing for dataset {} dataflow {} by user {}: {}",
              datasetId, dataflowId, username, eeaException.getMessage());

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_ENABLE_EDITING_FAILED_ACTIVE_EDITING_BY_OTHER_USER_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .datasetName(datasetName)
                      .error(eeaException.getMessage())
                      .build()
      );
      throw eeaException;
    } catch (Exception e) {

      LOG.error("Unexpected error enabling editing for dataset {} by user {}: {}",
              datasetId, username, e.getMessage());

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_ENABLE_EDITING_FAILED_ACTIVE_EDITING_BY_OTHER_USER_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .datasetName(datasetName)
                      .error("Unexpected error enabling editing")
                      .build()
      );
      throw e;
    }
  }

  /**
   * Disable editing for a dataset.
   *
   * <p>This endpoint clears the editing lock for the dataset, but only if:
   * <ul>
   *   <li>The dataset is currently being edited.</li>
   *   <li>The requesting user is the current editor (or has ADMIN role).</li>
   *   <li>The dataset does not belong to a BigDataflow.</li>
   * </ul>
   *
   * <p>If no editing session exists, or if another user is the editor, a 409 Conflict
   * is returned and a DATASET_EDITING_FAILED_EVENT is emitted. On success, a
   * DATASET_EDITING_COMPLETED_EVENT is emitted and all editing_username fields
   * for the dataset are cleared.</p>
   *
   * @param datasetId the dataset identifier
   * @throws ResponseStatusException 409 if user is not the editor
   * @throws ResponseStatusException 409 if dataset is not currently being edited
   * @throws ResponseStatusException 400 if editing is not supported for Big Data dataflows
   * @throws ResponseStatusException 401 if the user is not authenticated
   */

  @SneakyThrows
  @Override
  @PutMapping("/{datasetId}/disableEditing")
  @HystrixCommand
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Disable dataset editing", hidden = true)
  @ApiResponses(value = {
          @ApiResponse(code = 200, message = "Editing disabled successfully"),
          @ApiResponse(code = 403, message = "User not authorized to disable editing"),
          @ApiResponse(code = 409, message = "Dataset is currently being edited by another user"),
          @ApiResponse(code = 500, message = "Unexpected error disabling editing")
  })
  public void disableEditing(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0")
          @PathVariable("datasetId") Long datasetId) {

    String username = SecurityContextHolder.getContext().getAuthentication().getName();
    if (username == null || username.isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not authenticated");
    }

    Long dataflowId = datasetMetabaseService
            .findDatasetMetabase(datasetId)
            .getDataflowId();

    // Big Data check
    if (Boolean.TRUE.equals(dataFlowControllerZuul.isBigDataflow(dataflowId))) {
      throw new ResponseStatusException(
              HttpStatus.BAD_REQUEST,
              "Disable editing is not supported from this endpoint"
      );
    }

    String currentEditor = datasetTableService.getDatasetEditingUsername(datasetId, null);

    // If no one is editing, nothing to disable
    if (currentEditor == null) {
      LOG.warn("User {} attempted to disable editing for dataset {}, but no editor exists.",
              username, datasetId);

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_DISABLE_EDITING_FAILED_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .error("Dataset is not currently being edited to be disabled")
                      .build()
      );

      throw new ResponseStatusException(HttpStatus.CONFLICT,
              "Dataset is not currently being edited.");
    }

    // Only the editing user can disable it
    if (!currentEditor.equals(username)) {

      LOG.warn("User {} attempted to disable editing for dataset {}, but {} is the editor.",
              username, datasetId, currentEditor);

      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_DISABLE_EDITING_FAILED_ACTIVE_EDITING_BY_OTHER_USER_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .error("Current editing user (" + currentEditor + ") can disable editing.")
                      .build()
      );

      throw new ResponseStatusException(HttpStatus.CONFLICT,
              "Only the editing user (" + currentEditor + ") can disable editing.");
    }

    try {

      boolean isDisabledEditing = datasetTableService.disableEditingForDatasetTableWithUser(datasetId, username);

      if (!isDisabledEditing) {
        kafkaSenderUtils.releaseNotificableKafkaEvent(
                EventType.DATASET_DISABLE_EDITING_FAILED_EVENT,
                null,
                NotificationVO.builder()
                        .user(username)
                        .datasetId(datasetId)
                        .dataflowId(dataflowId)
                        .error("Cannot disable editing")
                        .build()
        );

        throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Cannot disable editing"
        );
      }

      // SUCCESS
      kafkaSenderUtils.releaseNotificableKafkaEvent(
              EventType.DATASET_DISABLE_EDITING_COMPLETED_EVENT,
              null,
              NotificationVO.builder()
                      .user(username)
                      .datasetId(datasetId)
                      .dataflowId(dataflowId)
                      .build()
      );

      LOG.info("User {} disabled editing for dataset {}", username, datasetId);

    } catch (EEAException eeaException) {
      LOG.error("Unexpected error disabling editing for dataset {} dataflow {} by user {}: {}",
              datasetId, dataflowId, username, eeaException.getMessage());
      throw eeaException;
    } catch (Exception e) {
      LOG.error("Unexpected error disabling editing for dataset {} by user {}: {}",
              datasetId, username, e.getMessage());
      throw e;
    }
  }

  /**
   * Retrieve the editing status of a dataset.
   *
   * <p>Returns whether the dataset is currently locked for editing, and if so,
   * which user holds the lock. This endpoint does not modify any state and is used
   * primarily by clients to determine whether editing actions are allowed.</p>
   *
   * @param datasetId the dataset identifier
   * @return a DatasetEditingStatusVO containing:
   *         <ul>
   *           <li>datasetId – the dataset identifier</li>
   *           <li>isEditing – true if an editor exists</li>
   *           <li>editor – username of the current editor or null</li>
   *         </ul>
   */

  @Override
  @GetMapping("/{id}/editingStatus")
  @HystrixCommand
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR (hasAnyRole('DATA_CUSTODIAN','DATA_STEWARD') AND checkAccessReferenceEntity('DATASET',#datasetId))")
  @ApiOperation(value = "Get dataset editing status", hidden = true)
  public DatasetEditingStatusVO getEditingStatus(
          @ApiParam(type = "Long", value = "Dataset Id", example = "0")
          @PathVariable("id") Long datasetId,
          @RequestParam(value = "preparationCode", required = false) String preparationCode) {

    String username = SecurityContextHolder.getContext().getAuthentication().getName();

    return datasetTableService.getEditingStatus(datasetId, preparationCode, username);

  }

  /**
   * Check if there is at least one reporting dataset for the given
   * dataflow / provider that is currently enabled for editing.
   *
   * <p>This is intended to be used by front end mainly
   * (e.g. release, data collection, validation) to decide whether
   * to block an operation when a user is editing data in at least
   * one dataset.</p>
   *
   * @param dataflowId the dataflow id
   * @param providerId the data provider id;
   *
   * @return {@code true} if any dataset is currently being edited,
   *         {@code false} otherwise
   */
  @Override
  @GetMapping("/hasEnabledEditingDatasets")
  @HystrixCommand
  @PreAuthorize("isAuthenticated()")
  @ApiOperation(value = "Get dataset editing status", hidden = true)
  public Boolean hasEnabledEditingDatasets(@RequestParam(value = "dataflowId") Long dataflowId,
                                               @RequestParam(value = "providerId") Long providerId){
    try{
      List<ReportingDatasetVO> datasets = datasetMetabaseControllerImpl.findReportingDataSetIdByDataflowIdAndProviderId(dataflowId, providerId);
      List<Long> datasetIds = datasets.stream()
              .map(ReportingDatasetVO::getId)
              .collect(Collectors.toList());
      return datasetTableService.isAnyDatasetBeingEdited(datasetIds);
    }
    catch (Exception e){
      LOG.error("Could not retrieve locked for editing datasets for dataflowId {}, providerId {}", dataflowId, providerId);
      throw e;
    }
  }

  @Override
  @PreAuthorize("isAuthenticated()")
  @PostMapping("/duplicateFieldValueExists/{datasetId}")
  public Boolean duplicateFieldValueExists(@PathVariable("datasetId") Long datasetId, @RequestParam(value = "tableSchemaId") String tableSchemaId, @RequestBody FieldVO fieldVO) throws Exception{
    try{
      DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
      Boolean isBigData = dataFlowControllerZuul.isBigDataflow(dataSetMetabaseVO.getDataflowId());
      if(BooleanUtils.isTrue(isBigData)){
        Long providerId = (dataSetMetabaseVO.getDataProviderId() != null) ? dataSetMetabaseVO.getDataProviderId() : 0L;
        String tableName = datasetSchemaService.getTableSchemaName(dataSetMetabaseVO.getDatasetSchema(), tableSchemaId);
        return bigDataDatasetService.duplicateFieldValueExists(datasetId, dataSetMetabaseVO.getDataflowId(), providerId, tableName, fieldVO);
      }
      else{
        return datasetService.duplicateFieldValueExists(datasetId, fieldVO);
      }
    }
    catch (Exception e){
      LOG.error("Could not check for duplicate entity for datasetId {} tableSchemaId {} and field name {} and value {}", datasetId, tableSchemaId, fieldVO.getName(), fieldVO.getValue());
      throw e;
    }
  }

  @SneakyThrows
  @Override
  @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD') OR hasAnyRole('ADMIN') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_CUSTODIAN','DATASET_STEWARD','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATACOLLECTION_CUSTODIAN','DATASCHEMA_CUSTODIAN','DATASCHEMA_STEWARD','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','DATASET_NATIONAL_COORDINATOR','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','DATACOLLECTION_STEWARD','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT','REFERENCEDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD')")
  @GetMapping("/v1/{datasetId}/record/{recordId}/geometry")
  public ResponseEntity<byte[]> getRecordGeometry(
          @PathVariable("datasetId") Long datasetId,
          @PathVariable("recordId") String recordId,
          @RequestParam("fieldId") String fieldId,
          @RequestParam(value = "fieldName", required = false) String fieldName,
          @RequestParam("dataflowId") Long dataflowId,
          @RequestParam(value = "providerId", required = false) Long providerId,
          @RequestParam("idTableSchema") String idTableSchema,
          @RequestParam(value = "downloadFile", required = false, defaultValue = "true") boolean downloadFile
  ) {

    String username = SecurityContextHolder.getContext().getAuthentication().getName();

    NotificationVO.NotificationVOBuilder baseNotification =
            NotificationVO.builder()
                    .user(username)
                    .datasetId(datasetId)
                    .dataflowId(dataflowId);

    try {
      Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);

      if (fieldName == null) {
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        FieldSchemaVO fieldSchemaVO = datasetSchemaService.getFieldSchema(datasetSchemaId, fieldId);
        fieldName = fieldSchemaVO.getName();
      }

      byte[] file;

      if (Boolean.TRUE.equals(isBigDataflow)) {

        DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
        String datasetSchemaId = dataset.getDatasetSchema();
        TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(idTableSchema, datasetSchemaId);

        file = bigDataDatasetService.getGeometryAsGeoJson(dataset, tableSchemaVO, fieldName, recordId);

      } else {
        // CITUS dataflows
        file = datasetService.getGeometryAsGeoJson(datasetId, recordId, fieldId);
      }

      HttpHeaders httpHeaders = new HttpHeaders();
      if (downloadFile) {
        String filename = fieldName + "_" + recordId + ".geojson";
        httpHeaders.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename);
        kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.DOWNLOAD_GEOMETRY_COMPLETED_EVENT, null, baseNotification.build());
      } else {
        httpHeaders.setContentType(MediaType.APPLICATION_JSON);
      }

      LOG.info("Geometry fetch or download completed for datasetId {} recordId {} field {}", datasetId, recordId, fieldName);

      return new ResponseEntity<>(file, httpHeaders, HttpStatus.OK);

    } catch (ResponseStatusException e) {
      if (downloadFile) kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.DOWNLOAD_GEOMETRY_FAILED_EVENT, null, baseNotification.error(e.getReason()).build());
      throw e;

    } catch (Exception e) {
      LOG.error("Unexpected error! Error retrieving geometry for dataflowId {} datasetId {} fieldName {} recordId {} Message: {}", dataflowId, datasetId, fieldName, recordId, e.getMessage());
      if (downloadFile) kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.DOWNLOAD_GEOMETRY_FAILED_EVENT, null, baseNotification.error(e.getMessage()).build());
      throw e;
    }
  }

  @Override
  @HystrixCommand
  @DeleteMapping("private/clearDatasetTableForUser")
  @ApiOperation(value = "Removes the specified user from any existing DatasetTable rows and if the rows refer to " +
          "big data dataset converts any existing Iceberg tables to Parquet.", hidden = true)
  public void clearDatasetTableForUser(@RequestParam("username") String username) {

    final List<DatasetTableVO> datasetTables = datasetTableService.getDatasetTablesByEditingUser(username);

    LOG.info("Found {} DatasetTables for user {}", datasetTables.size(), username);
    if (datasetTables.isEmpty()) {
      return;
    }

    //Group the datasetTableVOs by datasetId
    final Map<Long, List<DatasetTableVO>> groupedByDatasetId = datasetTables.stream()
            .collect(Collectors.groupingBy(DatasetTableVO::getDatasetId));

    //For each group of datasetTableVOs, collect all tableSchemaIds and disable editing for
    //all of them.
    for (Map.Entry<Long, List<DatasetTableVO>> entry : groupedByDatasetId.entrySet()) {
      final Long datasetId = entry.getKey();
      final List<DatasetTableVO> datasetTableVOs = entry.getValue();

      final List<String> tableSchemaIds = datasetTableVOs
              .stream()
              .map(DatasetTableVO::getTableSchemaId)
              .collect(Collectors.toList());

      final String preparationCode = datasetTableVOs.get(0).getPreparationCode();

      disableEditing(datasetId, preparationCode, tableSchemaIds);
    }
  }

  @Override
  @HystrixCommand
  @GetMapping("private/expiredDatasetTables")
  @ApiOperation(value = "Get dataset tables that have expired editing locks", hidden = true)
  public List<DatasetTableVO> getDatasetTablesWithExpiredEditingLocks() {

    return datasetTableService.getDatasetTablesWithExpiredEditingLocks();
  }

  @Override
  @HystrixCommand(commandProperties = {@HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "300000")})
  @DeleteMapping("/private/clearExpiredDatasetTableLocks")
  @ApiOperation(value = "Clear the username and expiration date from DatasetTables with expired locks.", hidden = true)
  public void clearExpiredDatasetTableLocks() {

    final List<DatasetTableVO> expiredDatasetTables = datasetTableService.getDatasetTablesWithExpiredEditingLocks();

    LOG.info("Found {} DatasetTables with expired editing locks", expiredDatasetTables.size());
    if (expiredDatasetTables.isEmpty()) {
      return;
    }

    //Group the datasetTableVOs by datasetId
    final Map<Long, List<DatasetTableVO>> groupedByDatasetId = expiredDatasetTables.stream()
            .collect(Collectors.groupingBy(DatasetTableVO::getDatasetId));

    //For each group of datasetTableVOs, collect all tableSchemaIds and disable editing for
    //all of them.
    for (Map.Entry<Long, List<DatasetTableVO>> entry : groupedByDatasetId.entrySet()) {
      final Long datasetId = entry.getKey();
      final List<DatasetTableVO> datasetTableVOs = entry.getValue();

      final List<String> tableSchemaIds = datasetTableVOs
              .stream()
              .map(DatasetTableVO::getTableSchemaId)
              .collect(Collectors.toList());

      final String preparationCode = datasetTableVOs.get(0).getPreparationCode();

      disableEditing(datasetId, preparationCode, tableSchemaIds);
    }
  }

  @DeleteMapping("/clearDatasetTableLocksByDataset")
  @HystrixCommand(commandProperties = {@HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "650000")})
  @PreAuthorize("hasAnyRole('ADMIN')")
  @Override
  public void clearDatasetTableLocksByDataset(@RequestParam("datasetId") Long datasetId) {

    final List<DatasetTableVO> datasetTables = datasetTableService.getDatasetTablesByDatasetIdAndIcebergTable(datasetId, true);

    LOG.info("Found {} DatasetTables with Iceberg tables in dataset with id {}", datasetTables.size(), datasetId);
    if (datasetTables.isEmpty()) {
      return;
    }

    final List<String> tableSchemaIds = datasetTables.stream()
            .map(DatasetTableVO::getTableSchemaId)
            .collect(Collectors.toList());

    final String preparationCode = datasetTables.get(0).getPreparationCode();

    disableEditing(datasetId, preparationCode, tableSchemaIds);
  }

  @DeleteMapping("/clearDatasetTableLocksByDataflow")
  @HystrixCommand(commandProperties = {@HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "650000")})
  @PreAuthorize("hasAnyRole('ADMIN')")
  @Override
  public void clearDatasetTableLocksByDataflow(@RequestParam("dataflowId") Long dataflowId) {

    final List<DatasetTableVO> datasetTables = datasetTableService.getDatasetTablesByDataflowIdAndIcebergTable(dataflowId, true);

    LOG.info("Found {} DatasetTables with Iceberg tables in dataflow with id {}", datasetTables.size(), dataflowId);
    if (datasetTables.isEmpty()) {
      return;
    }

    //Group the datasetTableVOs by datasetId
    final Map<Long, List<DatasetTableVO>> groupedByDatasetId = datasetTables.stream()
            .collect(Collectors.groupingBy(DatasetTableVO::getDatasetId));

    //For each group of datasetTableVOs, collect all tableSchemaIds and disable editing for
    //all of them.
    for (Map.Entry<Long, List<DatasetTableVO>> entry : groupedByDatasetId.entrySet()) {
      final Long datasetId = entry.getKey();
      final List<DatasetTableVO> datasetTableVOs = entry.getValue();

      final List<String> tableSchemaIds = datasetTableVOs
              .stream()
              .map(DatasetTableVO::getTableSchemaId)
              .collect(Collectors.toList());

      final String preparationCode = datasetTableVOs.get(0).getPreparationCode();

      disableEditing(datasetId, preparationCode, tableSchemaIds);
    }
  }

  @DeleteMapping("/clearDatasetTableLocksByUser")
  @HystrixCommand(commandProperties = {@HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "650000")})
  @PreAuthorize("hasAnyRole('ADMIN')")
  @Override
  public void clearDatasetTableLocksByUser(@RequestParam("username") String username) {

    final List<DatasetTableVO> datasetTables = datasetTableService.getDatasetTablesByEditingUser(username);

    LOG.info("Found {} DatasetTables for user {}", datasetTables.size(), username);
    if (datasetTables.isEmpty()) {
      return;
    }

    //Group the datasetTableVOs by datasetId
    final Map<Long, List<DatasetTableVO>> groupedByDatasetId = datasetTables.stream()
            .collect(Collectors.groupingBy(DatasetTableVO::getDatasetId));

    //For each group of datasetTableVOs, collect all tableSchemaIds and disable editing for
    //all of them.
    for (Map.Entry<Long, List<DatasetTableVO>> entry : groupedByDatasetId.entrySet()) {
      final Long datasetId = entry.getKey();
      final List<DatasetTableVO> datasetTableVOs = entry.getValue();

      final List<String> tableSchemaIds = datasetTableVOs
              .stream()
              .map(DatasetTableVO::getTableSchemaId)
              .collect(Collectors.toList());

      final String preparationCode = datasetTableVOs.get(0).getPreparationCode();

      disableEditing(datasetId, preparationCode, tableSchemaIds);
    }
  }

  private void disableEditing(Long datasetId, String preparationCode, List<String> tableSchemaIds) {
    try {

      final DataSetMetabaseVO dataSetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);

      final Long dataflowId = dataSetMetabaseVO.getDataflowId();
      final Long providerId = dataSetMetabaseVO.getDataProviderId();
      final boolean isBigData = dataFlowControllerZuul.isBigDataflow(dataflowId);

      if (!isBigData) {
        datasetTableService.disableEditingForDatasetTable(datasetId);
        return;
      }

      String lockKey;
      String lockValue;
      if (StringUtils.isBlank(preparationCode)) {
        lockKey = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId;
        lockValue = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_orchestrator_" + UUID.randomUUID();
      }
      else {
        lockKey = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + preparationCode;
        lockValue = LockEnum.PARQUET_CONVERSION.getValue() + "_" + datasetId + "_" + preparationCode + "_orchestrator_" + UUID.randomUUID();
      }

      final List<JobVO> activeJobsForDatasetId = jobControllerZuul
              .findActiveJobsRelatedToADatasetId(datasetId, dataflowId, providerId, preparationCode);

      if (activeJobsForDatasetId != null && !activeJobsForDatasetId.isEmpty()) {
        final List<Long> jobIds = activeJobsForDatasetId
                .stream()
                .map(JobVO::getId)
                .collect(Collectors.toList());

        LOG.info("Cannot convert tables from iceberg to parquet for dataflowId {} datasetId {} preparationCode {} providerId {} because there are active jobs related to the same dataset id. Job ids: {}",
                dataflowId, datasetId, preparationCode, providerId, jobIds);
        return;
      }

      try {
        if (redisLockService.checkAndAcquireLock(lockKey, lockValue, conversionLockExpirationInMillis)) {
          LOG.info("Orchestrator has triggered the iceberg to parquet conversion for dataflowId {} datasetId {} preparationCode {} providerId {} and tableSchemaIds {} LockValue {}",
                  dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, lockValue);
          bigDataDatasetService.initiateIcebergToParquetConversion(
                  datasetId,
                  preparationCode,
                  dataflowId,
                  providerId,
                  tableSchemaIds,
                  lockValue);
        }
        else {
          final Map<String, String> activeLocks = redisLockService.listActiveLocks(lockKey);
            LOG.info("Orchestrator has triggered the iceberg to parquet conversion for dataflowId {} datasetId {} preparationCode {} providerId {} and tableSchemaIds {} but another iceberg to parquet conversion for the same dataset is in progress {}",
                    dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, activeLocks);
        }
      }
      catch (Exception e) {
          LOG.error("Failed to initiate Iceberg to Parquet conversion for dataflowId {} datasetId {} preparationCode {} providerId {} tableSchemaIds {} : {} - Releasing lock with value {}",
                  dataflowId, datasetId, preparationCode, providerId, tableSchemaIds, e.getMessage(), lockValue);
        redisLockService.releaseLock(lockKey, lockValue);
        throw e;
      }
    }
    catch (Exception e) {
      LOG.error(e.getMessage(), e);
    }
  }


  @PostMapping("/createView")
  public ResponseEntity<Void> createTypedView(
          @RequestParam Long dataflowId,
          @RequestParam Long providerId,
          @RequestParam Long datasetId,
          @RequestParam String tableName,
          @RequestParam String tableSchemaId,
          @RequestParam(required = false) String preparationCode)
  {

    Boolean isBigDataflow = dataFlowControllerZuul.isBigDataflow(dataflowId);

    if (!isBigDataflow) {
      return ResponseEntity.badRequest().build();
    }

    try {
      bigDataDatasetService.createTypedView(
              dataflowId,
              providerId,
              datasetId,
              tableSchemaId,
              tableName,
              preparationCode
      );

      return ResponseEntity.ok().build();

    } catch (Exception e) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
    }


  }
}
