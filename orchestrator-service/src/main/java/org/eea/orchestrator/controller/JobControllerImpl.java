package org.eea.orchestrator.controller;

import com.netflix.hystrix.contrib.javanica.annotation.HystrixCommand;
import com.netflix.hystrix.contrib.javanica.annotation.HystrixProperty;
import io.swagger.annotations.*;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.eea.exception.EEAErrorMessage;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetController;
import org.eea.interfaces.controller.recordstore.ProcessController.ProcessControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobController;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.interfaces.vo.orchestrator.JobsVO;
import org.eea.interfaces.vo.orchestrator.JobHistoryVO;
import org.eea.interfaces.vo.orchestrator.JobCanceledValidationTaskVO;
import org.eea.interfaces.vo.orchestrator.enums.JobInfoEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobTypeEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.orchestrator.JobCanceledValidationTasksVO;
import org.eea.kafka.domain.EventType;
import org.eea.lock.annotation.LockMethod;
import org.eea.orchestrator.service.JobHistoryService;
import org.eea.orchestrator.service.JobProcessService;
import org.eea.orchestrator.service.JobService;
import org.eea.orchestrator.service.impl.JobProcessServiceImpl;
import org.eea.orchestrator.utils.JobUtils;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.security.authorization.ObjectAccessRoleEnum;
import org.eea.security.jwt.expression.EeaSecurityExpressionRoot;
import org.eea.security.jwt.utils.AuthenticationDetails;
import org.eea.security.jwt.utils.EntityAccessService;
import org.eea.thread.ThreadPropertiesManager;
import org.eea.utils.UtilityClass;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import springfox.documentation.annotations.ApiIgnore;

import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.util.*;

import static org.eea.utils.LiteralConstants.EXPORT_CSV;
import static org.eea.utils.LiteralConstants.EXPORT_PARQUET;

@RestController
@RequestMapping("/jobs")
@Api(tags = "Orchestrator: Job handling")
@ApiIgnore
public class JobControllerImpl implements JobController {

    /** The Constant LOG. */
    private static final Logger LOG = LoggerFactory.getLogger(JobControllerImpl.class);

    /** The job service. */
    @Autowired
    private JobService jobService;

    @Autowired
    private JobHistoryService jobHistoryService;

    @Autowired
    private JobProcessService jobProcessService;

    /** The dataset metabase controller zuul */
    @Autowired
    private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;

    /** The dataset metabase controller zuul */
    @Autowired
    private DataFlowControllerZuul dataFlowControllerZuul;

    /** The dataset metabase controller zuul */
    @Autowired
    private ProcessControllerZuul processControllerZuul;

    @Autowired
    private DatasetController.DataSetControllerZuul dataSetControllerZuul;

    @Autowired
    private JobUtils jobUtils;

    @Autowired
    private UserManagementControllerZull userManagementControllerZull;

    @Autowired
    private EntityAccessService entityAccessService;

    /** The valid columns. */
    List<String> validColumns = Arrays.asList("jobId", "creatorUsername", "jobType", "dataflowId", "providerId", "providerName", "datasetId",
            "jobStatus", "dateAdded", "dateStatusChanged", "fmeJobId", "dataflowName", "datasetName");

    private static final String FILE_PATTERN_NAME_V2 = "etlExport_%s";
    @Autowired
    private JobProcessServiceImpl jobProcessServiceImpl;



    private static final String FILE_PATTERN_NAME_V4 = "etlExportV4_%s";
    private static final String FILE_PATTERN_NAME_V5 = "etlExportV5_%s";


    @Override
    @HystrixCommand
    @GetMapping
    @ApiOperation(value = "Gets the jobs", response = JobVO.class, responseContainer = "List", hidden = false)
    @PreAuthorize("isAuthenticated()")
    public JobsVO getJobs(
            @RequestParam(value = "pageNum", defaultValue = "0", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20", required = false) Integer pageSize,
            @RequestParam(value = "asc", defaultValue = "true") boolean asc,
            @RequestParam(value = "sortedColumn", defaultValue = "jobId") String sortedColumn,
            @RequestParam(value = "jobId", required = false) Long jobId,
            @RequestParam(value = "jobType", required = false) String jobTypes,
            @RequestParam(value = "dataflowId", required = false) Long dataflowId,
            @RequestParam(value = "dataflowName", required = false) String dataflowName,
            @RequestParam(value = "providerId", required = false) Long providerId,
            @RequestParam(value = "providerName", required = false) String providerName,
            @RequestParam(value = "datasetId", required = false) Long datasetId,
            @RequestParam(value = "datasetName", required = false) String datasetName,
            @RequestParam(value = "creatorUsername", required = false) String creatorUsername,
            @RequestParam(value = "jobStatus", required = false) String jobStatuses,
            @RequestParam(value = "code", required = false) String preparationCode){
        try {

            Pageable pageable = PageRequest.of(pageNum, pageSize);
            if (!validColumns.contains(sortedColumn)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Wrong sorting header provided.");
            }
            return jobService.getJobs(pageable, asc, sortedColumn, jobId, jobTypes, dataflowId, dataflowName,
                    providerId, providerName, datasetId, datasetName, creatorUsername, jobStatuses, preparationCode);
        } catch (Exception e){
            LOG.error("Unexpected error! Could not retrieve all jobs");
            throw e;
        }
    }

    @Override
    @GetMapping("/{status}")
    @PreAuthorize("isAuthenticated()")
    public List<JobVO> getJobsByStatus(@PathVariable("status") JobStatusEnum status){
        try{
            LOG.info("Retrieving jobs for status {}", status.getValue());
            return jobService.getJobsByStatus(status);
        } catch (Exception e){
            LOG.error("Unexpected error! Could not retrieve jobs that have status {}. ", status.getValue(), e);
            throw e;
        }
    }

    /**
     * Adds a validation job.
     */
    @Override
    @PutMapping(value = "/addValidationJob/{datasetId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN') OR secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
    @LockMethod(removeWhenFinish = false)
    @ApiOperation(value = "Validates dataset data for a given dataset id", hidden = true)
    @ApiResponse(code = 400, message = EEAErrorMessage.DATASET_INCORRECT_ID)
    public Long addValidationJob(@ApiParam(value = "Dataset id whose data is going to be validated", example = "15") @PathVariable("datasetId") Long datasetId,
                                 @ApiParam(value = "Dataflow id that contains the dataset that will be validated", example = "15") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
                                 @ApiParam(value = "Provider id related to the dataset that will be validated", example = "15") @RequestParam(value = "providerId", required = false) Long providerId,
                                 @ApiParam(value = "Is the dataset released?", example = "true", required = false) @RequestParam(value = "released", required = false) boolean released,
                                 @RequestParam(value = "createParquetWithSQL", required = false) boolean createParquetWithSQL,
                                 @RequestParam(value = "validateAsProviderCode", required = false) String validateAsProviderCode,
                                 @ApiParam(type = "String", value = "Preparation Code", example = "0")
                                 @RequestParam(value = "code", required = false) String preparationCode) {
        Long jobId;
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        // Set the username on the thread
        ThreadPropertiesManager.setVariable("user", SecurityContextHolder.getContext().getAuthentication().getName());
        if (datasetId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.DATASET_INCORRECT_ID);
        }
        try {
            DataSetMetabaseVO dataset = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
            String dataflowName = null;
            try {
                dataflowName = dataFlowControllerZuul.findDataflowNameById(dataset.getDataflowId());
            }
            catch (Exception e) {
                LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataset.getDataflowId(), e);
            }
            Map<String, Object> parameters = new HashMap<>();
            parameters.put("dataflowId", dataset.getDataflowId());
            Long dataProvider = null;
            if (dataset.getDataProviderId()!=null) {
                dataProvider = dataset.getDataProviderId();
                parameters.put("dataProviderId", dataProvider);
            }
            parameters.put("datasetId", datasetId);
            parameters.put("released", released);
            parameters.put("createParquetWithSQL", createParquetWithSQL);
            parameters.put("preparationCode", preparationCode);

            // Validate as a provider only for Design and Test datasets and if we receive a validateAsProviderCode.
            if ((DatasetTypeEnum.DESIGN.equals(dataset.getDatasetTypeEnum()) || DatasetTypeEnum.TEST.equals(dataset.getDatasetTypeEnum()))
                && (validateAsProviderCode != null && !validateAsProviderCode.isEmpty())) {
                jobService.assertValidProviderCodeForDataflow(dataflowId, username, validateAsProviderCode);
                parameters.put("validateAsProviderCode", validateAsProviderCode);
            }

            String userId = ((Map<String, String>) SecurityContextHolder.getContext().getAuthentication().getDetails()).get(AuthenticationDetails.USER_ID);
            parameters.put("userId", userId);
            JobStatusEnum statusToInsert;
            if (StringUtils.isNotBlank(preparationCode)) {
                statusToInsert = jobService.checkEligibilityOfPreparationJob(JobTypeEnum.VALIDATION.toString(), dataset.getId(), preparationCode);
            }
            else {
                statusToInsert = jobService.checkEligibilityOfJob(JobTypeEnum.VALIDATION.toString(), dataset.getDataflowId(), dataProvider, Arrays.asList(datasetId), false, null);
            }
            LOG.info("Adding validation job for datasetId {}, preparationCode {} and released {} for creator {} with status {}", datasetId, preparationCode, released, username, statusToInsert);
            jobId = jobService.addJob(dataset.getDataflowId(), dataProvider, datasetId, parameters, JobTypeEnum.VALIDATION, statusToInsert, released, null, dataflowName, dataset.getDataSetName(), preparationCode);
            LOG.info("Successfully added validation job for datasetId {}, preparationCode {} and released {} for creator {} with status {}", datasetId, preparationCode, released, username, statusToInsert);
            if (statusToInsert == JobStatusEnum.REFUSED) {
                //send Refused notification
                LOG.info("Added validation job with id {} for datasetId {} with status REFUSED", jobId, datasetId);
                jobService.releaseValidationRefusedNotification(jobId, username, datasetId);
                throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.DUPLICATE_JOB);
            }
        } catch (Exception e){
            LOG.error("Unexpected error! Could not add validation job for datasetId {}, released {} and creator {}. Error: {}", datasetId, released, username, e);
            throw e;
        }
        return jobId;
    }

    /**
     * Adds a release job.
     */
    @Override
    @LockMethod(removeWhenFinish = false)
    @HystrixCommand
    @PostMapping(value = "/addRelease/dataflow/{dataflowId}/dataProvider/{dataProviderId}/release",
            produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("secondLevelAuthorize(#dataflowId,'DATAFLOW_LEAD_REPORTER') OR hasAnyRole('ADMIN')")
    @ApiOperation(value = "Create release snapshots", hidden = true)
    @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully create"),
            @ApiResponse(code = 400, message = "Execution error"),
            @ApiResponse(code = 412, message = "Dataflow not releasable")})
    public void addReleaseJob (@ApiParam(type = "Long", value = "Dataflow Id", example = "0") @PathVariable(value = "dataflowId", required = true) Long dataflowId,
        @ApiParam(type = "Long", value = "Provider Id", example = "0") @PathVariable(value = "dataProviderId", required = true) Long dataProviderId,
        @ApiParam(type = "boolean", value = "Restric from public", example = "true") @RequestParam(name = "restrictFromPublic", required = true, defaultValue = "false") boolean restrictFromPublic,
        @ApiParam(type = "boolean", value = "Execute validations", example = "true") @RequestParam(name = "validate", required = false, defaultValue = "true") boolean validate,
        @RequestParam(name = "silentRelease", required = false, defaultValue = "false") boolean silentRelease, @RequestParam(value = "createParquetWithSQL", required = false) boolean createParquetWithSQL) {

        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        ThreadPropertiesManager.setVariable("user",
                SecurityContextHolder.getContext().getAuthentication().getName());

        try {
            String dataflowName = null;
            try{
                dataflowName = dataFlowControllerZuul.findDataflowNameById(dataflowId);
            }
            catch (Exception e) {
                LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataflowId, e);
            }

            List<Long> datasetIds = dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(dataflowId, dataProviderId);
            if (!isAdminOrLeadReporterOf(datasetIds)) {
                LOG.error("User {} is not a lead reporter of providerId {} in dataflowId {}. Release refused", username, dataProviderId, dataflowId);
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        String.format("Not a lead reporter of provider %s in dataflow %s", dataProviderId, dataflowId));
            }
            Map<String, Object> parameters = new HashMap<>();
            parameters.put("dataflowId", dataflowId);
            parameters.put("dataProviderId", dataProviderId);
            parameters.put("restrictFromPublic", restrictFromPublic);
            parameters.put("validate", validate);
            parameters.put("datasetId", datasetIds);
            parameters.put("silentRelease", silentRelease);
            String userId = ((Map<String, String>) SecurityContextHolder.getContext().getAuthentication().getDetails()).get(AuthenticationDetails.USER_ID);
            parameters.put("userId", userId);
            parameters.put("createParquetWithSQL", createParquetWithSQL);
            JobStatusEnum statusToInsert = jobService.checkEligibilityOfJob(JobTypeEnum.RELEASE.toString(), dataflowId, dataProviderId, datasetIds, true, null);

            LOG.info("Adding release job for dataflowId={}, dataProviderId={}, restrictFromPublic={}, validate={} and creator={} with status {}", dataflowId, dataProviderId, restrictFromPublic, validate, SecurityContextHolder.getContext().getAuthentication().getName(), statusToInsert);
            Long jobId = jobService.addJob(dataflowId, dataProviderId, null, parameters, JobTypeEnum.VALIDATION, statusToInsert, true, null, dataflowName, null, null);
            LOG.info("Successfully added release job for dataflowId={}, dataProviderId={}, restrictFromPublic={}, validate={} and creator={} with status {}", dataflowId, dataProviderId, restrictFromPublic, validate, SecurityContextHolder.getContext().getAuthentication().getName(), statusToInsert);
            if (statusToInsert == JobStatusEnum.REFUSED) {
                //send Refused notification
                LOG.info("Added release job with id {} for dataflowId {} and providerId {} with status REFUSED", jobId, dataflowId, dataProviderId);
                jobService.releaseReleaseRefusedNotification(jobId, username, dataflowId, dataProviderId, silentRelease);

                throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.DUPLICATE_RELEASE_JOB);
            }
        } catch (Exception e) {
            LOG.error("Unexpected error! Could not add release job for dataflowId {}, providerId {} and creator {}. Error: {}", dataflowId, dataProviderId, username, e);
            throw e;
        }
    }

    /**
     * Whether the caller is an admin or a lead reporter of the provider being released. The dataflow role
     * in @PreAuthorize is shared by every provider; a provider's lead reporters hold DATASET_LEAD_REPORTER
     * on that provider's reporting datasets (RepresentativeServiceImpl.modifyLeadReporterPermissions).
     */
    private boolean isAdminOrLeadReporterOf(List<Long> datasetIds) {
        EeaSecurityExpressionRoot securityExpressionRoot = new EeaSecurityExpressionRoot(
                SecurityContextHolder.getContext().getAuthentication(), userManagementControllerZull, entityAccessService);
        if (securityExpressionRoot.hasRole("ADMIN")) {
            return true;
        }
        return datasetIds != null && datasetIds.stream().anyMatch(
                datasetId -> securityExpressionRoot.secondLevelAuthorize(datasetId, ObjectAccessRoleEnum.DATASET_LEAD_REPORTER));
    }

    @Override
    @HystrixCommand(commandProperties = {@HystrixProperty(
            name = "execution.isolation.thread.timeoutInMilliseconds", value = "300000")})
    @PostMapping(value = "/addImport/{datasetId}")
    @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
    @ApiOperation(value = "Import file", hidden = true)
    @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully create"),
            @ApiResponse(code = 400, message = "Execution error"),
            @ApiResponse(code = 412, message = "Dataflow not releasable")})
    public Long addImportJob (@ApiParam(type = "Long", value = "Dataset id", example = "0")
            @PathVariable("datasetId") Long datasetId,
            @ApiParam(type = "Long", value = "Dataflow id",
                    example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
            @ApiParam(type = "Long", value = "Provider id",
                    example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
            @ApiParam(type = "String", value = "Table schema id",
                    example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                    required = false) String tableSchemaId,
            @ApiParam(value = "File to upload") @RequestParam(value = "fileName", required = false) String fileName,
            @ApiParam(type = "boolean", value = "Replace current data",
                    example = "true") @RequestParam(value = "replace", required = false) boolean replace,
            @ApiParam(type = "Long", value = "Integration id", example = "0") @RequestParam(
                    value = "integrationId", required = false) Long integrationId,
            @ApiParam(type = "String", value = "Preparation Code", example = "0") @RequestParam(
                    value = "code", required = false) String preparationCode,
            @ApiParam(type = "String", value = "File delimiter",
            example = ",") @RequestParam(value = "delimiter", required = false) String delimiter,
                              @RequestParam(value = "jobStatus", required = false) JobStatusEnum jobStatus,
                              @ApiParam(type = "String", value = "Fme Job Id",
                                      example = ",") @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
                              @ApiParam(type = "String", value = "File path URL",
                                  example = "df-0000000/dp-0000000/ds-0000000/current/provider_import/file.csv") @RequestParam(value = "filePathInS3", required = false) String filePathInS3)  {

        ThreadPropertiesManager.setVariable("user",
                SecurityContextHolder.getContext().getAuthentication().getName());

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("dataflowId", dataflowId);
        parameters.put("datasetId", datasetId);
        parameters.put("dataProviderId", providerId);
        parameters.put("tableSchemaId", tableSchemaId);
        parameters.put("fileName", fileName);
        parameters.put("replace", replace);
        parameters.put("integrationId", integrationId);
        parameters.put("delimiter", delimiter);
        parameters.put("fmeCallback", false);
        parameters.put("filePathInS3", filePathInS3);
        parameters.put("numOfRestarts", 0);
        parameters.put("preparationCode", preparationCode);
        String userId = ((Map<String, String>) SecurityContextHolder.getContext().getAuthentication().getDetails()).get(AuthenticationDetails.USER_ID);
        parameters.put("userId", userId);
        JobStatusEnum statusToInsert = JobStatusEnum.IN_PROGRESS;
        if(jobStatus != null){
            statusToInsert = jobStatus;
        }

        String dataflowName = null;
        try{
            dataflowName = dataFlowControllerZuul.findDataflowNameById(dataflowId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataflowId, e);
        }

        String datasetName = null;
        try{
            datasetName = dataSetMetabaseControllerZuul.findDatasetNameById(datasetId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataset name for datasetId {} ", datasetId, e);
        }

        LOG.info("Adding import job for dataflowId={}, datasetId={}, providerId={}, tableSchemaId={}, replace={}, integrationId={} and creator={}", dataflowId, datasetId, providerId, tableSchemaId, replace, integrationId, SecurityContextHolder.getContext().getAuthentication().getName());
        Long jobId = jobService.addJob(dataflowId, providerId, datasetId, parameters, JobTypeEnum.IMPORT, statusToInsert, false, fmeJobId, dataflowName, datasetName, preparationCode);
        LOG.info("Successfully added import job for dataflowId={}, datasetId={}, providerId={}, tableSchemaId={}, replace={}, integrationId={} and creator={}", dataflowId, datasetId, providerId, tableSchemaId, replace, integrationId, SecurityContextHolder.getContext().getAuthentication().getName());
        return jobId;
    }

    @Override
    @HystrixCommand(commandProperties = {@HystrixProperty(
            name = "execution.isolation.thread.timeoutInMilliseconds", value = "300000")})
    @PostMapping(value = "/addEtlImport/{datasetId}")
    @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','EUDATASET_STEWARD','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
    @ApiOperation(value = "Import file", hidden = true)
    @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully create"),
            @ApiResponse(code = 400, message = "Execution error"),
            @ApiResponse(code = 412, message = "Dataflow not releasable")})
    public Long addEtlImportJob(@PathVariable("datasetId") Long datasetId,
                                @RequestParam(value = "dataflowId", required = false) Long dataflowId,
                                @RequestParam(value = "providerId", required = false) Long providerId,
                                @RequestParam(value = "jobStatus", required = false) JobStatusEnum jobStatus,
                                @RequestParam(value = "replace", required = false) Boolean replace,
                                @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                                @RequestParam(value = "delimiter", required = false) String delimiter,
                                @RequestParam(value = "filePathInS3", required = false) String filePathInS3,
                                @RequestParam(value ="code",required = false) String preparationCode) {

        ThreadPropertiesManager.setVariable("user",
                SecurityContextHolder.getContext().getAuthentication().getName());

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("dataflowId", dataflowId);
        parameters.put("datasetId", datasetId);
        parameters.put("dataProviderId", providerId);
        parameters.put("tableSchemaId", tableSchemaId);
        parameters.put("replace", replace);
        parameters.put("delimiter", delimiter);
        parameters.put("filePathInS3", filePathInS3);
        parameters.put("preparationCode", preparationCode);
        JobStatusEnum statusToInsert = JobStatusEnum.IN_PROGRESS;
        if(jobStatus != null){
            statusToInsert = jobStatus;
        }

        String dataflowName = null;
        try{
            dataflowName = dataFlowControllerZuul.findDataflowNameById(dataflowId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataflowId, e);
        }

        String datasetName = null;
        try{
            datasetName = dataSetMetabaseControllerZuul.findDatasetNameById(datasetId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataset name for datasetId {} ", datasetId, e);
        }

        LOG.info("Adding etl import job for dataflowId={}, datasetId={}, providerId={} and creator={}", dataflowId, datasetId, providerId, SecurityContextHolder.getContext().getAuthentication().getName());
        Long jobId = jobService.addJob(dataflowId, providerId, datasetId, parameters, JobTypeEnum.ETL_IMPORT, statusToInsert, false, null, dataflowName, datasetName, preparationCode);
        LOG.info("Successfully added etl import job for dataflowId={}, datasetId={}, providerId={} and creator={}", dataflowId, datasetId, providerId, SecurityContextHolder.getContext().getAuthentication().getName());
        return jobId;
    }


    /**
     * Creates a delete job for either the dataset data or the table data
     * if the tableSchemaId is provided.
     */
    @Override
    @HystrixCommand(commandProperties = {@HystrixProperty(
            name = "execution.isolation.thread.timeoutInMilliseconds", value = "300000")})
    @PostMapping(value="/addDeleteData/{datasetId}")
    @PreAuthorize("secondLevelAuthorize(#datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId, #datasetId, 'DATASCHEMA_CUSTODIAN', 'DATASCHEMA_STEWARD', 'DATASCHEMA_EDITOR_WRITE', 'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE', 'EUDATASET_CUSTODIAN','EUDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
    @ApiOperation(value = "Delete table data",
            notes = "Allowed roles: \n\n Reporting dataset: REPORTER WRITE, LEAD REPORTER \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE\n\n EU dataset: CUSTODIAN, STEWARD")
    @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully created"),
            @ApiResponse(code = 403, message = "Dataset does not belong dataflow"),
            @ApiResponse(code = 401, message = "Unauthorized"),
            @ApiResponse(code = 500, message = "Error deleting data")})
    public Long addDeleteDataJob(
            @ApiParam(type = "Long", value = "Dataset id", example = "0") @PathVariable("datasetId") Long datasetId,
            @ApiParam(type = "String", value = "Table schema id",
                    example = "5cf0e9b3b793310e9ceca190") @RequestParam(value = "tableSchemaId",
                    required = false) String tableSchemaId,
            @ApiParam(type = "Long", value = "Dataflow id",
                    example = "0") @RequestParam(value = "dataflowId", required = false) Long dataflowId,
            @ApiParam(type = "Long", value = "Provider id",
                    example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
            @ApiParam(type = "String", value = "Preparation Code",
                    example = "section_a") @RequestParam(value = "preparationCode", required = false) String preparationCode,
            @ApiParam(type = "boolean", value = "Delete prefilled tables",
                    example = "true") @RequestParam(value = "deletePrefilledTables", defaultValue = "false",
                    required = false) Boolean deletePrefilledTables,
            @ApiParam(type = "JobStatusEnum", value = "Job status",
                    example = "0") @RequestParam(value = "jobStatus",
                    required = false) JobStatusEnum jobStatus) {

        ThreadPropertiesManager.setVariable("user", SecurityContextHolder.getContext().getAuthentication().getName());
        String userId = ((Map<String, String>) SecurityContextHolder.getContext().getAuthentication().getDetails()).get(AuthenticationDetails.USER_ID);

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("datasetId", datasetId);
        parameters.put("tableSchemaId", tableSchemaId);
        parameters.put("dataflowId", dataflowId);
        parameters.put("providerId", providerId);
        parameters.put("deletePrefilledTables", deletePrefilledTables);
        parameters.put("userId", userId);
        parameters.put("preparationCode", preparationCode);

        JobStatusEnum statusToInsert = jobStatus != null ? jobStatus : JobStatusEnum.IN_PROGRESS;

        String dataflowName = null;
        try{
            dataflowName = dataFlowControllerZuul.findDataflowNameById(dataflowId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataflowId, e);
        }

        String datasetName = null;
        try{
            datasetName = dataSetMetabaseControllerZuul.findDatasetNameById(datasetId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataset name for datasetId {} ", datasetId, e);
        }

        LOG.info("Adding delete data job for dataflowId={}, datasetId={}, providerId={}, preparationCode={}, tableSchemaId={} and creator={} with status {}", dataflowId, datasetId, providerId, preparationCode, tableSchemaId, SecurityContextHolder.getContext().getAuthentication().getName(), statusToInsert.getValue());
        Long jobId = jobService.addJob(dataflowId, providerId, datasetId, parameters, JobTypeEnum.DELETE, statusToInsert, false, null, dataflowName, datasetName, preparationCode);
        LOG.info("Successfully added delete data job for dataflowId={}, datasetId={}, providerId={}, preparationCode={}, tableSchemaId={} and creator={} with status {}", dataflowId, datasetId, providerId, preparationCode, tableSchemaId, SecurityContextHolder.getContext().getAuthentication().getName(), statusToInsert.getValue());
        return jobId;
    }

    /**
     * Adds a copy to eu dataset job.
     */
    @Override
    @HystrixCommand
    @PostMapping(value = "/addCopyToEUDataset/populateData/dataflow/{dataflowId}")
    @PreAuthorize("secondLevelAuthorize(#dataflowId,'DATAFLOW_STEWARD','DATAFLOW_CUSTODIAN')  OR (checkApiKey(#dataflowId,null,#dataflowId,'DATAFLOW_STEWARD','DATAFLOW_CUSTODIAN'))")
    @ApiOperation(value = "Copy data collections data to EU datasets by dataflow id",
            notes = "Allowed roles: CUSTODIAN, STEWARD")
    public void addCopyToEUDatasetJob(@ApiParam(type = "Long", value = "Dataflow id", example = "0") @PathVariable("dataflowId") Long dataflowId) {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        ThreadPropertiesManager.setVariable("user", username);

        try {

            String dataflowName = null;
            try{
                dataflowName = dataFlowControllerZuul.findDataflowNameById(dataflowId);
            }
            catch (Exception e) {
                LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataflowId, e);
            }

            Map<String, Object> parameters = new HashMap<>();
            parameters.put("dataflowId", dataflowId);
            String userId = ((Map<String, String>) SecurityContextHolder.getContext().getAuthentication().getDetails()).get(AuthenticationDetails.USER_ID);
            parameters.put("userId", userId);
            JobStatusEnum statusToInsert = jobService.checkEligibilityOfJob(JobTypeEnum.COPY_TO_EU_DATASET.toString(), dataflowId, null, null, false, null);
            LOG.info("Adding copy to eudataset job for dataflowId={}", dataflowId);
            Long jobId = jobService.addJob(dataflowId, null, null, parameters, JobTypeEnum.COPY_TO_EU_DATASET, statusToInsert, false, null, dataflowName, null, null);
            LOG.info("Successfully added copy to eudataset job with id {} for dataflowId={}", jobId, dataflowId);
            if (statusToInsert == JobStatusEnum.REFUSED) {
                //send Refused notification
                LOG.info("Added copyToEuDataset job with id {} for dataflowId {} with status REFUSED", jobId, dataflowId);
                jobService.releaseCopyToEuDatasetRefusedNotification(jobId, username, dataflowId);
                throw new ResponseStatusException(HttpStatus.LOCKED, EEAErrorMessage.DUPLICATE_COPY_TO_EU_DATASET_JOB);
            }
        } catch (Exception e) {
            LOG.error("Unexpected error! Could not add copy to eudataset job for dataflowId {}, creator {}. Error: {}", dataflowId, username, e);
            throw e;
        }
    }

    @Override
    @HystrixCommand(commandProperties = {@HystrixProperty(
            name = "execution.isolation.thread.timeoutInMilliseconds", value = "300000")})
    @PostMapping(value = "/addFileExport/{datasetId}")
    @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT')")
    @ApiOperation(value = "Export data by dataset id",
            notes = "Allowed roles: \n\n Reporting dataset: CUSTODIAN, STEWARD, OBSERVER, REPORTER WRITE, REPORTER READ, LEAD REPORTER, STEWARD SUPPORT \n\n Test dataset: CUSTODIAN, STEWARD, STEWARD SUPPORT\n\n Reference dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Design dataset: CUSTODIAN, STEWARD, EDITOR WRITE, EDITOR READ\n\n EU dataset: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT\n\n Data collection: CUSTODIAN, STEWARD, OBSERVER, STEWARD SUPPORT")
    @ApiResponses(value = {@ApiResponse(code = 200, message = "Successfully exported"),
            @ApiResponse(code = 500, message = "Error exporting data"),
            @ApiResponse(code = 403, message = "Error dataset not belong dataflow")})
    public Long addFileExportJob (@ApiParam(type = "Long", value = "Dataset id",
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
                                  @ApiParam(type = "Boolean", value = "Csv will be exported", example = "true") @RequestParam(
                                      value = EXPORT_PARQUET, required = false) Boolean exportParquet,
                                  @ApiParam(type = "Boolean", value = "Attachments are included", example = "true") @RequestParam(
                                          value = "includeAttachments", required = false) Boolean includeAttachments,
                                  @ApiParam(type = "String", value = "Preparation Code", example = "Austria_a") @RequestParam(
                                          value = "code", required = false) String preparationCode) {

        ThreadPropertiesManager.setVariable("user", SecurityContextHolder.getContext().getAuthentication().getName());
        String userId = ((Map<String, String>) SecurityContextHolder.getContext().getAuthentication().getDetails()).get(AuthenticationDetails.USER_ID);


        Map<String, Object> parameters = new HashMap<>();
        parameters.put("dataflowId", dataflowId);
        parameters.put("datasetId", datasetId);
        parameters.put("dataProviderId", providerId);
        parameters.put("tableSchemaId", tableSchemaId);
        parameters.put("limit", limit);
        parameters.put("offset", offset);
        parameters.put("filterValue", filterValue);
        parameters.put("columnName", columnName);
        parameters.put("dataProviderCodes", dataProviderCodes);
        parameters.put(EXPORT_CSV, exportCsv);
        parameters.put(EXPORT_PARQUET, exportParquet);
        parameters.put("includeAttachments", includeAttachments);
        parameters.put("userId", userId);
        parameters.put("preparationCode", preparationCode);

        String dataflowName = null;
        try{
            dataflowName = dataFlowControllerZuul.findDataflowNameById(dataflowId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataflow name for dataflowId {} ", dataflowId, e);
        }

        String datasetName = null;
        try{
            datasetName = dataSetMetabaseControllerZuul.findDatasetNameById(datasetId);
        }
        catch (Exception e) {
            LOG.error("Error when trying to receive dataset name for datasetId {} ", datasetId, e);
        }

        JobStatusEnum statusToInsert;
        if(StringUtils.isNotBlank(preparationCode)) {
            statusToInsert = jobService.checkEligibilityOfPreparationJob(JobTypeEnum.FILE_EXPORT.toString(),  datasetId, preparationCode);

        }
        else {
            statusToInsert = jobService.checkEligibilityOfJob(JobTypeEnum.FILE_EXPORT.toString(), dataflowId, providerId, Arrays.asList(datasetId), false, null);
        }
        LOG.info("Adding file export job for dataflowId={}, datasetId={}, providerId={}, tableSchemaId={} and creator={} with status {}", dataflowId, datasetId, providerId, tableSchemaId, SecurityContextHolder.getContext().getAuthentication().getName(), statusToInsert.getValue());
        Long jobId = jobService.addJob(dataflowId, providerId, datasetId, parameters, JobTypeEnum.FILE_EXPORT, statusToInsert, false, null, dataflowName, datasetName, preparationCode);
        LOG.info("Successfully added file export job for dataflowId={}, datasetId={}, preparationCode={}, providerId={}, tableSchemaId={} and creator={} with status {}", dataflowId, datasetId, preparationCode, providerId, tableSchemaId, SecurityContextHolder.getContext().getAuthentication().getName(), statusToInsert.getValue());
        return jobId;
    }

    /**
     * Updates job's status
     */
    @PostMapping(value = "/private/updateJobStatus/{id}/{status}")
    public void updateJobStatus(@PathVariable("id") Long jobId, @PathVariable("status") JobStatusEnum status){
        try {
            LOG.info("Updating job with id {} to status {}", jobId, status.getValue());
            jobService.updateJobStatus(jobId, status);
        } catch (Exception e){
            LOG.error("Unexpected error! Could not update job to in progress for id {} and status {}.", jobId, status.getValue(), e);
            throw e;
        }
    }

    @PostMapping(value = "/private/updateFmeJobId/{jobId}/{fmeJobId}")
    public void updateFmeJobId(@PathVariable("jobId") Long jobId, @PathVariable("fmeJobId") String fmeJobId) {
        jobService.updateFmeJobId(jobId,fmeJobId);
    }

    /**
     * Saves job
     * @param jobVO
     * @return
     */
    @Override
    @PostMapping(value = "/private/saveJob")
    public JobVO save(@RequestBody JobVO jobVO) {
       return jobService.save(jobVO);
    }

    /**
     *
     * @param jobType
     * @param release
     * @param dataflowId
     * @param dataProviderId
     * @param datasets
     * @return
     */
    @Override
    @GetMapping(value = "/checkEligibility")
    @PreAuthorize("isAuthenticated()")
    public JobStatusEnum checkEligibilityOfJob(@RequestParam("jobType") String jobType,
                                               @RequestParam("release") boolean release,
                                               @RequestParam("dataflowId") Long dataflowId,
                                               @RequestParam(value="dataProviderID", required = false) Long dataProviderId,
                                               @RequestParam("datasets") List<Long> datasets,
                                               @RequestParam(value="excludeCallerJobId", required = false) Long excludeCallerJobId) {
        return jobService.checkEligibilityOfJob(jobType, dataflowId, dataProviderId, datasets, release, excludeCallerJobId);
    }

    /**
     * Finds job by id
     * @param jobId
     * @return
     */
    @GetMapping(value = "/findJobById/{jobId}")
    @PreAuthorize("isAuthenticated()")
    public JobVO findJobById(@PathVariable("jobId") Long jobId) {
        return jobService.findById(jobId);
    }

    @GetMapping(value = "/findJobByFmeJobId/{fmeJobId}")
    @PreAuthorize("isAuthenticated()")
    public JobVO findJobByFmeJobId(String fmeJobId) {
        return jobService.findByFmeJobId(fmeJobId);
    }

    /**
     * Update job, process and task status
     *
     * @param jobId the job id
     * @param jobStatus the job's status
     * @param processStatus the process's status
     * @return
     */
    @PostMapping(value = "/private/updateJobAndProcess/{id}")
    public void updateJobAndProcess(@PathVariable("id") Long jobId, @RequestParam(value = "jobStatus") JobStatusEnum jobStatus,
                                  @RequestParam(value = "processStatus") ProcessStatusEnum processStatus){
        try {
            jobService.updateJobAndProcess(jobId, jobStatus, processStatus);
        }
        catch (Exception e){
            LOG.error("Could not update job and process for job id {} with jobStatus {} and processStatus {}", jobId, jobStatus.getValue(), processStatus.toString(), e);
            throw e;
        }
    }

    /**
     * Cancels job
     * @param jobId
     */
    @Override
    @PreAuthorize("hasAnyRole('ADMIN') OR secondLevelAuthorize(#dataflowId,'DATAFLOW_STEWARD','DATAFLOW_CUSTODIAN','DATAFLOW_LEAD_REPORTER') OR secondLevelAuthorize(#datasetId,'DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','DATASCHEMA_EDITOR_READ','EUDATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD')")
    @PutMapping(value = "/cancelJob/{jobId}")
    public void cancelJob(@PathVariable("jobId") Long jobId, @RequestParam(value = "dataflowId") Long dataflowId, @RequestParam(value = "datasetId", required = false) Long datasetId,
                          @RequestParam(value="jobInfo", required = false) JobInfoEnum jobInfo, @RequestParam(value="jobShouldFail", required = false) Boolean jobShouldFail) throws Exception {
        // The roles were checked on dataflowId/datasetId, so the job must belong to them
        JobVO job = jobService.findById(jobId);
        if (job == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, String.format("Job %s not found", jobId));
        }
        if (!isJobOf(job, dataflowId, datasetId)) {
            LOG.error("Job {} does not belong to dataflowId {} and datasetId {}. Cancel refused", jobId, dataflowId, datasetId);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    String.format("Job %s does not belong to dataflow %s and dataset %s", jobId, dataflowId, datasetId));
        }
        try {
            jobService.cancelJob(jobId, jobInfo, jobShouldFail);
        } catch (Exception e) {
            LOG.error("Error while cancelling job with id {}, error is {}", jobId, e.getMessage());
            throw e;
        }
    }

    /**
     * Whether the job belongs to the dataflow and, if sent, the dataset the caller was authorized on.
     * Release jobs have no dataset: then the dataset must be of the job's dataflow and provider.
     */
    private boolean isJobOf(JobVO job, Long dataflowId, Long datasetId) {
        if (!Objects.equals(dataflowId, job.getDataflowId())) {
            return false;
        }
        if (datasetId == null) {
            return true;
        }
        if (job.getDatasetId() != null) {
            return datasetId.equals(job.getDatasetId());
        }
        DataSetMetabaseVO dataset = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
        return dataset != null && Objects.equals(job.getDataflowId(), dataset.getDataflowId())
                && Objects.equals(job.getProviderId(), dataset.getDataProviderId());
    }

    /**
     * Updates job info value
     * @param jobId
     * @param jobInfo
     * @param lineNumber
     */
    @Override
    @PostMapping(value = "/private/updateJobInfo/{jobId}")
    public void updateJobInfo(@PathVariable("jobId") Long jobId,  @RequestParam(value = "jobInfo") JobInfoEnum jobInfo,
                              @RequestParam(value = "lineNumber", required = false) Integer lineNumber){
        try {
            jobService.updateJobInfo(jobId, jobInfo, lineNumber, true);
        } catch (Exception e) {
            LOG.error("Error while updating job info for jobId {} and jobInfo {}", jobId, jobInfo.getValue(lineNumber), e);
            throw e;
        }
    }

    /**
     * Update the fmeCallback job parameter
     *
     * @param fmeJobId the fme job id
     * @param fmeCallback true or false
     * @return
     */
    @Override
    @PostMapping(value = "/private/updateFmeCallbackJobParameter/{fmeJobId}")
    public void updateFmeCallbackJobParameter(@PathVariable("fmeJobId") String fmeJobId, @RequestParam(value = "fmeCallback") Boolean fmeCallback){
        jobService.updateFmeCallbackJobParameter(fmeJobId, fmeCallback);
    }

    @Override
    @GetMapping(value = "/pollForJobStatus/{jobId}")
    @PreAuthorize("secondLevelAuthorize(#datasetId,'DATASET_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASCHEMA_STEWARD','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','TESTDATASET_STEWARD','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','REFERENCEDATASET_STEWARD') OR checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT') OR hasAnyRole('ADMIN')")
    public Map<String, Object> pollForJobStatus(@PathVariable("jobId") Long jobId,
                                                @ApiParam(type = "Long", value = "Dataset id",
                                                        example = "0") @RequestParam("datasetId") Long datasetId,
                                                @ApiParam(type = "Long", value = "Dataflow id",
                                                        example = "0") @RequestParam("dataflowId") Long dataflowId,
                                                @ApiParam(type = "Long", value = "Provider id",
                                                        example = "0") @RequestParam(value = "providerId", required = false) Long providerId){
        Map<String, Object> result = new HashMap<>();

        try {
            JobVO job = jobService.findById(jobId);
            if (job == null) {
                LOG.error("No job found for jobId {}", jobId);
                result.put("error", "Could not find job with id " + jobId);
            }
            else {
                result.put("status", job.getJobStatus().getValue());
                if(StringUtils.isNotBlank(job.getJobInfo())){
                    result.put("info", job.getJobInfo());
                }
                if (job.getJobType() == JobTypeEnum.FILE_EXPORT && job.getJobStatus() == JobStatusEnum.FINISHED) {
                    String downloadUrl = "/orchestrator/jobs/downloadEtlExportedFile/" + jobId + "?datasetId=" + datasetId + "&dataflowId=" + dataflowId;
                    if(providerId != null){
                        downloadUrl+= "&providerId=" + providerId;
                    }
                    result.put("downloadUrl", downloadUrl);
                }
            }
        }
        catch (Exception e){
            LOG.error("Unexpected error! There was an error when polling for status of jobId {}", jobId, e);
            result.put("error", "There was an error when polling for status of job " + jobId);
        }
        finally {
            return result;
        }


    }

    @Override
    @GetMapping(value = "/downloadEtlExportedFile/{jobId}")
    @PreAuthorize("checkApiKey(#dataflowId,#providerId,#datasetId,'DATASET_STEWARD','DATASCHEMA_STEWARD','EUDATASET_STEWARD','DATACOLLECTION_STEWARD','DATASET_LEAD_REPORTER','DATASET_REPORTER_WRITE','DATASET_REPORTER_READ','DATASCHEMA_CUSTODIAN','DATASCHEMA_EDITOR_WRITE','EUDATASET_CUSTODIAN','DATACOLLECTION_CUSTODIAN','DATASET_CUSTODIAN','DATASET_NATIONAL_COORDINATOR','REFERENCEDATASET_CUSTODIAN','REFERENCEDATASET_LEAD_REPORTER','TESTDATASET_STEWARD','TESTDATASET_CUSTODIAN','TESTDATASET_STEWARD_SUPPORT','DATASET_OBSERVER','DATASET_STEWARD_SUPPORT','EUDATASET_OBSERVER','EUDATASET_STEWARD_SUPPORT','DATACOLLECTION_OBSERVER','DATACOLLECTION_STEWARD_SUPPORT','REFERENCEDATASET_OBSERVER','REFERENCEDATASET_STEWARD_SUPPORT')")
    public void downloadEtlExportedFile(@PathVariable("jobId") Long jobId,
                                        @ApiParam(type = "Long", value = "Dataset id",
                                                example = "0") @RequestParam("datasetId") Long datasetId,
                                        @ApiParam(type = "Long", value = "Dataflow id",
                                                example = "0") @RequestParam("dataflowId") Long dataflowId,
                                        @ApiParam(type = "Long", value = "Provider id",
                                                example = "0") @RequestParam(value = "providerId", required = false) Long providerId,
                                        @ApiParam(value = "response") HttpServletResponse response) throws Exception {

        String fileName = null;
        try {
            JobVO job = jobService.findById(jobId);
            if(job.getParameters().get(EXPORT_CSV) != null && BooleanUtils.isTrue((Boolean) job.getParameters().get(EXPORT_CSV))){
                fileName = String.format(FILE_PATTERN_NAME_V4, jobId) + ".zip";
            } else if (job.getParameters().get(EXPORT_PARQUET) != null && BooleanUtils.isTrue((Boolean) job.getParameters().get("exportParquet"))) {
                fileName = String.format(FILE_PATTERN_NAME_V5, jobId) + ".zip";
            }
            else{
                fileName = String.format(FILE_PATTERN_NAME_V2, jobId) + ".zip";
            }
            LOG.info("Downloading file generated from etl export for jobId {} and preparation code {}", jobId, job.getPreparationCode());
            File file = jobService.downloadEtlExportedFile(job, fileName);
            LOG.info("Successfully downloaded file generated from etl export for jobId {}", jobId);
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + fileName);

            UtilityClass.copyFromInToOutAndDelete(jobId, response, file, fileName);
        }
        catch (Exception e) {
            LOG.error("Unexpected error! Error downloading file {} from etl export for jobId {} Message: {}", fileName, jobId, e.getMessage());
            throw e;
        }
    }


    /**
     * Sends a fme import failed notification
     *
     * @param jobVO the job object
     * @return
     */
    @Override
    @PostMapping(value = "/private/sendFmeImportFailedNotification")
    public void sendFmeImportFailedNotification(@RequestBody JobVO jobVO){
        jobUtils.sendKafkaImportNotification(jobVO, EventType.FME_IMPORT_JOB_FAILED_EVENT, "Fme job failed");
        LOG.info("Sent notification FME_IMPORT_JOB_FAILED_EVENT for jobId {} and fmeJobId {}", jobVO.getId(), jobVO.getFmeJobId());
    }

    /**
     * Sends a fme import failed no file returned notification
     *
     * @param jobVO the job object
     * @return
     */
    @Override
    @PostMapping(value = "/private/sendFmeImportFailedNoFileReturnedNotification")
    public void sendFmeImportFailedNoFileReturnedNotification(@RequestBody JobVO jobVO) {
        jobUtils.sendKafkaImportNotification(jobVO, EventType.FME_IMPORT_JOB_FAILED_EVENT_NO_FILE_RETURNED, "Fme did not returned a file");
        jobService.updateJobInfo(jobVO.getId(), JobInfoEnum.ERROR_NO_FILE_RETURNED_FROM_FME, null, true);
        LOG.info("Sent notification FME_IMPORT_JOB_FAILED_EVENT_NO_FILE_RETURNED for jobId {} and fmeJobId {}", jobVO.getId(), jobVO.getFmeJobId());
    }

    /**
     * Finds provider id by job id
     * @param jobId
     * @return
     */
    @GetMapping(value = "/findProviderIdById/{jobId}")
    @PreAuthorize("isAuthenticated()")
    public Long findProviderIdById(@PathVariable("jobId") Long jobId) {
        return jobService.findProviderIdById(jobId);
    }

    /**
     * Retrieves the status of a job
     *
     * @param jobId the job id
     * @return
     */
    @Override
    @PreAuthorize("isAuthenticated()")
    @GetMapping(value = "/getJobStatusByJobId/{jobId}")
    public JobStatusEnum getJobStatusByJobId(@PathVariable("jobId") Long jobId){
        try{
            JobVO job = jobService.findById(jobId);
            return job.getJobStatus();
        }
        catch(Exception e){
            LOG.error("Could not retrieve status for jobId {}", jobId);
            throw e;
        }
    }

    /**
     * fails stuck queued import job
     *
     * @param jobId the job id
     * @param error the error
     * @return
     */
    @Override
    @PreAuthorize("isAuthenticated()")
    @PostMapping(value = "/handleStuckImportJob/{jobId}")
    public void handleStuckImportJob(@PathVariable("jobId") Long jobId, @RequestBody String error) throws Exception {
        try{
            LOG.info("Import job {} is stuck in status QUEUED with error: {}", jobId, error);
            JobVO job = findJobById(jobId);
            if (job == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, String.format("Job %s not found", jobId));
            }
            // only the user whose upload failed (the import's creator) or an admin can fail the import
            String username = SecurityContextHolder.getContext().getAuthentication().getName();
            boolean isAdmin = SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                    .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
            if (!isAdmin && !Objects.equals(username, job.getCreatorUsername())) {
                LOG.error("User {} is not the creator of import job {}. Stuck import handling refused", username, jobId);
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, String.format("Job %s was not created by the current user", jobId));
            }
            if(!job.getJobStatus().equals(JobStatusEnum.QUEUED) || !job.getJobType().equals(JobTypeEnum.IMPORT)){
                throw new Exception("Wrong type or status of job");
            }
            updateJobStatus(jobId, JobStatusEnum.FAILED);
            updateJobInfo(jobId, JobInfoEnum.ERROR_COULD_NOT_UPLOAD_FILE_TO_PUBLIC_S3, null);
        }
        catch (Exception e){
            LOG.error("Could not handle stuck import job with id {} and error {} ", jobId, error);
            throw e;
        }
    }

    @Override
    @PreAuthorize("isAuthenticated()")
    @GetMapping(value = "/canceledValidationTasks/{jobId}")
    public JobCanceledValidationTasksVO findCanceledValidationTasksByJobId(
            @PathVariable("jobId") Long jobId,
            @RequestParam(value = "pageNum", defaultValue = "0", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10", required = false) Integer pageSize,
            @RequestParam(value = "asc", defaultValue = "true", required = false) boolean asc,
            @RequestParam(value = "sortedColumn", defaultValue = "ruleCode", required = false) String sortedColumn) {

        JobVO job = jobService.findById(jobId);
        JobHistoryVO jobHistory = null;

        // If no JobVO, look in JobHistory
        if (job == null) {
            List<JobHistoryVO> jobHistories = jobHistoryService.getJobHistory(jobId);
            if (jobHistories == null || jobHistories.isEmpty()) {
                LOG.warn(String.format(EEAErrorMessage.JOB_NOT_FOUND, jobId));
                return new JobCanceledValidationTasksVO(Collections.emptyList(), 0L, 0L, 0L);
            }
            jobHistory = jobHistories.get(0);
        }

        JobTypeEnum jobType = (job != null) ? job.getJobType() : jobHistory.getJobType();
        if (jobType != JobTypeEnum.VALIDATION && jobType != JobTypeEnum.RELEASE) {
            LOG.info("Job type is not VALIDATION or RELEASE for jobId {}", jobId);
            return new JobCanceledValidationTasksVO(Collections.emptyList(), 0L, 0L, 0L);
        }

        // If RELEASE, get validationJobId
        if (jobType == JobTypeEnum.RELEASE) {
            Map<String, Object> parameters = (job != null) ? job.getParameters() : jobHistory.getParameters();
            if (parameters != null && parameters.containsKey("validationJobId")) {
                Object validationJobIdObj = parameters.get("validationJobId");
                if (validationJobIdObj instanceof Number) {
                    jobId = ((Number) validationJobIdObj).longValue();
                } else {
                    LOG.warn("Invalid validationJobId type in parameters for jobId {}", jobId);
                    return new JobCanceledValidationTasksVO(Collections.emptyList(), 0L, 0L, 0L);
                }
            } else {
                LOG.warn("validationJobId parameter not found in job parameters for jobId {}", jobId);
                return new JobCanceledValidationTasksVO(Collections.emptyList(), 0L, 0L, 0L);
            }
        }

        // Retrieve all process IDs for the job
        List<String> processIds = jobProcessServiceImpl.findProcessesByJobId(jobId);
        if (processIds == null || processIds.isEmpty()) {
            LOG.info("No processes found for jobId {}", jobId);
            return new JobCanceledValidationTasksVO(Collections.emptyList(), 0L, 0L, 0L);
        }


        JobCanceledValidationTasksVO canceledValidationTasksResponseVO =
                processControllerZuul.findTasksByProcessIdsAndStatus(processIds, pageNum, pageSize);


        List<JobCanceledValidationTaskVO> canceledTasks = canceledValidationTasksResponseVO.getTasksList();
        switch (sortedColumn) {
            case "taskId":
                canceledTasks.sort(Comparator.comparing(JobCanceledValidationTaskVO::getTaskId));
                break;
            case "ruleCode":
                canceledTasks.sort(Comparator.comparing(
                        JobCanceledValidationTaskVO::getRuleCode,
                        Comparator.nullsFirst(String::compareTo)));
                break;
            case "ruleLevelError":
                canceledTasks.sort(Comparator.comparing(
                        JobCanceledValidationTaskVO::getRuleLevelError,
                        Comparator.nullsFirst(String::compareTo)));
                break;
            default:
                // No specific column -> no sorting
                break;
        }
        if (!asc) {
            Collections.reverse(canceledTasks);
        }


        long totalRecords = canceledValidationTasksResponseVO.getTotalRecords() == null ? 0 : canceledValidationTasksResponseVO.getTotalRecords();
        long filteredRecords = canceledTasks.size();
        long alreadyFetched = (long) pageNum * pageSize + filteredRecords;
        long remainingTasks = totalRecords - alreadyFetched;
        if (remainingTasks < 0) {
            remainingTasks = 0;
        }

        JobCanceledValidationTasksVO jobCanceledValidationTasksVO = new JobCanceledValidationTasksVO(
                canceledTasks,
                totalRecords,
                filteredRecords,
                remainingTasks
        );

        LOG.info("Returning {} canceled validation tasks for jobId {} (page {}/{}, sortedColumn={}, asc={})",
                canceledTasks.size(), jobId, pageNum, pageSize, sortedColumn, asc);

        return jobCanceledValidationTasksVO;
    }


    @Override
    @GetMapping(value = "/private/isSilentRelease/{processId}")
    public Boolean isSilentRelease(@PathVariable("processId") String processId) {
        Long jobId = jobProcessService.findJobIdByProcessId(processId);
        if(jobId != null){
            JobVO jobVO = jobService.findById(jobId);
            if (jobVO != null) {
                Map<String, Object> parameters = jobVO.getParameters();
                if(parameters.containsKey("silentRelease")){
                    return (Boolean) parameters.get("silentRelease");
                }
            }
        }
        return false;
    }

    /*
     * restarts import job if possible
     *
     * @param jobId the job id
     * @return
     */
    @Override
    @PreAuthorize("hasAnyRole('ADMIN')")
    @PostMapping(value = "/restartImportJob/{jobId}")
    public void restartImportJob(@PathVariable("jobId") Long jobId,
                                 @RequestParam(value = "sendRestartNotification", defaultValue = "true", required = false) Boolean sendRestartNotification){
        try{
            jobService.restartImportJob(jobId, sendRestartNotification);
        }
        catch (Exception e){
            LOG.error("Could not restart import job with jobId {} Error: {}", jobId, e.getMessage());
            throw e;
        }
    }

    @GetMapping(value = "/statistics", produces = MediaType.APPLICATION_JSON_VALUE)
    public String getJobsStatistics() {
        return jobHistoryService.getJobStatsForYesterday();
    }

    @Override
    @GetMapping(value = "/private/findActiveJobsRelatedToADatasetId/{datasetId}")
    public List<JobVO> findActiveJobsRelatedToADatasetId(@PathVariable("datasetId") Long datasetId,
                                                         @RequestParam(value = "dataflowId", required = false) Long dataflowId,
                                                         @RequestParam(value = "providerId", required = false) Long providerId,
                                                         @RequestParam(value = "preparationCode", required = false) String preparationCode) {
        try {
            return jobService.findActiveJobsRelatedToADatasetId(datasetId, preparationCode, dataflowId, providerId);
        }
        catch (Exception e){
            LOG.error("Could not retrieve active jobs for dataflowId {} datasetId {} preparationCode {} and providerId {} Error: {}", dataflowId, datasetId, preparationCode, providerId, e.getMessage());
            throw e;
        }
    }

    /**
     * Updates job status and info value
     * @param jobId
     * @param jobStatus
     * @param jobInfo
     * @param lineNumber
     */
    @Override
    @PostMapping(value = "/private/updateJobStatusAndInfo/{jobId}")
    public void updateJobStatusAndInfo(@PathVariable("jobId") Long jobId, @RequestParam(value = "jobStatus") JobStatusEnum jobStatus, @RequestParam(value = "jobInfo") JobInfoEnum jobInfo,
                                       @RequestParam(value = "lineNumber", required = false) Integer lineNumber){
        try {
            jobService.updateJobStatus(jobId, jobStatus);
            jobService.updateJobInfo(jobId, jobInfo, lineNumber, true);
        } catch (Exception e) {
            LOG.error("Error while updating job status and info for jobId {} jobStatus and jobInfo {}", jobId, jobStatus, jobInfo.getValue(lineNumber), e);
            throw e;
        }
    }

    /**
     *
     * @param jobType
     * @param datasetId
     * @param preparationCode
     * @return
     */
    @Override
    @GetMapping(value = "/checkEligibilityForPreparation")
    @PreAuthorize("isAuthenticated()")
    public JobStatusEnum checkEligibilityOfPreparationJob(@RequestParam("jobType") String jobType, @RequestParam("datasetId") Long datasetId, @RequestParam("preparationCode") String preparationCode) {

        return jobService.checkEligibilityOfPreparationJob(
                jobType,
                datasetId,
                preparationCode);
    }
}






