/*
 *
 */
package org.eea.dataset.service.helper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opencsv.CSVWriter;
import feign.FeignException;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.commons.io.input.BoundedReader;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.bson.types.ObjectId;
import org.eea.datalake.service.DremioHelperService;
import org.eea.datalake.service.S3ConvertService;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.SpatialDataHandling;
import org.eea.datalake.service.impl.S3HelperImpl;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.dataset.exception.InvalidFileException;
import org.eea.dataset.mapper.DataSetMetabaseMapper;
import org.eea.dataset.persistence.data.domain.*;
import org.eea.dataset.persistence.data.repository.*;
import org.eea.dataset.persistence.metabase.domain.DataSetMetabase;
import org.eea.dataset.persistence.metabase.domain.DesignDataset;
import org.eea.dataset.persistence.metabase.domain.PartitionDataSetMetabase;
import org.eea.dataset.persistence.metabase.domain.Task;
import org.eea.dataset.persistence.metabase.repository.DataSetMetabaseRepository;
import org.eea.dataset.persistence.metabase.repository.DesignDatasetRepository;
import org.eea.dataset.persistence.metabase.repository.PartitionDataSetMetabaseRepository;
import org.eea.dataset.persistence.metabase.repository.TaskRepository;
import org.eea.dataset.persistence.schemas.domain.DataSetSchema;
import org.eea.dataset.persistence.schemas.domain.FieldSchema;
import org.eea.dataset.persistence.schemas.domain.RecordSchema;
import org.eea.dataset.persistence.schemas.domain.TableSchema;
import org.eea.dataset.persistence.schemas.repository.SchemasRepository;
import org.eea.dataset.service.DatasetMetabaseService;
import org.eea.dataset.service.DatasetSchemaService;
import org.eea.dataset.service.DatasetService;
import org.eea.dataset.service.DatasetTableService;
import org.eea.dataset.service.ParquetConverterService;
import org.eea.dataset.service.ReleaseFieldLimitWarningComponent;
import org.eea.dataset.service.file.BoundedZipInputStream;
import org.eea.dataset.service.file.CSVSegmentedReaderStrategy;
import org.eea.dataset.service.file.FileCommonUtils;
import org.eea.dataset.service.file.interfaces.IFileExportContext;
import org.eea.dataset.service.file.interfaces.IFileExportFactory;
import org.eea.dataset.service.file.interfaces.IFileParseContext;
import org.eea.dataset.service.file.interfaces.IFileParserFactory;
import org.eea.dataset.util.DataLakeDataRetrieverUtils;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataflow.IntegrationController.IntegrationControllerZuul;
import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobProcessController.JobProcessControllerZuul;
import org.eea.interfaces.controller.recordstore.ProcessController;
import org.eea.interfaces.controller.recordstore.RecordStoreController.RecordStoreControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataflow.RepresentativeVO;
import org.eea.interfaces.vo.dataflow.enums.IntegrationOperationTypeEnum;
import org.eea.interfaces.vo.dataflow.enums.TypeDataflowEnum;
import org.eea.interfaces.vo.dataflow.integration.IntegrationParams;
import org.eea.interfaces.vo.dataset.*;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.DatasetRunningStatusEnum;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.enums.ErrorTypeEnum;
import org.eea.interfaces.vo.dataset.enums.FileTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaIdNameVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.integration.IntegrationVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.metabase.TaskType;
import org.eea.interfaces.vo.orchestrator.JobProcessVO;
import org.eea.interfaces.vo.orchestrator.enums.JobInfoEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.recordstore.ConnectionDataVO;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessTypeEnum;
import org.eea.kafka.domain.EEAEventVO;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.domain.NotificationVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.service.LockService;
import org.eea.multitenancy.DatasetId;
import org.eea.multitenancy.TenantResolver;
import org.eea.thread.EEADelegatingSecurityContextExecutorService;
import org.eea.utils.LiteralConstants;
import org.eea.utils.UtilityClass;
import org.locationtech.jts.io.ParseException;
import org.mozilla.universalchardet.UniversalDetector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.rowset.SqlRowSet;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.model.S3Object;

import javax.annotation.PostConstruct;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.*;

import static org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum.REFERENCE;
import static org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum.REPORTING;
import static org.eea.interfaces.vo.dataset.enums.FileTypeEnum.CSV;
import static org.eea.utils.LiteralConstants.*;

/**
 * The Class FileTreatmentHelper.
 */
@Component
@Import({org.eea.datalake.service.impl.S3ServiceImpl.class, S3HelperImpl.class})
public class FileTreatmentHelper implements DisposableBean {

    /**
     * The Constant LOG.
     */
    private static final Logger LOG = LoggerFactory.getLogger(FileTreatmentHelper.class);

    /**
     * The Constant USER: {@value}.
     */
    private static final String USER = "root";

    /**
     * The Constant FILE_PUBLIC_DATASET_PATTERN_NAME.
     */
    private static final String FILE_PUBLIC_DATASET_PATTERN_NAME = "%s-%s";

    private static final String FILE_EXPORT_LIMIT = "100000";

    /**
     * The import executor service.
     */
    private ExecutorService importExecutorService;

    /**
     * The max running tasks.
     */
    // @Value("${dataset.task.parallelism}")
    private int maxRunningTasks = 4;

    private Boolean enableTaskBasedAsynchronousImport = true;

    private int defaultImportProcessPriority = 20;


    /**
     * The import path.
     */
    @Value("${importPath}")
    private String importPath;

    /** The max number of entries in an imported ZIP file (same limits as the big-data import). */
    @Value("${dataset.import.zip.max-entries:100000}")
    private int zipMaxEntries = 100000;

    /** The max unzipped size of one file in an imported ZIP file (5 GB). */
    @Value("${dataset.import.zip.max-entry-bytes:5368709120}")
    private long zipMaxEntryBytes = 5368709120L;

    /** The max unzipped size of an imported ZIP file (5 GB). */
    @Value("${dataset.import.zip.max-total-bytes:5368709120}")
    private long zipMaxTotalBytes = 5368709120L;

    /**
     * The field max length.
     */
    @Value("${dataset.fieldMaxLength}")
    private int fieldMaxLength;

    /**
     * The dataset service.
     */
    @Autowired
    @Qualifier("proxyDatasetService")
    private DatasetService datasetService;

    /**
     * The lock service.
     */
    @Autowired
    private LockService lockService;

    /**
     * The integration controller.
     */
    @Autowired
    private IntegrationControllerZuul integrationController;

    /**
     * The kafka sender utils.
     */
    @Autowired
    private KafkaSenderUtils kafkaSenderUtils;

    /**
     * The dataset metabase service.
     */
    @Autowired
    private DatasetMetabaseService datasetMetabaseService;

    /**
     * The record repository.
     */
    @Autowired
    private RecordRepository recordRepository;

    /**
     * The table repository.
     */
    @Autowired
    private TableRepository tableRepository;

    /**
     * The path public file.
     */
    @Value("${pathPublicFile}")
    private String pathPublicFile;

    /**
     * The path export DL.
     */
    @Value("${exportDLPath}")
    private String exportDLPath;

    /**
     * The delimiter.
     */
    @Value("${loadDataDelimiter}")
    private char loadDataDelimiter;

    /**
     * The file export factory.
     */
    @Autowired
    private IFileExportFactory fileExportFactory;

    /**
     * The schemas repository.
     */
    @Autowired
    private SchemasRepository schemasRepository;

    /**
     * The attachment repository.
     */
    @Autowired
    private AttachmentRepository attachmentRepository;

    /**
     * The dataset repository.
     */
    @Autowired
    private DatasetRepository datasetRepository;

    /**
     * The representative controller zuul.
     */
    @Autowired
    private RepresentativeControllerZuul representativeControllerZuul;

    @Autowired
    private ProcessController.ProcessControllerZuul processControllerZuul;


    /**
     * The partition data set metabase repository.
     */
    @Autowired
    private PartitionDataSetMetabaseRepository partitionDataSetMetabaseRepository;

    /**
     * The file parser factory.
     */
    @Autowired
    private IFileParserFactory fileParserFactory;

    /**
     * The record store controller zuul.
     */
    @Autowired
    private RecordStoreControllerZuul recordStoreControllerZuul;

    /**
     * The design dataset repository.
     */
    @Autowired
    private DesignDatasetRepository designDatasetRepository;

    /**
     * The data set metabase repository.
     */
    @Autowired
    private DataSetMetabaseRepository dataSetMetabaseRepository;

    /**
     * The dataflow controller zuul.
     */
    @Autowired
    private DataFlowControllerZuul dataflowControllerZuul;

    /**
     * The field repository.
     */
    @Autowired
    private FieldRepository fieldRepository;

    @Autowired
    private TaskRepository taskRepository;


    private Map<String, Object> processesMap;

    @Autowired
    private CSVSegmentedReaderStrategy csvSegmentedReaderStrategy;

    /** The job process controller */
    @Autowired
    private JobProcessControllerZuul jobProcessControllerZuul;

    /** The job controller zuul */
    @Autowired
    private JobControllerZuul jobControllerZuul;

    /** The big data dataset service */
    @Autowired
    private S3Helper s3Helper;

    /** The S3 convert service */
    @Autowired
    private S3ConvertService s3ConvertService;

    @Autowired
    private DremioHelperService dremioHelperService;

    @Autowired
    private DatasetSchemaService datasetSchemaService;

    @Autowired
    private S3Service s3Service;

    @Autowired
    @Qualifier("dremioJdbcTemplate")
    JdbcTemplate dremioJdbcTemplate;

    @Autowired
    private DatasetTableService datasetTableService;

    @Autowired
    private ParquetConverterService parquetConverterService;

    @Autowired
    private DataSetMetabaseMapper dataSetMetabaseMapper;

    @Value(value = "${maximum.spatial.field.size}")
    private Long maximumSpatialFieldSize;

    @Autowired
    private ReleaseFieldLimitWarningComponent releaseFieldLimitWarningComponent;

    @Autowired
    private SpatialDataHandling spatialDataHandling;

    /** File types the internal import can actually process (ZIP entries are filtered to CSV). */
    private static final Set<String> SUPPORTED_IMPORT_TYPES = Set.of("csv", "zip", "xlsx");

    /** Maximum number of characters read from the header of a CSV file. */
    static final int MAX_HEADER_LENGTH = 1_000_000;


    /**
     * Initialize the executor service.
     */
    @PostConstruct
    private void init() {
        processesMap = new ConcurrentHashMap<>();
        importExecutorService = new EEADelegatingSecurityContextExecutorService(
                Executors.newFixedThreadPool(maxRunningTasks));
        importExecutorService.submit(() -> LOG.info("initializer import executor service"));

    }

    /**
     * Destroy.
     *
     * @throws Exception the exception
     */
    @Override
    public void destroy() throws Exception {
        if (null != importExecutorService) {
            this.importExecutorService.shutdown();
        }
    }

    public List<ImportedFilesDirectoriesVO> listImportedFiles(Long datasetId) throws EEAException {
        File datasetFolder = new File(importPath, datasetId.toString());
        LOG.info("Listing files for datasetId: {} and dataset folder path: {}", datasetId, datasetFolder.getAbsolutePath());

        if (!datasetFolder.exists() || !datasetFolder.isDirectory()) {
            LOG.error("No import directory found for datasetId {} under path {}", datasetId, datasetFolder.getAbsolutePath());
            throw new EEAException(String.format(EEAErrorMessage.IMPORT_DIRECTORY_NOT_FOUND, datasetId, datasetFolder.getAbsolutePath()));
        }

        List<ImportedFilesDirectoriesVO> importedFiles = new ArrayList<>();

        try (Stream<Path> paths = Files.list(datasetFolder.toPath())) {
            // convert Stream<Path> to List<Path> first to safely iterate
            List<Path> pathList = paths.collect(Collectors.toList());

            for (Path path : pathList) {
                try {
                    BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
                    long javaSize = Files.size(path);

                    // make sure its a file a not a directory or a symbolic link before putting it at the return list
                    if (Files.isRegularFile(path)) {
                        ImportedFilesDirectoriesVO fileInfo = new ImportedFilesDirectoriesVO();
                        fileInfo.setFileName(path.getFileName().toString());
                        fileInfo.setFileSize(formatFileSize(javaSize)); // make size human readable
                        fileInfo.setCreationDate(formatDate(attrs.lastModifiedTime().toMillis())); // make date human readable
                        fileInfo.setCreationDateTimestamp(attrs.creationTime().toMillis()); // this one can be used for sorting
                        fileInfo.setLastModifiedTime(attrs.lastModifiedTime().toMillis()); // this one can be used for sorting
                        importedFiles.add(fileInfo);
                    }
                } catch (IOException e) {
                    LOG.warn("  Failed to read attributes for path {}", path, e);
                }
            }

        } catch (IOException e) {
            LOG.error("Error listing files in dataset folder {}", datasetFolder.getAbsolutePath(), e);
            throw new EEAException(String.format(EEAErrorMessage.IMPORT_DIRECTORY_NOT_FOUND, datasetId, datasetFolder.getAbsolutePath()));
        }

        // sort based on creation time of the RN3 file system
        importedFiles.sort(Comparator.comparingLong(ImportedFilesDirectoriesVO::getLastModifiedTime).reversed());

        if (importedFiles.isEmpty()) {
            LOG.warn("No imported files found after filtering for datasetId {}", datasetId);
            throw new EEAException(String.format(EEAErrorMessage.IMPORT_DIRECTORY_EMPTY, datasetId));
        }

        LOG.info("Total imported files found for datasetId={} are: {}", datasetId, importedFiles.size());
        return importedFiles;
    }

    /**
     * Converts the file size from bytes to a human-readable string
     * Example: 1048576 -> 1.0 MB
     */
    private String formatFileSize(long bytes) {
        final String[] units = {"B", "KB", "MB", "GB", "TB"}; // supports up to TB although we're never going to use it (just so it doesn't come to errors)
        int unitIndex = 0;
        double size = bytes;

        while (size >= 1024 && unitIndex < units.length - 1) {
            size /= 1024;
            unitIndex++;
        }

        return String.format("%.1f %s", size, units[unitIndex]);
    }

    private String formatDate(long timestamp) {
        SimpleDateFormat dateFormat = new SimpleDateFormat("dd-MM-yyyy HH:mm");
        return dateFormat.format(new Date(timestamp));
    }

    public ResponseEntity<?> downloadImportedFile(Long dataflowId, Long datasetId, String fileName) throws EEAException {
        LOG.info("Downloading file for datasetId: {} and fileName: {}", datasetId, fileName);
        NotificationVO notificationVO = new NotificationVO();
        notificationVO.setDataflowId(dataflowId);
        notificationVO.setDatasetId(datasetId);
        notificationVO.setUser(SecurityContextHolder.getContext().getAuthentication().getName());
        notificationVO.setFileName(fileName);

        try {
            File datasetFolder = new File(importPath, datasetId.toString());
            if (!datasetFolder.exists() || !datasetFolder.isDirectory()) {
                LOG.error("No import directory found for datasetId {} under path {}", datasetId, datasetFolder.getAbsolutePath());
                throw new EEAException(String.format(EEAErrorMessage.IMPORT_DIRECTORY_NOT_FOUND, datasetId, datasetFolder.getAbsolutePath()));
            }

            // make sure file exists
            File targetFile = new File(datasetFolder, FilenameUtils.getName(fileName));
            if (!targetFile.exists() || !targetFile.isFile()) {
                LOG.error("Requested file '{}' not found for datasetId {} under path {}", fileName, datasetId, targetFile.getAbsolutePath());
                throw new EEAException(String.format(EEAErrorMessage.REQUESTED_IMPORT_FILE_NOT_FOUND, datasetId, fileName, datasetFolder.getAbsolutePath()));
            }

            LOG.info("Preparing to stream file '{}' ({} bytes)", fileName, targetFile.length());

            InputStreamResource resource = new InputStreamResource(new BufferedInputStream(new FileInputStream(targetFile)));

            // fetch MIME type like application/zip text/csv etc
            String contentType = Files.probeContentType(targetFile.toPath());
            if (contentType == null) {
                contentType = "application/octet-stream";
            }

            // Build streaming response
            HttpHeaders headers = new HttpHeaders();
            headers.add(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + targetFile.getName() + "\"");

            EventType eventType = EventType.DOWNLOAD_IMPORTED_FILE_FINISHED_EVENT;
            kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);

            return ResponseEntity.ok()
                    .headers(headers)
                    .contentType(MediaType.parseMediaType(contentType))
                    .contentLength(targetFile.length())
                    .body(resource);

        } catch (IOException e) {
            LOG.error("I/O error while streaming file '{}' for datasetId {}: {}", fileName, datasetId, e.getMessage(), e);
            EventType eventType = EventType.DOWNLOAD_IMPORTED_FILE_ERROR_EVENT;
            try { kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);
            } catch (EEAException eeaException) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, eeaException.getMessage()); }
            throw new EEAException(String.format(EEAErrorMessage.ERROR_STREAMING_IMPORTED_FILE, fileName, datasetId, e.getMessage()));
        } catch (EEAException e) {
            EventType eventType = EventType.DOWNLOAD_IMPORTED_FILE_ERROR_EVENT;
            try { kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);
            } catch (EEAException eeaException) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, eeaException.getMessage()); }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(e.getMessage());
        } catch (Exception e) {
            LOG.error("Unexpected error while streaming file '{}' for datasetId {}: {}", fileName, datasetId, e.getMessage());
            EventType eventType = EventType.DOWNLOAD_IMPORTED_FILE_ERROR_EVENT;
            try { kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);
            } catch (EEAException eeaException) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, eeaException.getMessage()); }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * Import file data.
     *
     * @param datasetId     the dataset id
     * @param tableSchemaId the table schema id
     * @param file          the file
     * @param replace       the replace
     * @param integrationId the integration id
     * @param delimiter     the delimiter
     * @param jobId         the job id
     * @throws EEAException the EEA exception
     */
    public void importFileData(Long datasetId, Long dataflowId, String tableSchemaId, MultipartFile file,
                               boolean replace, Long integrationId, String delimiter, Long jobId) throws EEAException {


        // VG-052: refuse formats with no import handler before any lock, process or data change.
        // Integrations (FME) handle their own formats, so they are not checked here.
        if (integrationId == null) {
            String extension = datasetService.getMimetype(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
            if (!SUPPORTED_IMPORT_TYPES.contains(extension)) {
                LOG.error("Import refused for datasetId {}: unsupported file type {}", datasetId, extension);
                throw new InvalidFileException(EEAErrorMessage.FILE_FORMAT);
            }
        }

        if (delimiter != null && delimiter.length() > 1) {
            LOG.error("Error when importing file data for datasetId {} and tableSchemaId {}. ReplaceData is {}. The size of the delimiter cannot be greater than 1", datasetId, tableSchemaId, replace);
            datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                    DatasetRunningStatusEnum.ERROR_IN_IMPORT);
            throw new EEAException("The size of the delimiter cannot be greater than 1");
        }

        //if there is already a process created for the import then it should be updated instead of creating a new one
        String processUUID = null;
        Boolean processExists = false;
        if(jobId != null){
            List<String> processIds = jobProcessControllerZuul.findProcessesByJobId(jobId);
            if(processIds != null && processIds.size() > 0){
                processUUID = processIds.get(0);
                processExists = true;
                LOG.info("Process with id {} already exists for import job {}", processUUID, jobId);
            }
            else{
                processUUID = UUID.randomUUID().toString();
            }
        }
        else{
            processUUID = UUID.randomUUID().toString();
        }

        Boolean defaultReleaseStatusToBeChanged = null;

        DataSetSchema schema = datasetService.getSchemaIfReportable(datasetId, tableSchemaId);
        processControllerZuul.updateProcess(datasetId, dataflowId,
                ProcessStatusEnum.IN_QUEUE, ProcessTypeEnum.IMPORT, processUUID,
                SecurityContextHolder.getContext().getAuthentication().getName(), defaultImportProcessPriority, defaultReleaseStatusToBeChanged);

        if(jobId != null && !processExists){
            JobProcessVO jobProcessVO = new JobProcessVO(null, jobId, processUUID);
            jobProcessControllerZuul.save(jobProcessVO);
        }


        if (null == schema) {
            Map<String, Object> importFileData = new HashMap<>();
            importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_FILE_DATA.getValue());
            importFileData.put(LiteralConstants.DATASETID, datasetId);
            lockService.removeLockByCriteria(importFileData);
            Map<String, Object> importBigFileData = new HashMap<>();
            importBigFileData.put(LiteralConstants.SIGNATURE,
                    LockSignature.IMPORT_BIG_FILE_DATA.getValue());
            importBigFileData.put(LiteralConstants.DATASETID, datasetId);
            lockService.removeLockByCriteria(importBigFileData);
            LOG.error("Dataset not reportable: datasetId={}, tableSchemaId={}, fileName={}",
                    datasetId, tableSchemaId, file.getOriginalFilename());
            throw new EEAException(
                    "Dataset not reportable: datasetId=" + datasetId + ", tableSchemaId=" + tableSchemaId);
        }

        // We add a lock to the Release process
        DataSetMetabaseVO datasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
        datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                DatasetRunningStatusEnum.IMPORTING);
        Map<String, Object> mapCriteria = new HashMap<>();
        mapCriteria.put("dataflowId", datasetMetabaseVO.getDataflowId());
        mapCriteria.put("dataProviderId", datasetMetabaseVO.getDataProviderId());
        if (datasetMetabaseVO.getDataProviderId() != null) {
            datasetService.createLockWithSignature(LockSignature.RELEASE_SNAPSHOTS, mapCriteria,
                    SecurityContextHolder.getContext().getAuthentication().getName());
        }
        // now the view is not updated, update the check to false
        datasetService.updateCheckView(datasetId, false);
        // delete the temporary table from etlExport
        datasetService.deleteTempEtlExport(datasetId);

        fileManagement(datasetId, dataflowId, processUUID, defaultReleaseStatusToBeChanged, tableSchemaId, schema, file, replace, integrationId, delimiter,jobId);
    }

    /**
     * Creates the file.
     *
     * @param datasetId     the dataset id
     * @param mimeType      the mime type
     * @param tableSchemaId the table schema id
     * @param filters       the filters
     * @return the byte[]
     * @throws EEAException the EEA exception
     * @throws IOException  Signals that an I/O exception has occurred.
     */
    public byte[] createFile(Long datasetId, String mimeType, final String tableSchemaId,
                             ExportFilterVO filters) throws EEAException, IOException {
        // Get the dataFlowId from the metabase
        Long idDataflow = datasetService.getDataFlowIdById(datasetId);

        // Find if the dataset type is EU to include the countryCode
        DatasetTypeEnum datasetType = datasetMetabaseService.getDatasetType(datasetId);
        String includeCountryCode = getCode(idDataflow, datasetType);

        final IFileExportContext contextExport = fileExportFactory.createContext(mimeType);
        LOG.info("End of createFile idDataflow {}, datasetType {}, includeCountryCode {} for datasetId {} and tableSchemaId {}",
            idDataflow, datasetType, includeCountryCode, datasetId, tableSchemaId);
        return contextExport.fileWriter(idDataflow, datasetId, tableSchemaId, includeCountryCode, false,
                filters);
    }

    /**
     * Save public files.
     *
     * @param dataflowId          the dataflow id
     * @param dataSetDataProvider the data set data provider
     * @throws IOException Signals that an I/O exception has occurred.
     */
    public void savePublicFiles(Long dataflowId, Long dataSetDataProvider) throws IOException {

        LOG.info("Start creating files. DataflowId: {} DataProviderId: {}", dataflowId,
                dataSetDataProvider);

        List<RepresentativeVO> representativeList =
                representativeControllerZuul.findRepresentativesByIdDataFlow(dataflowId);

        // we find representative
        RepresentativeVO representative = representativeList.stream().filter(
                        representativeData -> representativeData.getDataProviderId().equals(dataSetDataProvider))
                .findAny().orElse(null);

        if (null != representative) {
            // we create the dataflow folder to save it

            File directoryDataflow = new File(pathPublicFile, "dataflow-" + dataflowId);
            File directoryDataProvider =
                    new File(directoryDataflow, "dataProvider-" + representative.getDataProviderId());
            // we create the dataprovider folder to save it andwe always delete it and put new files
            FileUtils.deleteDirectory(directoryDataProvider);
            DataFlowVO dataflow = dataflowControllerZuul.getMetabaseById(dataflowId);
            Long dataProviderId = representative.getDataProviderId();

            if (Boolean.TRUE.equals(dataflow.getBigData()) && !TypeDataflowEnum.BUSINESS.equals(dataflow.getType())) {
                createAllDatasetFilesDL(dataflowId, dataProviderId);

            } else if (!TypeDataflowEnum.BUSINESS.equals(dataflow.getType())) {
                createAllDatasetFiles(dataflowId, dataProviderId);

            } else {
                // we delete all file names in the table dataset
                List<DataSetMetabase> datasetMetabaseList = dataSetMetabaseRepository
                        .findByDataflowIdAndDataProviderId(dataflowId, representative.getDataProviderId());
                datasetMetabaseList.stream().forEach(datasetFileName -> {
                    datasetFileName.setPublicFileName(null);
                });
                dataSetMetabaseRepository.saveAll(datasetMetabaseList);
            }
        }
    }

    @Async
    public void createReferenceDatasetPublicFiles(Long referenceDatasetId, DataFlowVO dataflowVO) throws EEAException, IOException {
        DataSetMetabase datasetMetabase = dataSetMetabaseRepository.findById(referenceDatasetId)
                .orElseThrow(() -> new EEAException("DatasetMetabase not found for ID: " + referenceDatasetId));

        if (Boolean.TRUE.equals(dataflowVO.getBigData())) {
            createReferenceDatasetFilesDL(datasetMetabase);
        } else {
            createReferenceDatasetFiles(datasetMetabase);
        }
    }

    /**
     * Creates the reference dataset files.
     *
     * @param dataset the dataset
     * @throws IOException Signals that an I/O exception has occurred.
     */
    @Async
    public void createReferenceDatasetFiles(DataSetMetabase dataset) throws IOException {
        LOG.info("Creating reference dataset files for  dataflowId {} and datasetId {}", dataset.getDataflowId(), dataset.getId());
        ExportFilterVO filters = new ExportFilterVO();
        List<DesignDataset> desingDataset =
                designDatasetRepository.findByDataflowId(dataset.getDataflowId());
        // look for the name of the design dataset to put the right name to the file
        String datasetDesingName = "";
        for (DesignDataset designDatasetVO : desingDataset) {
            if (designDatasetVO.getDatasetSchema().equalsIgnoreCase(dataset.getDatasetSchema())) {
                datasetDesingName = designDatasetVO.getDataSetName();
            }
        }

        try {
            // create the excel file
            byte[] file = createFile(dataset.getId(), FileTypeEnum.XLSX.getValue(), null, filters);
            // we save the file in its files
            if (null != file) {
                String nameFileUnique = String.format("%s", datasetDesingName);
                String nameFileScape = nameFileUnique + ".xlsx";

                // we create the files and zip with the attachment if it is necessary
                createFilesAndZip(dataset.getDataflowId(), null, dataset, file, nameFileUnique,
                        nameFileScape);

                // we save the file in metabase with the name without the route
                dataset.setPublicFileName(nameFileUnique + ".zip");
                dataSetMetabaseRepository.save(dataset);
            }
        } catch (EEAException e) {
            LOG.error("File not created in dataflow {}. Message: {}", dataset.getDataflowId(),
                    e.getMessage(), e);
        }
        LOG.info("Reference file created in dataflowId {} for datasetId {}", dataset.getDataflowId(), dataset.getId());
    }

    @Async
    public void createReferenceDatasetFilesDL(DataSetMetabase dataset) throws EEAException {
        LOG.info("Creating reference dataset files for big data dataflowId {} and datasetId {}", dataset.getDataflowId(), dataset.getId());
        String nameFileUnique = String.format("%s", dataset.getDataSetName());

        createFilesAndZipDL(dataset, importPath + "/dataflow-" + dataset.getDataflowId(), nameFileUnique);

        DataSetMetabase datasetMetabase = dataSetMetabaseRepository.findById(dataset.getId()).orElse(null);
        if (datasetMetabase != null) {
            datasetMetabase.setPublicFileName(nameFileUnique + ".zip");
            dataSetMetabaseRepository.save(datasetMetabase);
        }

    }


    /**
     * Export file.
     *
     * @param datasetId     the dataset id
     * @param mimeType      the mime type
     * @param tableSchemaId the table schema id
     * @param tableName     the table name
     * @param filters       the filters
     * @throws EEAException the EEA exception
     * @throws IOException  Signals that an I/O exception has occurred.
     */
    @Async
    public void exportFile(Long datasetId, String mimeType, String tableSchemaId, String tableName,
                           ExportFilterVO filters) throws EEAException, IOException {
        NotificationVO notificationVO = NotificationVO.builder()
                .user(SecurityContextHolder.getContext().getAuthentication().getName()).datasetId(datasetId)
                .fileName(tableName).mimeType(mimeType).datasetSchemaId(tableSchemaId)
                .error("Error exporting table data").build();
        File fileFolder = new File(pathPublicFile, "dataset-" + datasetId);
        String.format("Failed generating file from datasetId {} with schema {}.", datasetId,
                tableSchemaId);
        fileFolder.mkdirs();
        try {
            byte[] file = createFile(datasetId, mimeType, tableSchemaId, filters);
            File fileWrite =
                    new File(new File(pathPublicFile, "dataset-" + datasetId), tableName + "." + mimeType);
            try (OutputStream out = new FileOutputStream(fileWrite.toString())) {
                out.write(file);
                kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_TABLE_DATA_COMPLETED_EVENT,
                        null, notificationVO);
                LOG.info("Successfully exported table data for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
            } catch (Exception e) {
                LOG.error("Unexpected error! Error in exportFile for datasetId {} and tableSchemaId {}. Message: {}", datasetId, tableSchemaId, e.getMessage());
                throw e;
            }
        } catch (IOException | EEAException e) {
            LOG.error("Error exporting table data from dataset Id {} with schema {}.", datasetId,
                    tableSchemaId);
            kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_TABLE_DATA_FAILED_EVENT, null,
                    notificationVO);
        }
    }

    /**
     * Export file DL.
     *
     * @param datasetId     the dataset id
     * @param mimeType      the mime type
     * @param tableSchemaId the table schema id
     * @param tableName     the table name
     * @param filters       the filters
     * @throws EEAException the EEA exception
     * @throws IOException  Signals that an I/O exception has occurred.
     */
    @Async
    public void exportFileDL(Long datasetId, String mimeType, String tableSchemaId, String tableName,
                           ExportFilterVO filters, String preparationCode) throws Exception {

        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(tableSchemaId, datasetSchemaId);
        boolean manuallyEditable = tableSchemaVO != null
                && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable());
        if(tableSchemaVO != null && BooleanUtils.isTrue(manuallyEditable &&!StringUtils.isBlank(preparationCode))
                && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaId))) {
            throw new Exception("Can not export table data because iceberg table is created");
        }

        NotificationVO notificationVO = NotificationVO
            .builder()
            .user(SecurityContextHolder.getContext().getAuthentication().getName())
            .datasetId(datasetId)
            .fileName(tableName)
            .mimeType(mimeType)
            .datasetSchemaId(tableSchemaId)
            .error("Error exporting table data")
            .build();

        File fileFolder;
        if (StringUtils.isNotBlank(preparationCode)) {
            fileFolder = new File(exportDLPath,
                    "dataset-" + datasetId + "/" + preparationCode);
        } else {
            fileFolder = new File(exportDLPath, "dataset-" + datasetId);
        }

        fileFolder.mkdirs();

        try {
            boolean filtered = !filters.getFieldValue().isEmpty() || filters.getLevelError().length>0 || !filters.getQcCodes().isEmpty();
            if (filtered) {
                DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
                DatasetTypeEnum datasetType = datasetMetabaseService.getDatasetType(datasetId);
                String includeCountryCode = getCode(dataset.getDataflowId(), datasetType);
                S3PathResolver s3PathResolver = s3Service.getS3PathResolverByDatasetType(dataset, tableName, false, preparationCode);
                boolean folderExist = s3Helper.checkFolderExist(s3PathResolver);
                LOG.info("For datasetId {} s3PathResolver : {}", dataset.getId(), s3PathResolver);
                LOG.info("s3Helper.checkFolderExist(s3PathResolver, S3_TABLE_NAME_FOLDER_PATH) : {}", folderExist);
                if (folderExist && dremioHelperService.checkFolderPromoted(s3PathResolver, s3PathResolver.getTableName())) {
                    StringBuilder dataQuery = createDataQuery(tableName, filters, dataset, s3PathResolver, tableSchemaVO);
                    List<String> headers = getHeadersForFileDL(includeCountryCode, tableSchemaVO);
                    File csvFile;
                    if (StringUtils.isNotBlank(preparationCode)) {
                        csvFile = new File(new File(exportDLPath, "dataset-" + dataset.getId() + "/" + preparationCode), tableName + CSV_TYPE);
                    } else {
                        csvFile = new File(new File(exportDLPath, "dataset-" + dataset.getId()), tableName + CSV_TYPE);
                    }
                    LOG.info("Creating file for export: {}", csvFile);
                    SqlRowSet rs = dremioJdbcTemplate.queryForRowSet(dataQuery.toString());
                    createCsvWithFiltersDL(headers, csvFile, rs, includeCountryCode);
                }
            } else {
                convertParquetFile(datasetId, mimeType, tableSchemaId, tableName, false, null, preparationCode);
            }
            kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_TABLE_DATA_COMPLETED_EVENT, null, notificationVO);
            LOG.info("Successfully exported table data for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);

        } catch (Exception e) {
            LOG.error("Error exporting table data from dataset Id {} with schema {}.", datasetId, tableSchemaId);
            kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_TABLE_DATA_FAILED_EVENT, null, notificationVO);
        }
    }

    /**
     * creates csv with filters for big data
     * @param headers
     * @param csvFile
     * @param rs
     * @throws IOException
     */
    private void createCsvWithFiltersDL(List<String> headers, File csvFile, SqlRowSet rs, String includeCountryCode) throws IOException {
        try (CSVWriter csvWriter = new CSVWriter(new FileWriter(csvFile),
                CSVWriter.DEFAULT_SEPARATOR, CSVWriter.DEFAULT_QUOTE_CHARACTER,
                CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {
            csvWriter.writeNext(headers.toArray(String[]::new), false);
            String[] columns = new String[headers.size()];
            while (rs.next()) {
                for (int j = 0; j < headers.size(); j++) {
                    if (headers.get(j).equals(includeCountryCode)) {
                        columns[headers.size()-1] = rs.getString(PARQUET_PROVIDER_CODE_COLUMN_HEADER);
                    } else {
                        Object fieldValue = rs.getObject(headers.get(j));
                        if (fieldValue instanceof byte[]) {
                            byte[] buffer = (byte[]) fieldValue;
                            String modifiedJson = spatialDataHandling.decodeSpatialData(buffer);
                            columns[j] = modifiedJson;
                        }else {
                            columns[j] = UtilityClass.neutraliseCsvFormula(rs.getString(headers.get(j)));
                        }
                    }
                }
                csvWriter.writeNext(columns, false);
            }
        } catch (ParseException e) {
            LOG.error("Invalid GeoJson!! Tried to decode from binary but failed", e);
        }
    }

    /**
     * gets headers for csv file
     * @param includeCountryCode
     * @param tableSchemaVO
     * @return
     */
    private static List<String> getHeadersForFileDL(String includeCountryCode, TableSchemaVO tableSchemaVO) {
        List<String> headers =  tableSchemaVO.getRecordSchema().getFieldSchema().stream().map(FieldSchemaVO::getName).collect(Collectors.toList());
        if (includeCountryCode !=null) {
            headers.add(includeCountryCode);
        }
        return headers;
    }

    /**
     * create dataQuery for exporting with filters
     * @param tableName
     * @param filters
     * @param dataset
     * @param s3PathResolver
     * @param tableSchemaVO
     * @return
     */
    private StringBuilder createDataQuery(String tableName, ExportFilterVO filters, DataSetMetabaseVO dataset, S3PathResolver s3PathResolver, TableSchemaVO tableSchemaVO) {
        StringBuilder dataQuery = new StringBuilder();
        if (REFERENCE.equals(dataset.getDatasetTypeEnum())) {
            s3PathResolver.setPath(S3_DATAFLOW_REFERENCE_QUERY_PATH);
            dataQuery.append("select * from " + s3Service.getTableAsFolderQueryPath(s3PathResolver) + " t ");
        } else if (StringUtils.isNotBlank(s3PathResolver.getPreparationCode())){
            dataQuery.append("select * from " + s3Service.getTableAsFolderQueryPath(s3PathResolver, S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH) + " t ");
        } else {
            dataQuery.append("select * from " + s3Service.getTableAsFolderQueryPath(s3PathResolver, S3_TABLE_AS_FOLDER_QUERY_PATH) + " t ");
        }
        S3PathResolver s3ValidationResolver = new S3PathResolver(dataset.getDataflowId(), dataset.getDataProviderId() != null ? dataset.getDataProviderId() : 0, dataset.getId(), tableName);
        s3ValidationResolver.setTableName(S3_VALIDATION);
        String validationTablePath;
        if (StringUtils.isNotBlank(s3PathResolver.getPreparationCode())){
            validationTablePath = s3Service.getTableAsFolderQueryPath(s3ValidationResolver, S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH);
        } else {
            validationTablePath = s3Service.getTableAsFolderQueryPath(s3ValidationResolver, S3_TABLE_AS_FOLDER_QUERY_PATH);
        }
        Map<String, FieldSchemaVO> fieldIdMap = tableSchemaVO.getRecordSchema().getFieldSchema().stream().collect(Collectors.toMap(FieldSchemaVO::getId, Function.identity()));
        String[] qcCodes = null;
        if (!filters.getQcCodes().isEmpty()) {
            qcCodes = new String[]{filters.getQcCodes()};
        }
        StringBuilder filteredQuery = DataLakeDataRetrieverUtils.buildFilteredQuery(dataset, null, null, filters.getFieldValue(), fieldIdMap, filters.getLevelError(), qcCodes, validationTablePath, false);
        filteredQuery.append(" limit " + FILE_EXPORT_LIMIT);
        dataQuery.append(filteredQuery);
        return dataQuery;
    }

    public void convertParquetFile(Long datasetId, String mimeType, String tableSchemaId, String tableName, Boolean etlExportV4, Long jobId, String preparationCode) {
        DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
        S3PathResolver s3PathResolver = new S3PathResolver(dataset.getDataflowId(), tableName);

        try {
            setUpS3PathResolver(datasetId, dataset, s3PathResolver, preparationCode);
            List<S3Object> exportFilenames = s3Helper.getFilenamesFromTableNames(s3PathResolver);
            LOG.info("Exporting table data for S3PathResolver {} with exportFilenames {}", s3PathResolver, exportFilenames);

            if (mimeType.equalsIgnoreCase(CSV.getValue())) {
                convertParquetToCSV(exportFilenames, tableName, datasetId, tableSchemaId, dataset.getDatasetTypeEnum(), etlExportV4, jobId, preparationCode);
            } else if (mimeType.equalsIgnoreCase(FileTypeEnum.JSON.getValue())) {
                convertParquetToJSON(exportFilenames, tableName, datasetId, dataset.getDatasetTypeEnum(), preparationCode);
            }/*else if (mimeType.equalsIgnoreCase(FileTypeEnum.XLSX.getValue())) {
                File parquetFile = s3Helper.getFileFromS3(key, nameDataset, exportDLPath, LiteralConstants.PARQUET_TYPE);
                nameDataset = nameDataset + XLSX_TYPE;
                File xlsxFile = new File(exportDLPath + nameDataset);

                s3ConvertService.convertParquetToXLSX(parquetFile, xlsxFile);
            } else if (mimeType.equalsIgnoreCase(FileTypeEnum.XML.getValue())) {
                File parquetFile = s3Helper.getFileFromS3(key, nameDataset, exportDLPath, LiteralConstants.PARQUET_TYPE);
                nameDataset = nameDataset + XML_TYPE;
                File xlsxFile = new File(exportDLPath + nameDataset);

                s3ConvertService.convertParquetToXML(parquetFile, xlsxFile);
            }*/
        } catch (Exception e) {
            LOG.error("Error exporting table data from dataset Id {} with schema {}.", datasetId, tableSchemaId);
        }
    }

    private void convertParquetFileZip(Long datasetId, String mimeType, String tableName, ZipOutputStream out, String tableSchemaId, DatasetTypeEnum datasetTypeEnum, Boolean etlExportV4, String preparationCode) {
        DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
        S3PathResolver s3PathResolver = new S3PathResolver(dataset.getDataflowId(), tableName);
        s3PathResolver.setPreparationCode(preparationCode);

        try {
            setUpS3PathResolver(datasetId, dataset, s3PathResolver, preparationCode);
            LOG.info("Exporting table data for S3PathResolver {}", s3PathResolver);
            List<S3Object> exportFilenames = s3Helper.getFilenamesFromTableNames(s3PathResolver);
            LOG.info("Exporting table data with exportFilenames {}", exportFilenames);

            if (mimeType.equalsIgnoreCase(CSV.getValue())) {
                convertParquetToCSVinZIP(exportFilenames, tableName, datasetId, tableSchemaId, out, datasetTypeEnum, etlExportV4);
            } /*else if (mimeType.equalsIgnoreCase(FileTypeEnum.XLSX.getValue())) {
                File parquetFile = s3Helper.getFileFromS3(key, nameDataset, exportDLPath, LiteralConstants.PARQUET_TYPE);
                nameDataset = nameDataset + XLSX_TYPE;
                File xlsxFile = new File(exportDLPath + nameDataset);

                s3ConvertService.convertParquetToXLSX(parquetFile, xlsxFile);
            } else if (mimeType.equalsIgnoreCase(FileTypeEnum.JSON.getValue())) {
                File parquetFile = s3Helper.getFileFromS3(key, nameDataset, exportDLPath, LiteralConstants.PARQUET_TYPE);
                nameDataset = nameDataset + JSON_TYPE;
                File xlsxFile = new File(exportDLPath + nameDataset);

                s3ConvertService.convertParquetToJSON(parquetFile, xlsxFile);
            } else if (mimeType.equalsIgnoreCase(FileTypeEnum.XML.getValue())) {
                File parquetFile = s3Helper.getFileFromS3(key, nameDataset, exportDLPath, LiteralConstants.PARQUET_TYPE);
                nameDataset = nameDataset + XML_TYPE;
                File xlsxFile = new File(exportDLPath + nameDataset);

                s3ConvertService.convertParquetToXML(parquetFile, xlsxFile);
            }*/
        } catch (Exception e) {
            LOG.error("Error exporting table data from dataset Id {} with tableName {}.", datasetId, tableName, e);
        }
    }

    private void setUpS3PathResolver(Long datasetId, DataSetMetabaseVO dataset, S3PathResolver s3PathResolver, String preparationCode) {
        if (StringUtils.isNotBlank(preparationCode)) {
            s3PathResolver.setPreparationCode(preparationCode);
        }

        switch (dataset.getDatasetTypeEnum()) {
            case REPORTING:
                if(StringUtils.isNotBlank(preparationCode)) {
                    s3PathResolver.setPath(S3_PREPARATION_TABLE_NAME_FOLDER_PATH);
                }
                else {
                    s3PathResolver.setPath(S3_TABLE_NAME_FOLDER_PATH); //default
                }
                s3PathResolver.setDataProviderId(dataset.getDataProviderId());
                s3PathResolver.setDatasetId(datasetId);
                break;
            case TEST:
            case DESIGN:
                s3PathResolver.setPath(S3_TABLE_NAME_FOLDER_PATH);
                s3PathResolver.setDataProviderId(0L);
                s3PathResolver.setDatasetId(datasetId);
                break;
            case COLLECTION:
                s3PathResolver.setPath(S3_TABLE_NAME_DC_FOLDER_PATH);
                s3PathResolver.setDatasetId(datasetId);
                break;
            case EUDATASET:
                s3PathResolver.setPath(S3_EU_SNAPSHOT_TABLE_PATH);
                s3PathResolver.setDatasetId(datasetId);
                break;
            case REFERENCE:
                s3PathResolver.setPath(S3_DATAFLOW_REFERENCE_FOLDER_PATH);
                break;
            default:
                LOG.info("Dataset Type does not exist!");
                break;
        }
    }

    /**
     * Gets the tables.
     *
     * @param datasetId the dataset id
     * @return the tables
     */
    public List<TableSchema> getTables(Long datasetId) {

        String datasetSchemaId = datasetMetabaseService.findDatasetSchemaIdById(datasetId);
        DataSetSchema datasetSchema = null;
        try {
            datasetSchema = schemasRepository.findById(new ObjectId(datasetSchemaId))
                    .orElseThrow(() -> new EEAException(EEAErrorMessage.SCHEMA_NOT_FOUND));
        } catch (EEAException e) {
            LOG.error("Error finding datasetSchema by Id. DatasetSchemaId {}. Message {}",
                    datasetSchemaId, e.getMessage(), e);
        }
        List<TableSchema> tableSchemaList = new ArrayList<>();
        if (datasetSchema != null) {
            tableSchemaList = datasetSchema.getTableSchemas();
        }

        return tableSchemaList;
    }

    /**
     * Etl import dataset.
     *
     * @param datasetId    the dataset id
     * @param etlDatasetVO the etl dataset VO
     * @param providerId   the provider id
     * @param replaceData
     * @throws EEAException the EEA exception
     */
    @Async
    public void etlImportDataset(@DatasetId Long datasetId, ETLDatasetVO etlDatasetVO,
                                 Long providerId, Boolean replaceData, Long jobId) throws EEAException {
        // Get the datasetSchemaId by the datasetId
        LOG.info("Import data into dataset {}", datasetId);
        String datasetSchemaId = datasetRepository.findIdDatasetSchemaById(datasetId);
        if (null == datasetSchemaId) {
            jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
            throw new EEAException(String.format(EEAErrorMessage.DATASET_SCHEMA_ID_NOT_FOUND, datasetId));
        }

        // Get the datasetSchema by the datasetSchemaId
        DataSetSchema datasetSchema =
                schemasRepository.findById(new ObjectId(datasetSchemaId)).orElse(null);
        if (null == datasetSchema) {
            jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
            throw new EEAException(
                    String.format(EEAErrorMessage.DATASET_SCHEMA_NOT_FOUND, datasetSchemaId));
        }

        try {

            // Obtain the data provider code to insert into the record
            DataProviderVO provider =
                    providerId != null ? representativeControllerZuul.findDataProviderById(providerId) : null;

            // Get the partition for the partiton id
            final PartitionDataSetMetabase partition = obtainPartition(datasetId, USER);

            // Construct Maps to relate ids
            Map<String, TableSchema> tableMap = new HashMap<>();
            Map<String, FieldSchema> fieldMap = new HashMap<>();
            Set<String> tableWithAttachmentFieldSet = new HashSet<>();
            for (TableSchema tableSchema : datasetSchema.getTableSchemas()) {
                tableMap.put(tableSchema.getNameTableSchema().toLowerCase(), tableSchema);
                // Match each fieldSchemaId with its headerName
                for (FieldSchema field : tableSchema.getRecordSchema().getFieldSchema()) {
                    fieldMap.put(field.getHeaderName().toLowerCase() + tableSchema.getIdTableSchema(), field);
                    if (DataType.ATTACHMENT.equals(field.getType())) {
                        LOG.warn("Table with id schema {} contains attachment field, processing",
                                tableSchema.getIdTableSchema());
                        tableWithAttachmentFieldSet.add(tableSchema.getIdTableSchema().toString());
                    }
                }
            }

            // Construct object to be save
            DatasetValue dataset = new DatasetValue();
            List<TableValue> tables = new ArrayList<>();
            List<String> readOnlyTables = new ArrayList<>();
            List<String> fixedNumberTables = new ArrayList<>();

            // Loops to build the entity
            dataset.setId(datasetId);
            DatasetTypeEnum datasetType = datasetService.getDatasetType(dataset.getId());

            etlTableFor(etlDatasetVO, provider, partition, tableMap, fieldMap, dataset, tables,
                    readOnlyTables, fixedNumberTables, datasetType, replaceData);
            dataset.setTableValues(tables);
            dataset.setIdDatasetSchema(datasetSchemaId);

            List<RecordValue> allRecords = new ArrayList<>();

            tableValueFor(datasetId, dataset, readOnlyTables, fixedNumberTables, allRecords,
                    tableWithAttachmentFieldSet, datasetSchema);
            recordRepository.saveAll(allRecords);
            LOG.info("Data saved for datasetId {}", datasetId);
            //update geometries
            updateGeometry(datasetId, datasetSchema);
            // now the view is not updated, update the check to false
            datasetService.updateCheckView(datasetId, false);
            // delete the temporary table from etlExport
            datasetService.deleteTempEtlExport(datasetId);
            //update job status
            jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FINISHED);
            LOG.info("Etl import for jobId {} is completed", jobId);
        }
        catch (Exception e){
            jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.FAILED);
            LOG.error("EtlImport failed for jobId {} with error message {}", jobId, e.getMessage());
            throw e;
        }
    }

    /**
     * Export dataset file.
     *
     * @param datasetId the dataset id
     * @param mimeType  the mime type
     */
    @Async
    public void exportDatasetFile(Long datasetId, String mimeType) {

        Long dataflowId = datasetService.getDataFlowIdById(datasetId);
        ExportFilterVO filters = new ExportFilterVO();

        // Look for the dataset type is EU or DC to include the countryCode
        DatasetTypeEnum datasetType = datasetService.getDatasetType(datasetId);

        String includeCountryCode = getCode(dataflowId, datasetType);

        // Extension arrive with zip+xlsx, zip+csv or xlsx, but to the backend arrives with empty space.
        // Split the extensions to know
        // if its a zip or only xlsx
        String[] type = mimeType.split(" ");
        String extension = "";
        if (type.length > 1) {
            extension = type[1];
        } else {
            extension = type[0];
        }
        final IFileExportContext context = fileExportFactory.createContext(extension);

        try {
            Map<String, byte[]> contents = new HashMap<>();
            if (extension.equalsIgnoreCase(CSV.getValue())) {
                List<TableSchema> tablesSchema = getTables(datasetId);
                List<byte[]> dataFile =
                        context.fileListWriter(dataflowId, datasetId, includeCountryCode, false);
                for (int i = 0; i < tablesSchema.size(); i++) {
                    contents.put(tablesSchema.get(i).getIdTableSchema() + "_"
                            + tablesSchema.get(i).getNameTableSchema(), dataFile.get(i));
                }
            } else {
                byte[] dataFile = context.fileWriter(dataflowId, datasetId, null, includeCountryCode,
                        extension.equalsIgnoreCase(FileTypeEnum.VALIDATIONS.getValue()), filters);
                contents.put(null, dataFile);
            }

            Boolean includeZip = false;
            // If the length after splitting the file type arrives it's more than 1, then there's a
            // zip+xlsx type
            if (type.length > 1 && !extension.equalsIgnoreCase(FileTypeEnum.VALIDATIONS.getValue())) {
                includeZip = true;
            }
            generateFile(datasetId, extension, contents, includeZip, datasetType);
            LOG.info("Exported dataset data for datasetId {}", datasetId);
        } catch (EEAException | IOException | NullPointerException e) {
            LOG.error("Error exporting dataset data. datasetId {}, file type {}. Message {}",
                    datasetId, mimeType, e.getMessage(), e);
            // Send notification
            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName())
                    .dataflowId(dataflowId).datasetId(datasetId).datasetType(datasetType)
                    .error("Error exporting dataset data").build();
            try {
                kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_DATASET_FAILED_EVENT, null,
                        notificationVO);
            } catch (EEAException ex) {
                LOG.error("Error sending export dataset fail notification for datasetId {}. Message {}",
                        datasetId, e.getMessage(), ex);
            }
        }
    }

    @Async
    public void exportDatasetFileByStreaming(Long datasetId, String mimeType) {

        Long dataflowId = datasetService.getDataFlowIdById(datasetId);
        ExportFilterVO filters = new ExportFilterVO();
        filters.setLevelError(new ErrorTypeEnum[]{
                ErrorTypeEnum.CORRECT, ErrorTypeEnum.INFO,
                ErrorTypeEnum.WARNING, ErrorTypeEnum.BLOCKER, ErrorTypeEnum.ERROR
        });

        DatasetTypeEnum datasetType = datasetService.getDatasetType(datasetId);
        String includeCountryCode = getCode(dataflowId, datasetType);

        String[] type = mimeType.split(" ");
        String extension = (type.length > 1) ? type[1] : type[0];
        boolean includeZip = (type.length > 1 && extension.equalsIgnoreCase(FileTypeEnum.CSV.getValue()));

        IFileExportContext context = fileExportFactory.createContext(extension);

        File folder = new File(pathPublicFile, "dataset-" + datasetId);
        folder.mkdirs();

        try {
            DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
            String nameDataset = dataset.getDataSetName().replaceAll("[/\\\\]", "_");
            String fileName = nameDataset + (includeZip ? ".zip" : ".csv");
            File file = new File(folder, fileName);

            if (includeZip) {
                try (ZipOutputStream zipOut = new ZipOutputStream(new FileOutputStream(file))) {
                    context.writeEachTableToZipEntryStreaming(zipOut, dataflowId, datasetId,
                            includeCountryCode, false, filters);
                }
            } else {
                try (OutputStream out = new FileOutputStream(file)) {
                    context.writeAllTablesToSingleFileStreaming(out, dataflowId, datasetId,
                            includeCountryCode, false, filters);
                }
            }

            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName())
                    .datasetId(datasetId)
                    .datasetName(fileName)
                    .datasetType(datasetType)
                    .build();

            kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_DATASET_COMPLETED_EVENT, null, notificationVO);
            LOG.info("Streaming export completed for datasetId {}", datasetId);

        } catch (Exception e) {
            LOG.error("Streaming export failed for datasetId {}. Error: {}", datasetId, e.getMessage(), e);

            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName())
                    .dataflowId(dataflowId)
                    .datasetId(datasetId)
                    .datasetType(datasetType)
                    .error("Error exporting dataset data")
                    .build();

            try {
                kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_DATASET_FAILED_EVENT, null, notificationVO);
            } catch (EEAException ex) {
                LOG.error("Failed to send error notification for datasetId {}", datasetId, ex);
            }
        }
    }

    @Async
    public void exportDatasetFileDL(Long datasetId, String mimeType, String preparationCode) throws Exception {
        String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(datasetId);
        List<TableSchemaIdNameVO> tableSchemas = datasetSchemaService.getTableSchemasIds(datasetId);
        for(TableSchemaIdNameVO entry: tableSchemas){
            TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(entry.getIdTableSchema(), datasetSchemaId);
            boolean manuallyEditable = tableSchemaVO != null
                    && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable());
            if(tableSchemaVO != null && BooleanUtils.isTrue(manuallyEditable && StringUtils.isBlank(preparationCode))
                    && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(datasetId, preparationCode, tableSchemaVO.getIdTableSchema()))) {
                throw new Exception("Can not export table data because iceberg table is created");
            }
        }
        try {
            String[] type = mimeType.split(" ");
            String extension = "";
            boolean isZip = false;
            if (type.length > 1) {
                extension = type[1];
                isZip = true;
            } else {
                extension = type[0];
            }

            DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
            if (isZip && CSV.getValue().equals(extension)) {
                NotificationVO notificationVO = NotificationVO
                        .builder()
                        .user(SecurityContextHolder.getContext().getAuthentication().getName())
                        .datasetId(datasetId)
                        .datasetName(dataset.getDataSetName())
                        .mimeType(ZIP)
                        .error("Error exporting table data")
                        .build();

                File datasetFolder;
                if (StringUtils.isNotBlank(preparationCode)) {
                    datasetFolder = new File(exportDLPath,
                            "dataset-" + datasetId + "/" + preparationCode);
                } else {
                    datasetFolder = new File(exportDLPath, "dataset-" + datasetId);
                }

                datasetFolder.mkdirs();
                File fileWriteZip;
                if (StringUtils.isNotBlank(preparationCode)) {
                    fileWriteZip = new File(new File(exportDLPath, "dataset-" + datasetId  + "/" + preparationCode), dataset.getDataSetName() + ZIP_TYPE);
                } else {
                    fileWriteZip = new File(new File(exportDLPath, "dataset-" + datasetId), dataset.getDataSetName() + ZIP_TYPE);
                }

                DataSetSchema dataSetSchema = schemasRepository.findByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));
                try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(fileWriteZip.toString()))) {
                    for (TableSchema tableSchema : dataSetSchema.getTableSchemas()) {
                        LOG.info("Exporting tableSchema {}", tableSchema);
                        convertParquetFileZip(datasetId, extension, tableSchema.getNameTableSchema(), out, tableSchema.getIdTableSchema().toString(), dataset.getDatasetTypeEnum(), false, preparationCode);
                    }
                    kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_DATASET_COMPLETED_EVENT, null, notificationVO);
                } catch (Exception e) {
                    LOG.error("Error creating zip file for datasetId {}, file type {}", datasetId, mimeType, e);
                }
            }
        } catch (Exception e) {
            LOG.error("Error exporting dataset data. datasetId {}, file type {}. Message {}",
                    datasetId, mimeType, e.getMessage(), e);
            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName())
                    .error("Error exporting dataset data").build();
            kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_DATASET_FAILED_EVENT, null,
                    notificationVO);
        }
    }



    /**
     * Release lock releasing process.
     *
     * @param datasetId the dataset id
     */
    public void releaseLockReleasingProcess(Long datasetId) {
        // Release lock to the releasing process
        DataSetMetabaseVO datasetMetabaseVO = datasetMetabaseService.findDatasetMetabase(datasetId);
        if (datasetMetabaseVO.getDataProviderId() != null) {
            Map<String, Object> importFileData = new HashMap<>();
            importFileData.put(LiteralConstants.SIGNATURE, LockSignature.RELEASE_SNAPSHOTS.getValue());
            importFileData.put(LiteralConstants.DATAFLOWID, datasetMetabaseVO.getDataflowId());
            importFileData.put(LiteralConstants.DATAPROVIDERID, datasetMetabaseVO.getDataProviderId());
            lockService.removeLockByCriteria(importFileData);
        }
    }

    /**
     * Update geomety.
     *
     * @param datasetId     the dataset id
     * @param datasetSchema the dataset schema
     */
    @Async
    public void updateGeometry(Long datasetId, DataSetSchema datasetSchema) {
        // check schema has geometry and check field Value has geometry
        if (checkSchemaGeometry(datasetSchema)) {
            LOG.info("Updating geometries for dataset {}", datasetId);
            // update geometries (native)
            long limit = 1000L;
            long offset = 0L;

            ConnectionDataVO connectionDataVO = recordStoreControllerZuul
                    .getConnectionToDataset(LiteralConstants.DATASET_PREFIX + datasetId);
            while (getFieldValueGeometry(datasetId, limit, offset, connectionDataVO)) {
                offset += limit;
                LOG.info("Current offset is {}", offset);
            }
            LOG.info("Finished updating geometries for dataset {}", datasetId);
        }
    }

    /**
     * Update geometry version 2.
     *
     * @param datasetId     the dataset id
     * @param datasetSchema the dataset schema
     */
    @Async
    public void updateGeometryV2(Long datasetId, DataSetSchema datasetSchema) {
        // check schema has geometry and check field Value has geometry
        if (checkSchemaGeometry(datasetSchema)) {
            LOG.info("Updating geometries for dataset {}", datasetId);
            // set limit and offset
            long limit = 1000L;
            long offset = 0L;

            Long updatesCount = fieldRepository.countGeometries(datasetId, limit, offset);
            LOG.info("Updating geometries for dataset {}. updatesCount {}", datasetId, updatesCount);

            Long updatedCount = 0L;
            // iterate based on the count of geometries, the limit and the offset
            for (;offset < updatesCount; offset += limit) {
                LOG.info("Updating geometries for dataset {}. Current offset is {}", datasetId, offset);
                updatedCount += getFieldValueGeometryV2(datasetId, limit, offset);
                if (updatedCount > 0) {
                    LOG.info("Updating geometries for dataset {}. Updated for offset {}", datasetId, offset);
                } else {
                    LOG.info("Updating geometries for dataset {}. Did not update for offset {}", datasetId, offset);
                }
            }
            LOG.info("Updating geometries for dataset {} finished. Total geometries updated: {}", datasetId, updatedCount);
        }
    }

    /**
     * Gets the field value geometry v2.
     *
     * @param datasetId the dataset id
     * @param limit the limit
     * @param currentOffset the offset
     * @return the field value geometry
     */
    private Long getFieldValueGeometryV2(Long datasetId, long limit, long currentOffset) {
        try {
            // count how many records to be updated exist at the database
            return fieldRepository.updateGeometryFields(datasetId, limit, currentOffset);
        } catch (Exception ex) {
            LOG.info("Geometry field: Geometry update v2 didn't update for dataset id {}", datasetId, ex);
        }
        return 0L;
    }

    /**
     * Check schema geometry.
     *
     * @param datasetSchema the dataset schema
     * @return true, if successful
     */
    private boolean checkSchemaGeometry(DataSetSchema datasetSchema) {
        boolean result = false;
        for (TableSchema table : datasetSchema.getTableSchemas()) {
            for (FieldSchema field : table.getRecordSchema().getFieldSchema()) {
                switch (field.getType()) {
                    case GEOMETRYCOLLECTION:
                    case MULTILINESTRING:
                    case MULTIPOINT:
                    case MULTIPOLYGON:
                    case POINT:
                    case POLYGON:
                        result = true;
                        break;
                    default:
                        result = false;
                }
                if (result) {
                    break;
                }
            }
            if (result) {
                break;
            }
        }
        return result;
    }

    /**
     * Gets the field value geometry.
     *
     * @param datasetId the dataset id
     * @param limit the limit
     * @param currentOffset the offset
     * @return the field value geometry
     */
    private boolean getFieldValueGeometry(Long datasetId, long limit, long currentOffset, ConnectionDataVO connectionDataVO) {
        String query = "SELECT id, value FROM dataset_" + datasetId +
            ".field_value fv " +
            "WHERE fv.type IN " +
            "('POINT','LINESTRING','POLYGON','MULTIPOINT','MULTILINESTRING','MULTIPOLYGON','GEOMETRYCOLLECTION')" +
            " ORDER BY id" +
            " LIMIT " + limit + " OFFSET " + currentOffset;
        boolean moreRecords = false;
        try {
            List<Object[]> resultQuery = fieldRepository.queryExecutionList(query);
            moreRecords = !resultQuery.isEmpty();

            String queryGeometry = "select public.insert_geometry_function_noTrigger(" + datasetId + ", cast(array[";
            while (!resultQuery.isEmpty()) {
                queryGeometry += "row('" + resultQuery.get(0)[0].toString() + "', '" + resultQuery.get(0)[1].toString() + "'),";
                resultQuery.remove(resultQuery.get(0));
            }
            if (moreRecords) {
                queryGeometry = queryGeometry.substring(0, queryGeometry.length() - 1);
                queryGeometry += "] as public.geom_update[]));";

                fieldRepository.queryExecutionSingle(queryGeometry, connectionDataVO);
            }
            return moreRecords;

        }catch (Exception ex) {
            LOG.info("Geometry field: Geometry update failed for dataset id {}", datasetId, ex);
        }
        return moreRecords;

    }


    /**
     * Release lock.
     * Also Deletes The Import Directory
     * @param datasetId the dataset id
     */
    public void releaseLockAndDeleteImportFileDirectory(Long datasetId) {
        try {
            Map<String, Object> importFileData = new HashMap<>();
            importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_FILE_DATA.getValue());
            importFileData.put(LiteralConstants.DATASETID, datasetId);
            lockService.removeLockByCriteria(importFileData);
            Map<String, Object> importBigFileData = new HashMap<>();
            importBigFileData.put(LiteralConstants.SIGNATURE,
                    LockSignature.IMPORT_BIG_FILE_DATA.getValue());
            importBigFileData.put(LiteralConstants.DATASETID, datasetId);
            lockService.removeLockByCriteria(importBigFileData);
          //  FileUtils.deleteDirectory(new File(importPath, datasetId.toString()));

            releaseLockReleasingProcess(datasetId);
        } catch (Exception e) {
            LOG.error("Error deleting files: datasetId={}", datasetId, e);
        }
    }

    /**
     * File management.
     *
     * @param datasetId     the dataset id
     * @param tableSchemaId the table schema id
     * @param schema        the schema
     * @param multipartFile the multipart file
     * @param replace       the replace
     * @param integrationId the integration id
     * @param delimiter     the delimiter
     * @throws EEAException the EEA exception
     */
    private void fileManagement(Long datasetId, Long dataflowId, String processId, Boolean released, String tableSchemaId, DataSetSchema schema,
                                MultipartFile multipartFile, boolean replace, Long integrationId, String delimiter,Long jobId)
            throws EEAException {
        if (processControllerZuul.updateProcess(datasetId, dataflowId,
                ProcessStatusEnum.IN_PROGRESS, ProcessTypeEnum.IMPORT, processId,
                SecurityContextHolder.getContext().getAuthentication().getName(), 0, released)) {
            String originalFileName = multipartFile.getOriginalFilename();
            String multipartFileMimeType = datasetService.getMimetype(originalFileName);
            IntegrationVO integrationVO;
            if (null == integrationId) {
                integrationVO = null;
            } else {
                integrationVO = getIntegrationVO(integrationId);
                if (null == integrationVO) {
                    LOG.error("Error. Integration {} not found for datasetId {} dataflowId {} and processId {}", integrationId, datasetId, dataflowId, processId);
                }
            }

            if (null == integrationId) {
                integrationVO = null;
            } else {
                integrationVO = getIntegrationVO(integrationId);
                if (null == integrationVO) {
                    LOG.error("Error in fileManagement. Integration {} not found. datasetId: {} and tableSchemaId: {} and processId {}", integrationId, datasetId, tableSchemaId, processId);
                }
            }

            try {
                // Prepare the folder where files will be stored
                File root = new File(importPath);
                File folder = new File(root, datasetId.toString());
                String saveLocationPath = folder.getCanonicalPath();

                if (!folder.exists()) {
                    folder.mkdir();
                }

                List<File> files = new ArrayList<>();
                if (null == integrationVO && "zip".equalsIgnoreCase(multipartFileMimeType)) {
                    try (InputStream input = multipartFile.getInputStream()) {
                        try (ZipInputStream zip = new BoundedZipInputStream(input, zipMaxEntries,
                                zipMaxEntryBytes, zipMaxTotalBytes)) {
                            files = unzipAndStore(folder, saveLocationPath, zip);
                        } catch (Exception e) {
                            LOG.error("Unexpected error! Error in unzipAndStore for datasetId {} and tableSchemaId {}. Message: {}", datasetId, tableSchemaId, e.getMessage());
                            throw e;
                        }
                    } catch (Exception e) {
                        LOG.error("Unexpected error! Error in copyLarge for input for datasetId {} and tableSchemaId {}. Message: {}", datasetId, tableSchemaId, e.getMessage());
                        throw e;
                    }

                    // Queue import tasks for stored files
                    if (!files.isEmpty()) {
                        queueImportProcess(datasetId, processId, null, schema, files, originalFileName, integrationVO,
                                replace, delimiter, multipartFileMimeType, jobId);
                    } else {
                        releaseLockAndDeleteImportFileDirectory(datasetId);
                        datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                                DatasetRunningStatusEnum.ERROR_IN_IMPORT);
                        LOG.error("Error trying to import a zip file into datasetId {} and tableSchemaId: {}. Empty zip file",
                                datasetId, tableSchemaId);
                        throw new EEAException("Empty zip file");
                    }
                } else {

                    //Fme -External Integrations Case

                    File file = new File(folder, originalFileName);

                    // Store the file in the persistence volume
                    try (InputStream input = multipartFile.getInputStream()) {
                        try (FileOutputStream output = new FileOutputStream(file)) {
                            IOUtils.copyLarge(input, output);
                            files.add(file);
                            LOG.info("Stored file {} in fileManagement. For datasetId {} and tableSchemaId {}", file.getPath(), datasetId, tableSchemaId);
                        } catch (Exception e) {
                            LOG.error("Unexpected error! Error in copyLarge for fileName {} datasetId {} and tableSchemaId {}. Message: {}", originalFileName, datasetId, tableSchemaId, e.getMessage());
                            throw e;
                        }
                    } catch (Exception e) {
                        LOG.error("Unexpected error! Error in copyLarge for input for datasetId {} and tableSchemaId {}. Message: {}", datasetId, tableSchemaId, e.getMessage());
                        throw e;
                    }

                    // if the import goes it's a zip file, check if the zip is not empty to show
                    // error and avoid the call to FME

                    if (null != integrationVO && "zip".equalsIgnoreCase(multipartFileMimeType)) {
                        try {
                            ZipFile zipFile = new ZipFile(file);
                            if (zipFile.size() == 0) {
                                zipFile.close();
                                releaseLockAndDeleteImportFileDirectory(datasetId);
                                throw new EEAException("Empty zip file for datasetId " + datasetId + " and tableSchemaId " + tableSchemaId);
                            }
                            zipFile.close();
                        } catch (IOException e) {
                            releaseLockAndDeleteImportFileDirectory(datasetId);
                            throw new EEAException("Empty zip file for datasetId " + datasetId + " and tableSchemaId " + tableSchemaId);
                        }
                    }

                    // Queue import task for the stored file
                    queueImportProcess(datasetId, processId, tableSchemaId, schema, files, originalFileName, integrationVO,
                            replace, delimiter, multipartFileMimeType, jobId);

                    LOG.info("Queued import process for datasetId {} and tableSchemaId {}", datasetId, tableSchemaId);
                }
            }
            catch (EEAException | FeignException | IOException e) {
                LOG.error(
                        "Unexpected exception importing file data in fileManagement: datasetId={}, file={}. Message: {}", datasetId,
                        multipartFile.getName(), e.getMessage(), e);
                releaseLockAndDeleteImportFileDirectory(datasetId);
                datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                        DatasetRunningStatusEnum.ERROR_IN_IMPORT);
                throw new EEAException(e);
            }
            catch (Exception e){
                LOG.error("Unexpected error! Error in fileManagement for fileName {} datasetId {} and tableSchemaId {}. Message: {}", originalFileName, datasetId, tableSchemaId, e.getMessage());
                throw e;
            }

        }
    }


        /**
         * Unzip and store.
         *
         * @param folder the folder
         * @param saveLocationPath the save location path
         * @param zip the zip
         *
         * @return the list
         *
         * @throws EEAException the EEA exception
         * @throws IOException Signals that an I/O exception has occurred.
         */
        private List<File> unzipAndStore (File folder, String saveLocationPath, ZipInputStream zip)
      throws EEAException, IOException {

        List<File> files = new ArrayList<>();
        ZipEntry entry = zip.getNextEntry();

          try {
            while (null != entry) {
                String entryName = entry.getName();
                String mimeType = datasetService.getMimetype(entryName);
                File file = new File(folder, entryName);
                String filePath = file.getCanonicalPath();

                // Prevent Zip Slip attack or skip if the entry is a directory
                if ((entryName.split("/").length > 1)
                        || !CSV.getValue().equalsIgnoreCase(mimeType) || entry.isDirectory()
                        || !filePath.startsWith(saveLocationPath + File.separator)) {
                    LOG.error("Ignored file from ZIP: {}", entryName);
                    entry = zip.getNextEntry();
                    continue;
                }

                // Store the file in the persistence volume
                try (FileOutputStream output = new FileOutputStream(file)) {
                    IOUtils.copyLarge(zip, output);
                    LOG.info("Stored file {}", file.getPath());
                } catch (Exception e) {
                    LOG.error("Unexpected error! Error in copyLarge for saveLocationPath {}. Message: {}", saveLocationPath, e.getMessage());
                    FileUtils.deleteQuietly(file);
                    throw e;
                }

                files.add(file);
                entry = zip.getNextEntry();
            }
          } catch (Exception e) {
              LOG.error("Unexpected error processing file! Message: {}", e.getMessage());
              // the import fails, so do not leave the files unzipped so far on the import disk
              files.forEach(FileUtils::deleteQuietly);
              throw e;
          }
          return files;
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

        /**
         * Queue import process.
         *
         * @param datasetId the dataset id
         * @param tableSchemaId the table schema id
         * @param schema the schema
         * @param files the files
         * @param originalFileName the original file name
         * @param integrationVO the integration VO
         * @param replace the replace
         * @param delimiter the delimiter
         * @param mimeType the mime type
         * @throws IOException Signals that an I/O exception has occurred.
         * @throws EEAException the EEA exception
         * @throws FeignException the feign exception
         */
        private void queueImportProcess(Long datasetId,String processId, String tableSchemaId, DataSetSchema schema,
                                        List<File> files, String originalFileName, IntegrationVO integrationVO, boolean replace,
                                        String delimiter, String mimeType,Long jobId) throws IOException, EEAException {
            
            int workingThreads =
                    ((ThreadPoolExecutor) ((EEADelegatingSecurityContextExecutorService) importExecutorService)
                            .getDelegateExecutorService()).getActiveCount();
            LOG.info("Queueing import process for datasetId {} tableSchemaId {} and file {}. Working import threads {}, Available import threads {}",
                    datasetId, tableSchemaId, originalFileName, workingThreads, maxRunningTasks - workingThreads);

            if (null != integrationVO) {
                prepareFmeFileProcess(datasetId, files.get(0), integrationVO, mimeType, tableSchemaId,
                        replace,jobId, null);
            } else {
                List<File> validatedNamesList = validateFileNames(tableSchemaId, schema, files, processId, datasetId, jobId, originalFileName);
                List<File> validatedHeadersList = !validatedNamesList.isEmpty() ? validateFileHeaders(tableSchemaId, schema,originalFileName, validatedNamesList, delimiter, processId, datasetId, jobId) : new ArrayList<>();
                List<File> validateData = validateFileHasData(tableSchemaId, schema,originalFileName, validatedHeadersList, processId, datasetId, jobId);
                List<File> finalFiles = validateData;
                importExecutorService.submit(() -> {
                    try {
                        if(this.enableTaskBasedAsynchronousImport){
                            rn3FileProcessIntoTasks(datasetId, processId, tableSchemaId, schema, finalFiles, originalFileName, replace,
                                    delimiter);
                        }else{
                                 rn3FileProcess(datasetId,processId, tableSchemaId, schema, finalFiles, originalFileName, replace,
                                         delimiter);
                        }


                    } catch (Exception e) {
                        LOG.error("RN3-Import: Unexpected error in queueImportProcess for datasetId {} and tableSchemaId {}. {}", datasetId, tableSchemaId, e.getMessage(), e);
                        if (e instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
            }
            LOG.info("Finished queueing import process for datasetId {} tableSchemaId {} and file {}", datasetId, tableSchemaId, originalFileName);
        }

    /**
     * Validates CSV files by checking headers and removes any invalid files from the list.
     *
     * @param tableSchemaId the table schema id
     * @param schema the dataset schema
     * @param originalFileName the original file name
     * @param files the list of files to validate; invalid files will be removed from this list
     * @param delimiter the delimiter to use when reading CSV files
     * @param datasetId the dataset id
     * @throws IOException if an I/O error occurs during file reading
     * @throws EEAException if all CSV files are invalid
     */
    public List<File> validateFileHeaders(String tableSchemaId, DataSetSchema schema, String originalFileName, List<File> files, String delimiter, String processId, Long datasetId, Long jobId)
            throws IOException, EEAException {
        String error = null;
        int filesCount = files.size();
        List<String> warningList = new ArrayList<>();
        Iterator<File> fileIterator = files.iterator();
        while (fileIterator.hasNext()) {
            File file = fileIterator.next();
            String fileName = file.getName();
            boolean removeFile = false;
            String findTableSchemaId = tableSchemaId == null ? getTableSchemaIdFromFileName(schema, fileName, true) : tableSchemaId;
            String fileType = datasetService.getMimetype(fileName);
            String tableName = datasetSchemaService.getTableSchemaName(String.valueOf(schema.getIdDataSetSchema()), findTableSchemaId);

            if (!fileType.equalsIgnoreCase("csv")) {
                continue;
            }

            String detectedCharset = detectEncoding(file.getAbsolutePath());

            try (Reader reader = new InputStreamReader(new BOMInputStream(new FileInputStream(file)), Charset.forName(detectedCharset))) {
                String headerLine = readHeaderLine(reader);
                String usedDelimiter = (delimiter != null) ? delimiter : String.valueOf(loadDataDelimiter);

                // Original CSV header list.
                List<String> csvHeaders = Pattern.compile(Pattern.quote(usedDelimiter), Pattern.CASE_INSENSITIVE)
                        .splitAsStream(headerLine.replace("\"", ""))
                        .collect(Collectors.toList());

                // Lower case Csv header list for checking.
                List<String> csvHeadersToLower = csvHeaders.stream()
                        .map(s -> s.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toList());

                RecordSchema recordSchema = getRecordSchema(findTableSchemaId, schema);

                // Schema header list.
                List<String> schemaHeaders = recordSchema.getFieldSchema()
                        .stream()
                        .map(FieldSchema::getHeaderName)
                        .collect(Collectors.toList());

                if (csvHeaders.size() == recordSchema.getFieldSchema().size()) {
                    for (FieldSchema fieldSchema : recordSchema.getFieldSchema()) {
                        if (!csvHeadersToLower.contains(fieldSchema.getHeaderName().toLowerCase())) {
                            if(filesCount > 1){
                                warningList.add(JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS.getValue(null));
                            } else {
                                error = EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS;
                            }
                            LOG.info("Mismatch with header:{}. For Job ID:{}. Dataset ID:{} and Table name:{}. Schema headers are:{}, csv headers are:{}.",fieldSchema.getHeaderName(), jobId, datasetId, tableName, schemaHeaders, csvHeaders);
                            removeFile = true;
                            break;
                        }
                    }
                } else {
                    if(filesCount > 1){
                        warningList.add(JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS.getValue(null));
                    } else {
                        error = EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS;
                    }
                    LOG.info("Wrong number of headers. For Job ID:{}. Dataset ID:{} and Table name:{}. Schema headers are:{}, csv headers are:{}.",jobId, datasetId, tableName, schemaHeaders, csvHeaders);
                    removeFile = true;

                }

            } catch (Exception e) {
                LOG.error("Unexpected error reading file {}: {}", file.getName(), e.getMessage());
            }

            if (removeFile) {
                fileIterator.remove();
            }
        }

        if (filesCount == warningList.size()) {
            error = EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS;
            warningList.clear();
        }

        if (error != null || !warningList.isEmpty()) {
            assignJobNotifications(tableSchemaId, originalFileName, processId, datasetId, jobId, error, warningList);
        }

        return files;

    }

    /**
     * Reads the header of a CSV file, up to {@link #MAX_HEADER_LENGTH} characters (CWE-400). A longer
     * header is returned empty, so it never matches the schema.
     *
     * @param reader the reader, at the start of the file
     * @return the header, or null if the file is empty
     * @throws IOException if an I/O error occurs during file reading
     */
    static String readHeaderLine(Reader reader) throws IOException {
        String header = new BufferedReader(new BoundedReader(reader, MAX_HEADER_LENGTH + 1)).readLine();
        return header != null && header.length() > MAX_HEADER_LENGTH ? "" : header;
    }

    /**
     * Moves past one line, with the same line breaks as {@link BufferedReader#readLine()}, but without
     * loading the line in memory (CWE-400).
     *
     * @param reader the reader
     * @return false if there were no more lines
     * @throws IOException if an I/O error occurs during file reading
     */
    static boolean skipLine(BufferedReader reader) throws IOException {
        int character = reader.read();
        if (character == -1) {
            return false;
        }
        while (character != -1 && character != '\n' && character != '\r') {
            character = reader.read();
        }
        if (character == '\r') {
            // "\r\n" is a single line break
            reader.mark(1);
            if (reader.read() != '\n') {
                reader.reset();
            }
        }
        return true;
    }

    /**
     * Validates CSV files by checking that they contain data.
     *
     * @param tableSchemaId the table schema id
     * @param schema the dataset schema
     * @param originalFileName the original file name
     * @param files the list of files to validate; invalid files will be removed from this list
     * @param datasetId the dataset id
     * @throws IOException if an I/O error occurs during file reading
     * @throws EEAException if all CSV files are invalid
     */
    public List<File> validateFileHasData(String tableSchemaId, DataSetSchema schema, String originalFileName, List<File> files, String processId, Long datasetId, Long jobId)
      throws IOException, EEAException {
        String error = null;
        int filesCount = files.size();
        List<String> warningList = new ArrayList<>();
        Iterator<File> fileIterator = files.iterator();
        while (fileIterator.hasNext()) {
            File file = fileIterator.next();

            boolean hasData;

            try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                // anything after the header counts as data
                hasData = skipLine(br) && br.read() != -1;
            }

            String fileName = file.getName();
            String fileType = datasetService.getMimetype(fileName);

            if (!fileType.equalsIgnoreCase("csv")) {
                continue;
            }

            if(!hasData){
                warningList.add(JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY.getValue(null));
                LOG.info("One or more of your import files are empty, so some tables could not be populated with data.");
                fileIterator.remove();
            }
        }

        if (filesCount == warningList.size()) {
            error = EEAErrorMessage.ERROR_IMPORT_EMPTY_FILES;
            warningList.clear();
        }

        if (error != null || !warningList.isEmpty()) {
            assignJobNotifications(tableSchemaId, originalFileName, processId, datasetId, jobId, error, warningList);
        }

        return files;

    }

  /**
   * Validates files by checking that their filename maps to a tableSchemaId.
   * Removes any invalid files from the list and emits notifications.
   *
   * @param tableSchemaId the table schema id
   * @param schema the dataset schema
   * @param originalFileName the original file name
   * @param files the list of files to validate; invalid files will be removed from this list
   * @param processId the process id
   * @param datasetId the dataset id
   * @param jobId the job id
   * @return The filtered list with only files whose name matches a table
   * @throws EEAException If all files are invalid
   */
  private List<File> validateFileNames(String tableSchemaId, DataSetSchema schema, List<File> files, String processId, Long datasetId, Long jobId, String originalFileName) throws EEAException {

    String error = null;
    List<String> warningList = new ArrayList<>();
    int filesCount = files.size();

    Iterator<File> fileIterator = files.iterator();
    while (fileIterator.hasNext()) {
      File file = fileIterator.next();
      String fileName = file.getName();
      boolean remove = false;
      String fileType = datasetService.getMimetype(fileName);

      if (!fileType.equalsIgnoreCase("csv")) {
        continue;
      }

      try {
        String findTableSchemaId = tableSchemaId == null ? getTableSchemaIdFromFileName(schema, fileName, true) : tableSchemaId;
        if (StringUtils.isBlank(findTableSchemaId)) {
          // Remove file if name doesn't match any table.
          remove = true;
          if (filesCount > 1) {
            warningList.add(JobInfoEnum.WARNING_SOME_FILENAMES_DO_NOT_MATCH_TABLES.getValue(null));
          } else {
            error = EEAErrorMessage.ERROR_FILE_NAME_MATCHING;
          }
          LOG.info("Wrong file name for Job ID:{} Dataset ID:{} File:{} - no table name was found that matches the file name.",
              jobId, datasetId, fileName);
        }
      } catch (Exception ex) {
        remove = true;
        if (filesCount > 1) {
          warningList.add(JobInfoEnum.WARNING_SOME_FILENAMES_DO_NOT_MATCH_TABLES.getValue(null));
        } else {
          error = EEAErrorMessage.ERROR_FILE_NAME_MATCHING;
        }
        LOG.error("Error inferring table from file name {}. Job ID:{} Dataset ID:{} Msg:{}",
            fileName, jobId, datasetId, ex.getMessage(), ex);
      }

      if (remove) {
        fileIterator.remove();
      }
    }

    if (filesCount == warningList.size()) {
      error = EEAErrorMessage.ERROR_FILE_NAME_MATCHING;
      warningList.clear();
    }

    if (error != null || !warningList.isEmpty()) {
      assignJobNotifications(tableSchemaId, originalFileName, processId, datasetId, jobId, error, warningList);
    }

    return files;
  }

    private void assignJobNotifications(String tableSchemaId,String originalFileName, String processId, Long datasetId, Long jobId, String error, List<String> warningList) {
        try {
            Long dataflowId = datasetService.getDataFlowIdById(datasetId);
            Map<String, Object> value = new HashMap<>();
            value.put(LiteralConstants.DATASET_ID, datasetId);
            value.put(LiteralConstants.USER,
                    SecurityContextHolder.getContext().getAuthentication().getName());
            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName())
                    .datasetId(datasetId).tableSchemaId(tableSchemaId).fileName(originalFileName).error(error)
                    .build();

            EventType eventType;
            DatasetTypeEnum type = datasetService.getDatasetType(datasetId);

            if (error != null) {

                if (EEAErrorMessage.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS.equals(error)) {
                    jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_IMPORT_FILES_CONTAIN_WRONG_HEADERS, null);
                    eventType = EventType.IMPORT_WRONG_HEADERS_ERROR_EVENT;
                } else if (EEAErrorMessage.ERROR_IMPORT_EMPTY_FILES.equals(error)) {
                    jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_ALL_FILES_ARE_EMPTY, null);
                    eventType = EventType.IMPORT_EMPTY_FILES_ERROR_EVENT;
                } else if (EEAErrorMessage.ERROR_FILE_NAME_MATCHING.equals(error)) {
                  jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_WRONG_FILE_NAME, null);
                  eventType = DatasetTypeEnum.REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                      ? EventType.IMPORT_REPORTING_FAILED_NAMEFILE_EVENT
                      : EventType.IMPORT_DESIGN_FAILED_NAMEFILE_EVENT;
                } else {
                    eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                            ? EventType.IMPORT_REPORTING_FAILED_EVENT
                            : EventType.IMPORT_DESIGN_FAILED_EVENT;
                }

                datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                        DatasetRunningStatusEnum.ERROR_IN_IMPORT);

                processControllerZuul.updateProcess(datasetId, dataflowId,
                        ProcessStatusEnum.CANCELED, ProcessTypeEnum.IMPORT, processId,
                        SecurityContextHolder.getContext().getAuthentication().getName(), defaultImportProcessPriority, null);

                jobControllerZuul.updateJobStatus(jobId, JobStatusEnum.CANCELED);

                kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, value, notificationVO);

            }
            if (warningList.size() > 0) {
                if(warningList.contains(JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS.getValue(null))) {
                    jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.WARNING_SOME_IMPORT_FILES_CONTAIN_WRONG_HEADERS, null);
                    NotificationVO notificationWarning = NotificationVO.builder()
                            .user(SecurityContextHolder.getContext().getAuthentication().getName())
                            .datasetId(datasetId).fileName(originalFileName).build();
                    kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.IMPORT_WRONG_HEADERS_WARNING_EVENT,
                            value, notificationWarning);
                }
                if(warningList.contains(JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY.getValue(null))) {
                    jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.WARNING_SOME_FILES_ARE_EMPTY, null);
                    NotificationVO notificationWarning = NotificationVO.builder()
                      .user(SecurityContextHolder.getContext().getAuthentication().getName())
                      .datasetId(datasetId).fileName(originalFileName).build();
                    kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.IMPORT_EMPTY_FILES_WARNING_EVENT,
                      value, notificationWarning);
                }
                if(warningList.contains(JobInfoEnum.WARNING_SOME_FILENAMES_DO_NOT_MATCH_TABLES.getValue(null))) {
                  jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.WARNING_SOME_FILENAMES_DO_NOT_MATCH_TABLES, null);
                  NotificationVO notificationWarning = NotificationVO.builder()
                      .user(SecurityContextHolder.getContext().getAuthentication().getName())
                      .datasetId(datasetId).fileName(originalFileName).build();
                  kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.IMPORT_NAMEFILE_WARNING_EVENT,
                      value, notificationWarning);
                }
            }

        } catch (EEAException e) {
            LOG.error("RN3-Import file error for datasetId {}", datasetId, e);
        }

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
         * Fme file process.
         *
         * @param datasetId the dataset id
         * @param file the file
         * @param integrationVO the integration VO
         * @param mimeType the mime type
         * @param tableSchemaId the table schema id
         * @param replace the replace
         * @throws IOException Signals that an I/O exception has occurred.
         * @throws EEAException the EEA exception
         */
        public void prepareFmeFileProcess (Long datasetId, File file, IntegrationVO integrationVO,
                String mimeType, String tableSchemaId, boolean replace, Long jobId, String preparationCode) throws IOException, EEAException {

            LOG.info("Start FME-Import process: datasetId={}, integrationVO={}", datasetId, integrationVO);
            Map<String, String> internalParameters = integrationVO.getInternalParameters();

            if(StringUtils.isBlank(preparationCode)) {//SKIP for preparation code
                // Remove the lock so FME will not encounter it while calling back importFileData
                if (!"true".equals(internalParameters.get(IntegrationParams.NOTIFICATION_REQUIRED))
                        || IntegrationOperationTypeEnum.IMPORT_FROM_OTHER_SYSTEM
                        .equals(integrationVO.getOperation())
                        || "zip".equalsIgnoreCase(mimeType)) {
                    Map<String, Object> importFileData = new HashMap<>();
                    importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_FILE_DATA.getValue());
                    importFileData.put(LiteralConstants.DATASETID, datasetId);
                    lockService.removeLockByCriteria(importFileData);
                    Map<String, Object> importBigFileData = new HashMap<>();
                    importBigFileData.put(LiteralConstants.SIGNATURE,
                            LockSignature.IMPORT_BIG_FILE_DATA.getValue());
                    importBigFileData.put(LiteralConstants.DATASETID, datasetId);
                    lockService.removeLockByCriteria(importBigFileData);
                    releaseLockReleasingProcess(datasetId);
                }
            }
            // delete precious data if necessary
            if (replace) {
                wipeDataAsync(datasetId, tableSchemaId, file, integrationVO, jobId, preparationCode);
                LOG.info("Data has been wiped for datasetId {}", datasetId);
            } else {
                Map<String, Object> valuesFME = new HashMap<>();
                valuesFME.put("datasetId", datasetId);
                valuesFME.put("fileName", file);
                valuesFME.put("integrationId", integrationVO.getId());
                valuesFME.put("jobId", jobId);
                valuesFME.put("code", preparationCode);
                kafkaSenderUtils.releaseKafkaEvent(EventType.CONTINUE_FME_PROCESS_EVENT, valuesFME);
            }
        }

        /**
         * Rn 3 file process.
         *
         * @param datasetId the dataset id
         * @param tableSchemaId the table schema id
         * @param datasetSchema the schema
         * @param files the files
         * @param originalFileName the original file name
         * @param replace the replace
         * @param delimiter the delimiter
         * @throws InterruptedException the interrupted exception
         */
        private void rn3FileProcess (Long datasetId,String processId, String tableSchemaId, DataSetSchema datasetSchema,
                List < File > files, String originalFileName,boolean replace, String delimiter)
      throws InterruptedException {
            LOG.info("Start RN3-Import process: datasetId={}, files={}", datasetId, files);

            // delete precious data if necessary
            wipeData(datasetId, tableSchemaId, replace, false);
            LOG.info("Data has been wiped during rn3FileProcess datasetId {}, files {}", datasetId, files);

            // Wait a second before continue to avoid duplicated insertions
            Thread.sleep(1000);

            String error = null;
            boolean guessTableName = null == tableSchemaId;
            boolean errorWrongFilename = false;
            int numberOfWrongFiles = 0;
            for (File file : files) {
                String fileName = file.getName();

                try (InputStream inputStream = new FileInputStream(file)) {

                    if (guessTableName) {
                        tableSchemaId = getTableSchemaIdFromFileName(datasetSchema, fileName, true);
                    }
                    if (!guessTableName || StringUtils.isNotBlank(tableSchemaId)) {
                        LOG.info("Start RN3-Import file: fileName={}, tableSchemaId={}", fileName, tableSchemaId);

                        processFile(datasetId, fileName, inputStream, tableSchemaId, replace, datasetSchema,
                                delimiter);

                        LOG.info("Finish RN3-Import file: fileName={}, tableSchemaId={}", fileName,
                                tableSchemaId);
                    } else {
                        LOG.error(
                                "RN3-Import file failed: fileName={}. There's no table with that fileName", fileName);
                        datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                                DatasetRunningStatusEnum.ERROR_IN_IMPORT);
                        errorWrongFilename = true;
                        numberOfWrongFiles++;
                        if (numberOfWrongFiles == files.size()) {
                            errorWrongFilename = false;
                            throw new EEAException(EEAErrorMessage.ERROR_FILE_NAME_MATCHING);
                        }
                    }
                } catch (IOException | EEAException e) {
                    LOG.error("RN3-Import file failed: fileName={}, tableSchemaId={}", fileName,
                            tableSchemaId, e);
                    error = e.getMessage();
                } catch (Exception e) {
                    LOG.error("Unexpected error! Error in copyLarge for fileName {} datasetId {} and tableSchemaId {}. Message: {}", fileName, datasetId, tableSchemaId, e.getMessage());
                    throw e;
                }
            }

            updateGeometry(datasetId, datasetSchema);

            if (files.size() == 1) {
                finishImportProcess( datasetId, processId, tableSchemaId, originalFileName, error, errorWrongFilename);
            } else {
                finishImportProcess( datasetId, processId, null, originalFileName, error, errorWrongFilename);
            }
            LOG.info("Finished import process for datasetId {} and file {}", datasetId, originalFileName);

        }
        private void rn3FileProcessIntoTasks (Long datasetId, String processId, String tableSchemaId,
                                              DataSetSchema datasetSchema, List <File> files, String originalFileName, boolean replace, String delimiter) throws InterruptedException {
            LOG.info("Start RN3-Import segmentation process: datasetId={}, files={}", datasetId, files);

            // delete precious data if necessary
            wipeData(datasetId, tableSchemaId, replace, false);
            LOG.info("Data has been wiped during rn3FileProcessIntoTasks datasetId {}, files {}", datasetId, files);

            // Wait a second before continue to avoid duplicated insertions
            Thread.sleep(1000);

            String error = null;
            boolean guessTableName = null == tableSchemaId;
            boolean errorWrongFilename = false;
            int numberOfWrongFiles = 0;
            boolean createCsvFinalizationCommand = true;
            for (File file : files) {
                String fileName = file.getName();

                try {

                    if (guessTableName) {
                        tableSchemaId = getTableSchemaIdFromFileName(datasetSchema, fileName, true);
                    }
                    if (!guessTableName || StringUtils.isNotBlank(tableSchemaId)) {
                        LOG.info("Start RN3-Import file: fileName={}, tableSchemaId={}", fileName, tableSchemaId);

                        processFileIntoTasks(datasetId, processId, fileName, file.getPath(), tableSchemaId, replace, datasetSchema,
                                delimiter,createCsvFinalizationCommand, originalFileName);
                        createCsvFinalizationCommand= false;
                        LOG.info("Finish RN3-Import file segmentation into import Tasks: fileName={}, tableSchemaId={}", fileName,
                                tableSchemaId);
                    } else {
                        LOG.error(
                                "RN3-Import file failed: fileName={}. There's no table with that fileName", fileName);
                        datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                                DatasetRunningStatusEnum.ERROR_IN_IMPORT);
                        errorWrongFilename = true;
                        numberOfWrongFiles++;
                        if (numberOfWrongFiles == files.size()) {
                            errorWrongFilename = false;
                            DatasetTypeEnum type = datasetService.getDatasetType(datasetId);
                            EventType eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                                    ? EventType.IMPORT_REPORTING_FAILED_NAMEFILE_EVENT
                                    : EventType.IMPORT_DESIGN_FAILED_NAMEFILE_EVENT;

                            datasetService.failImportJobAndProcess(processId, datasetId, tableSchemaId, fileName, eventType, JobInfoEnum.ERROR_WRONG_FILE_NAME);
                            throw new EEAException(EEAErrorMessage.ERROR_FILE_NAME_MATCHING);
                        }
                    }
                } catch (IOException | EEAException e) {
                    LOG.error("RN3-Import file failed: fileName={}, tableSchemaId={}", fileName,
                            tableSchemaId, e);
                    error = e.getMessage();
                }
            }

            // VG-052: if a file failed and no import task was queued, nothing else will close the
            // import, so finish it here (status ERROR_IN_IMPORT, notification, locks incl. release lock).
            if (error != null && createCsvFinalizationCommand) {
                finishImportProcess(datasetId, processId, tableSchemaId, originalFileName, error, false);
            }

        }
        /**
         * Gets the table schema id from file name.
         *
         * @param schema the schema
         * @param fileName the file name
         * @param ignoreCase the ignoreCase
         * @return the table schema id from file name
         * @throws EEAException the EEA exception
         */
        public String getTableSchemaIdFromFileName(DataSetSchema schema, String fileName, Boolean ignoreCase)
      throws EEAException {
            String tableSchemaId = "";
            String tableName = fileName.substring(0, fileName.lastIndexOf((".")));
            for (TableSchema tableSchema : schema.getTableSchemas()) {
                if(ignoreCase) {
                    if (tableSchema.getNameTableSchema().equalsIgnoreCase(tableName)) {
                        tableSchemaId = tableSchema.getIdTableSchema().toString();
                    }
                }
                else{
                    if (tableSchema.getNameTableSchema().equals(tableName)) {
                        tableSchemaId = tableSchema.getIdTableSchema().toString();
                    }
                }
            }
            return tableSchemaId;
        }

        /**
         * Finish import process conditionally.
         *
         * @param datasetId the dataset id
         * @param tableSchemaId the table schema id
         * @param originalFileName the original file name
         * @param error the error
         * @param errorWrongFilename the error wrong filename
         */
        public void finishImportProcess ( Long datasetId, String processId, String tableSchemaId, String originalFileName, String error,boolean errorWrongFilename){
            try {
                releaseLockAndDeleteImportFileDirectory(datasetId);

                final Long dataflowId = datasetService.getDataFlowIdById(datasetId);

                Map<String, Object> value = new HashMap<>();
                value.put(LiteralConstants.DATASET_ID, datasetId);
                value.put(LiteralConstants.USER,
                        SecurityContextHolder.getContext().getAuthentication().getName());
                NotificationVO notificationVO = NotificationVO.builder()
                        .user(SecurityContextHolder.getContext().getAuthentication().getName())
                        .datasetId(datasetId).tableSchemaId(tableSchemaId).fileName(originalFileName).error(error)
                        .build();

                EventType eventType;
                DatasetTypeEnum type = datasetService.getDatasetType(datasetId);
                Long jobId = jobProcessControllerZuul.findJobIdByProcessId(processId);
                JobStatusEnum jobStatus;
                if (null != error) {
                    if (EEAErrorMessage.ERROR_FILE_NAME_MATCHING.equals(error)) {
                        eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                                ? EventType.IMPORT_REPORTING_FAILED_NAMEFILE_EVENT
                                : EventType.IMPORT_DESIGN_FAILED_NAMEFILE_EVENT;
                    } else if (EEAErrorMessage.ERROR_FILE_NO_HEADERS_MATCHING.equals(error)) {
                        eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                                ? EventType.IMPORT_REPORTING_FAILED_NO_HEADERS_MATCHING_EVENT
                                : EventType.IMPORT_DESIGN_FAILED_NO_HEADERS_MATCHING_EVENT;
                    } else {
                        eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                                ? EventType.IMPORT_REPORTING_FAILED_EVENT
                                : EventType.IMPORT_DESIGN_FAILED_EVENT;
                    }
                    datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                            DatasetRunningStatusEnum.ERROR_IN_IMPORT);
                    processControllerZuul.updateProcess(datasetId, dataflowId,
                            ProcessStatusEnum.CANCELED, ProcessTypeEnum.IMPORT, processId,
                            SecurityContextHolder.getContext().getAuthentication().getName(), defaultImportProcessPriority, null);


                    jobStatus = JobStatusEnum.CANCELED;
                } else {
                    datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                            DatasetRunningStatusEnum.IMPORTED);

                    eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                            ? EventType.IMPORT_REPORTING_COMPLETED_EVENT
                            : EventType.IMPORT_DESIGN_COMPLETED_EVENT;

                    processControllerZuul.updateProcess(datasetId, dataflowId,
                            ProcessStatusEnum.FINISHED, ProcessTypeEnum.IMPORT, processId,
                            SecurityContextHolder.getContext().getAuthentication().getName(), defaultImportProcessPriority, null);


                    jobStatus = JobStatusEnum.FINISHED;
                }

                if (jobId!=null) {
                    jobControllerZuul.updateJobStatus(jobId, jobStatus);
                }

                kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, value, notificationVO);
                // If importing a zip a file doesn't match with the table and the process ignores it, we send
                // a warning notification
                if (errorWrongFilename) {
                    NotificationVO notificationWarning = NotificationVO.builder()
                            .user(SecurityContextHolder.getContext().getAuthentication().getName())
                            .datasetId(datasetId).fileName(originalFileName).build();
                    kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.IMPORT_NAMEFILE_WARNING_EVENT,
                            value, notificationWarning);
                }
            } catch (EEAException e) {
                LOG.error("RN3-Import file error for datasetId {}", datasetId, e);

            }
        }


    public void finishImportProcessV2 (Long taskId,Long dataflowId, Long datasetId, String processId, String tableSchemaId,
                                       String originalFileName, String error,boolean errorWrongFilename){

        Optional<Task> task = taskRepository.findById(taskId);
        try {
            LOG.info("About to Release Lock for TaskId:"+taskId + " ProcessId:"+processId);
            releaseLockAndDeleteImportFileDirectory(datasetId);

            if(task.isPresent()){
                this.updateTask(task.get().getId(), ProcessStatusEnum.FINISHED, new Date());
            }
            Map<String, Object> value = new HashMap<>();
            value.put(LiteralConstants.DATASET_ID, datasetId);
            value.put(LiteralConstants.USER,
                    SecurityContextHolder.getContext().getAuthentication().getName());
            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName())
                    .datasetId(datasetId).tableSchemaId(tableSchemaId).fileName(originalFileName).error(error)
                    .build();

            EventType eventType;
            DatasetTypeEnum type = datasetService.getDatasetType(datasetId);

            Long jobId = jobProcessControllerZuul.findJobIdByProcessId(processId);
            JobStatusEnum jobStatus;
            if (null != error) {
                if (EEAErrorMessage.ERROR_FILE_NAME_MATCHING.equals(error)) {
                    jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_WRONG_FILE_NAME, null);
                    eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                            ? EventType.IMPORT_REPORTING_FAILED_NAMEFILE_EVENT
                            : EventType.IMPORT_DESIGN_FAILED_NAMEFILE_EVENT;
                } else if (EEAErrorMessage.ERROR_FILE_NO_HEADERS_MATCHING.equals(error)) {
                    jobControllerZuul.updateJobInfo(jobId, JobInfoEnum.ERROR_NO_HEADERS_MATCHING, null);
                    eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                            ? EventType.IMPORT_REPORTING_FAILED_NO_HEADERS_MATCHING_EVENT
                            : EventType.IMPORT_DESIGN_FAILED_NO_HEADERS_MATCHING_EVENT;
                } else {
                    eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                            ? EventType.IMPORT_REPORTING_FAILED_EVENT
                            : EventType.IMPORT_DESIGN_FAILED_EVENT;
                }
                datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                        DatasetRunningStatusEnum.ERROR_IN_IMPORT);
                this.updateTask(taskId, ProcessStatusEnum.CANCELED, new Date());
                processControllerZuul.updateProcess(datasetId, dataflowId,
                        ProcessStatusEnum.CANCELED, ProcessTypeEnum.IMPORT, processId,
                        SecurityContextHolder.getContext().getAuthentication().getName(), defaultImportProcessPriority, null);

                jobStatus = JobStatusEnum.CANCELED;
            } else {
                datasetMetabaseService.updateDatasetRunningStatus(datasetId,
                        DatasetRunningStatusEnum.IMPORTED);
                this.updateTask(taskId, ProcessStatusEnum.FINISHED, new Date());

                processControllerZuul.updateProcess(datasetId, dataflowId,
                        ProcessStatusEnum.FINISHED, ProcessTypeEnum.IMPORT, processId,
                        SecurityContextHolder.getContext().getAuthentication().getName(), defaultImportProcessPriority, null);

                eventType = REPORTING.equals(type) || DatasetTypeEnum.TEST.equals(type)
                        ? EventType.IMPORT_REPORTING_COMPLETED_EVENT
                        : EventType.IMPORT_DESIGN_COMPLETED_EVENT;

                jobStatus = JobStatusEnum.FINISHED;
            }

            if (jobId!=null) {
                jobControllerZuul.updateJobStatus(jobId, jobStatus);
            }

            kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, value, notificationVO);
            // If importing a zip a file doesn't match with the table and the process ignores it, we send
            // a warning notification
            if (errorWrongFilename) {
                NotificationVO notificationWarning = NotificationVO.builder()
                        .user(SecurityContextHolder.getContext().getAuthentication().getName())
                        .datasetId(datasetId).fileName(originalFileName).build();
                kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.IMPORT_NAMEFILE_WARNING_EVENT,
                        value, notificationWarning);
            }
        } catch (EEAException e) {
            LOG.error("RN3-Import file error for datasetId {}", datasetId, e);
            if(task.isPresent()){
                this.updateTask(task.get().getId(), ProcessStatusEnum.CANCELED, new Date());
            }
        }
    }

        public void reinitializeCsvSegmentedReaderStrategy ( char delimiter, FileCommonUtils fileCommon, Long datasetId,
        int fieldMaxLength, String providerCode,String tableName){
            this.csvSegmentedReaderStrategy = new CSVSegmentedReaderStrategy(delimiter, fileCommon, datasetId, fieldMaxLength, providerCode, maximumSpatialFieldSize, releaseFieldLimitWarningComponent, tableName);
        }

        @Transactional
        public void updateTask (Long taskId, ProcessStatusEnum status, Date finishDate){
            taskRepository.updateStatusAndFinishDate(taskId, status.toString(), finishDate);
        }

        /**
         * Gets the integration VO.
         *
         * @param integrationId the integration id
         * @return the integration VO
         */
        public IntegrationVO getIntegrationVO (Long integrationId){
            return integrationController.findIntegrationById(integrationId);
        }

        /**
         * Wipe data.
         *
         * @param datasetId the dataset id
         * @param tableSchemaId the table schema id
         * @param delete the delete
         * @param deleteReferenceTables the deleteReferenceTables
         */
        private void wipeData (Long datasetId, String tableSchemaId,boolean delete, Boolean deleteReferenceTables){
            if (delete) {
                if (null != tableSchemaId) {
                    datasetService.deleteTableBySchema(tableSchemaId, datasetId, deleteReferenceTables);
                } else {
                    datasetService.deleteImportData(datasetId, true);
                }
            }
        }

        /**
         * Wipe data async.
         *
         * @param datasetId the dataset id
         * @param tableSchemaId the table schema id
         * @param file the file
         * @param integrationVO the integration VO
         * @param jobId the job id
         */
        @Async
        public void wipeDataAsync (Long datasetId, String tableSchemaId, File file,
                IntegrationVO integrationVO, Long jobId, String preparationCode){
            // Skip relational wipe for preparation datasets
            if (StringUtils.isBlank(preparationCode)) {

                if (null != tableSchemaId) {
                    datasetService.deleteTableBySchema(tableSchemaId, datasetId, false);
                } else {
                    datasetService.deleteImportData(datasetId, true);
                }
            }

            Map<String, Object> valuesFME = new HashMap<>();
            valuesFME.put("datasetId", datasetId);
            valuesFME.put("fileName", file);
            valuesFME.put("integrationId", integrationVO.getId());
            valuesFME.put("jobId", jobId);
            kafkaSenderUtils.releaseKafkaEvent(EventType.CONTINUE_FME_PROCESS_EVENT, valuesFME);
        }


        /**
         * Fill table id.
         *
         * @param idTableSchema the id table schema
         * @param listTableValues the list table values
         * @param oldTableId the old table id
         */
        private void fillTableId ( final String idTableSchema, final List<TableValue> listTableValues,
        Long oldTableId){
            if (oldTableId != null) {
                listTableValues.stream()
                        .filter(tableValue -> tableValue.getIdTableSchema().equals(idTableSchema))
                        .forEach(tableValue -> tableValue.setId(oldTableId));
            }
        }

        /**
         * Process file.
         *
         * @param datasetId the dataset id
         * @param fileName the file name
         * @param is the is
         * @param idTableSchema the id table schema
         * @param replace the replace
         * @param schema the schema
         * @param delimiter the delimiter
         * @return the data set VO
         * @throws EEAException the EEA exception
         * @throws IOException Signals that an I/O exception has occurred.
         */
        private void processFile (@DatasetId Long datasetId, String fileName, InputStream is,
                String idTableSchema,boolean replace, DataSetSchema schema, String delimiter) throws EEAException, IOException {
            // obtains the file type from the extension
            if (fileName == null) {
                throw new EEAException(EEAErrorMessage.FILE_NAME);
            }
            final String mimeType = datasetService.getMimetype(fileName).toLowerCase();
            // validates file types for the data load
            validateFileType(mimeType);

            try {
                // Get the partition for the partiton id
                final PartitionDataSetMetabase partition = obtainPartition(datasetId, USER);

                // Get the dataFlowId from the metabase
                final Long dataflowId = datasetService.getDataFlowIdById(datasetId);

                // create the right file parser for the file type
                final IFileParseContext context =
                        fileParserFactory.createContext(mimeType, datasetId, delimiter);
                LOG.info("RN3 Import process: context has been created for datasetId {}", fileName, datasetId);

                ConnectionDataVO connectionDataVO = recordStoreControllerZuul
                        .getConnectionToDataset(LiteralConstants.DATASET_PREFIX + datasetId);

                context.parse(is, dataflowId, partition.getId(), idTableSchema, datasetId, fileName, replace,
                        schema, connectionDataVO);
                LOG.info("RN3 Import process: context has been parsed for datasetId {}", fileName, datasetId);

            } catch (Exception e) {
                LOG.error("Error in RN3 Import process: processing file for datasetId {}", datasetId, e);
                throw e;
            } finally {
                is.close();
            }
        }

        public void importCsvFileChunk (@DatasetId Long datasetId, String fileName, InputStream is, Long partitionId,
                String idTableSchema,boolean replace, DataSetSchema schema, String delimiter, Long startLine, Long
        endLine,CsvFileChunkRecoveryDetails csvFileChunkRecoveryDetails)  throws EEAException, IOException {
            if (fileName == null) {
                throw new EEAException(EEAErrorMessage.FILE_NAME);
            }
            final String mimeType = datasetService.getMimetype(fileName).toLowerCase();
            // validates file types for the data load
            validateFileType(mimeType);

            try {
                // Get the partition for the partiton id
                final PartitionDataSetMetabase partition = obtainPartition(datasetId, USER);

                // Get the dataFlowId from the metabase
                final Long dataflowId = datasetService.getDataFlowIdById(datasetId);

                ConnectionDataVO connectionDataVO = recordStoreControllerZuul
                        .getConnectionToDataset(LiteralConstants.DATASET_PREFIX + datasetId);

                LOG.info("CSV Import File Chunk start: startLine:{} ,endLine:{} ,datasetId:{}, filename:{}",startLine,endLine,datasetId,fileName);
                this.csvSegmentedReaderStrategy.parseFile(is, startLine, endLine, partitionId, idTableSchema, datasetId,
                        fileName, replace, schema, connectionDataVO, csvFileChunkRecoveryDetails);
            } catch (Exception e) {
                LOG.error("CSV Import File Chunk Error:",e);
                throw e;
            } finally {
                is.close();
            }
        }

        private void processFileIntoTasks (@DatasetId Long datasetId, String processId, String fileName, String filePath, String idTableSchema,
                                           boolean replace, DataSetSchema schema, String delimiter, Boolean createCsvFinalizationCommand, String originalFileName) throws EEAException, IOException {
            // obtains the file type from the extension
            if (fileName == null) {
                throw new EEAException(EEAErrorMessage.FILE_NAME);
            }
            String fileExtension = datasetService.getMimetype(originalFileName).toLowerCase();
            String linesToBeInserted = "";

            final String mimeType = datasetService.getMimetype(fileName).toLowerCase();
            // validates file types for the data load
            validateFileType(mimeType);
            final Long dataflowId = datasetService.getDataFlowIdById(datasetId);

            ConnectionDataVO connectionDataVO = recordStoreControllerZuul
                    .getConnectionToDataset(LiteralConstants.DATASET_PREFIX + datasetId);

            try {
                // Get the partition for the partiton id
                final PartitionDataSetMetabase partition = obtainPartition(datasetId, USER);
                DataSetMetabase dataSetMetabase = dataSetMetabaseMapper.classToEntity(datasetMetabaseService.findDatasetMetabase(datasetId));

                if (FileTypeEnum.getEnum(mimeType.toLowerCase()) == CSV) {


                    BufferedReader reader = new BufferedReader(new FileReader(filePath));
                    long lines = 0;
                    long startBatchLine = 0;
                    long batchCounter = 0;
                    while (skipLine(reader)) {
                        if (batchCounter == 5000) {
                            this.addImportTaskToProcess(filePath, partition.getId(), idTableSchema,dataflowId, datasetId, fileName, replace,
                                    schema, connectionDataVO, startBatchLine, lines, processId, EventType.COMMAND_IMPORT_CSV_FILE_CHUNK_TO_DATASET, delimiter);
                            //reset start-end lines
                            startBatchLine = lines;

                            batchCounter = 0;
                        }
                        lines++;
                        batchCounter++;
                    }
                    if (batchCounter <= 5000 && batchCounter >0) {
                        // left overs if the last batch is less than 5000
                        this.addImportTaskToProcess(filePath, partition.getId(), idTableSchema,dataflowId, datasetId, fileName, replace,
                                schema, connectionDataVO, lines-batchCounter, lines, processId, EventType.COMMAND_IMPORT_CSV_FILE_CHUNK_TO_DATASET, delimiter);
                     }
                    if(createCsvFinalizationCommand) {
                        //THis is the last event, to signal the end of the process.
                        this.addImportTaskToProcess(filePath, partition.getId(), idTableSchema, dataflowId, datasetId, fileName, replace,
                                schema, connectionDataVO, 0l, 0l, processId, EventType.COMMAND_FINALIZE_CSV_FILE_IMPORT_TO_DATASET, delimiter);
                    }
                    reader.close();
                    long numberOfRecords = lines - 1;//we remove the header to find the real number of records
                    linesToBeInserted = String.valueOf(numberOfRecords);
                }
                if (FileTypeEnum.getEnum(mimeType.toLowerCase()) == FileTypeEnum.XLSX) {
                    this.addExcelImportTaskToProcess(filePath, partition.getId(), idTableSchema,dataflowId, datasetId, fileName, replace,
                            schema, connectionDataVO, processId, EventType.COMMAND_IMPORT_EXCEL_FILE_TO_DATASET, delimiter);
                }

                if (FileTypeEnum.getEnum(mimeType.toLowerCase()) != CSV
                        && FileTypeEnum.getEnum(mimeType.toLowerCase()) != FileTypeEnum.XLSX) {
                    throw new InvalidFileException(EEAErrorMessage.FILE_FORMAT);
                }

                parquetConverterService.updateImportStatistics(idTableSchema, linesToBeInserted, dataSetMetabase, fileExtension);
            } catch (Exception e) {
                LOG.error("error processing file", e);
                throw e;
            }
        }

    @Transactional
    void addImportTaskToProcess(String filePath, Long partitionId,String idTableSchema,Long dataflowId,Long datasetId, String fileName,boolean replace,
                                DataSetSchema schema, ConnectionDataVO connectionDataVO,Long startLine,Long endLine,
                                final String processId, final EventType eventType,String delimiter) {
        if(true){
            EEAEventVO eeaEventVO = new EEAEventVO();
            eeaEventVO.setEventType(eventType);

            final Map<String, Object> value = new LinkedHashMap<>();
            value.put("processId", processId);
            value.put("user", SecurityContextHolder.getContext().getAuthentication().getName());
            value.put("token",
                    String.valueOf(SecurityContextHolder.getContext().getAuthentication().getCredentials()));
            value.put("filePath",filePath);
            value.put("partitionId",partitionId.toString());
            value.put("idTableSchema",idTableSchema);
            value.put("datasetId",datasetId);
            value.put("dataflowId",dataflowId);

            value.put("fileName",fileName);
            value.put("replace",replace);
            value.put("DataSetSchema",schema);
            value.put("ConnectionDataVO",connectionDataVO);
            value.put("startLine",startLine.toString());
            value.put("endLine",endLine.toString());
            value.put("delimiter",delimiter);


            eeaEventVO.setData(value);
            ObjectMapper objectMapper = new ObjectMapper();
            String json = "";
            try {
                json = objectMapper.writeValueAsString(eeaEventVO);
                Task task = new Task(null, processId, ProcessStatusEnum.IN_QUEUE, TaskType.IMPORT_TASK, new Date(), null, null,
                        json, 0);
                taskRepository.saveAndFlush(task);
            } catch (JsonProcessingException e) {
                LOG.error("error processing json");
            }

        }
    }

    @Transactional
    void addExcelImportTaskToProcess(String filePath, Long partitionId,String idTableSchema,Long dataflowId,Long datasetId, String fileName,boolean replace,
                                DataSetSchema schema, ConnectionDataVO connectionDataVO,
                                final String processId, final EventType eventType,String delimiter) {
        if(true){
            EEAEventVO eeaEventVO = new EEAEventVO();
            eeaEventVO.setEventType(eventType);

            final Map<String, Object> value = new LinkedHashMap<>();
            value.put("processId", processId);
            value.put("user", SecurityContextHolder.getContext().getAuthentication().getName());
            value.put("token",
                    String.valueOf(SecurityContextHolder.getContext().getAuthentication().getCredentials()));
            value.put("filePath",filePath);
            value.put("partitionId",partitionId);
            value.put("idTableSchema",idTableSchema);
            value.put("dataflowId",dataflowId);

            value.put("datasetId",datasetId);
            value.put("fileName",fileName);
            value.put("replace",replace);
            value.put("DataSetSchema",schema);
            value.put("ConnectionDataVO",connectionDataVO);


            eeaEventVO.setData(value);
            ObjectMapper objectMapper = new ObjectMapper();
            String json = "";
            try {
                json = objectMapper.writeValueAsString(eeaEventVO);
                Task task = new Task(null, processId, ProcessStatusEnum.IN_QUEUE, TaskType.IMPORT_TASK, new Date(), null, null,
                        json, 0);
                taskRepository.saveAndFlush(task);
            } catch (JsonProcessingException e) {
                LOG.error("error processing json");
            }
        }
    }

        /**
         * Validate file type.
         *
         * @param mimeType the mime type
         * @throws EEAException the EEA exception
         */
        public void validateFileType(final String mimeType) throws EEAException {
            // files that will be accepted: csv, xml, xls, xlsx
            switch (FileTypeEnum.getEnum(mimeType)) {
                case CSV:
                    break;
                case XML:
                    break;
                case XLS:
                    break;
                case XLSX:
                    break;
                default:
                    throw new InvalidFileException(EEAErrorMessage.FILE_FORMAT);
            }
        }


        /**
         * Generate file.
         *
         * @param datasetId the dataset id
         * @param mimeType the mime type
         * @param files the files
         * @param includeZip the include zip
         * @param datasetType the dataset type
         * @throws IOException Signals that an I/O exception has occurred.
         * @throws EEAException the EEA exception
         */
        private void generateFile (Long datasetId, String mimeType, Map < String,byte[]>files,
        boolean includeZip, DatasetTypeEnum datasetType) throws IOException, EEAException {

            DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);
            String nameDataset = dataset.getDataSetName();
            String nameFile = "";
            // create folder if doesn't exist to save the file
            File fileFolderProvider = new File(pathPublicFile, "dataset-" + datasetId);
            fileFolderProvider.mkdirs();

            // make the zip
            if (includeZip) {
                nameFile = nameDataset + ".zip";
                if(nameFile.contains("/")){
                    //replace slash
                    nameFile = nameFile.replaceAll("/", "_");
                }
                // we create the file.zip
                File fileWriteZip = new File(new File(pathPublicFile, "dataset-" + datasetId), nameFile);

                try (ZipOutputStream out =
                             new ZipOutputStream(new FileOutputStream(fileWriteZip.toString()))) {
                    // we get the dataschema and check every table to see if there's any field attachemnt

                    DataSetSchema dataSetSchema =
                            schemasRepository.findByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));
                    for (TableSchema tableSchema : dataSetSchema.getTableSchemas()) {

                        // we find if in any table have one field type ATTACHMENT
                        List<FieldSchema> fieldSchemaAttachment = tableSchema.getRecordSchema().getFieldSchema()
                                .stream().filter(field -> DataType.ATTACHMENT.equals(field.getType()))
                                .collect(Collectors.toList());
                        if (!CollectionUtils.isEmpty(fieldSchemaAttachment)) {
                            // We took every field for every table
                            for (FieldSchema fieldAttach : fieldSchemaAttachment) {
                                TenantResolver
                                        .setTenantName(String.format(LiteralConstants.DATASET_FORMAT_NAME, datasetId));
                                List<AttachmentValue> attachmentValue =
                                        attachmentRepository.findAllByIdFieldSchemaAndValueIsNotNull(
                                                fieldAttach.getIdFieldSchema().toString());

                                // if there are filled we create a folder and inside of any folder we create the
                                // fields
                                if (!CollectionUtils.isEmpty(attachmentValue)) {
                                    LOG.info(
                                            "Generating zip file with attachments. Found in tableSchema with id {}, field {}",
                                            tableSchema.getIdTableSchema(), fieldAttach.getIdFieldSchema());

                                    for (AttachmentValue attachment : attachmentValue) {
                                        try {
                                            ZipEntry eFieldAttach = new ZipEntry(
                                                    tableSchema.getNameTableSchema() + "/" + attachment.getFileName());
                                            out.putNextEntry(eFieldAttach);
                                            out.write(attachment.getContent(), 0, attachment.getContent().length);
                                        } catch (ZipException e) {
                                            LOG.info("Error adding file to the zip {} because already exists",
                                                    attachment.getFileName(), e);
                                        }
                                    }
                                    out.closeEntry();
                                }
                            }
                        }
                    }

                    for (Entry<String, byte[]> entry : files.entrySet()) {
                        // Creating the name of the files inside the zip
                        String nameFileXlsxCsv = "";
                        if (entry.getKey() == null) {
                            nameFileXlsxCsv = nameDataset;
                        } else {
                            nameFileXlsxCsv =
                                    entry.getKey().substring(entry.getKey().indexOf("_") + 1, entry.getKey().length());
                        }
                        if (FileTypeEnum.VALIDATIONS.getValue().equals(mimeType)) {
                            mimeType = FileTypeEnum.XLSX.getValue();
                        }
                        // Adding the xlsx/csv file to the zip
                        ZipEntry e = new ZipEntry(nameFileXlsxCsv + "." + mimeType);
                        out.putNextEntry(e);
                        out.write(entry.getValue(), 0, entry.getValue().length);
                        out.closeEntry();
                    }
                    LOG.info("Creating file {} in the route ", fileWriteZip);
                } catch (Exception e) {
                    LOG.error("Unexpected error! Error in generateFile for datasetId {}. Message: {}", datasetId, e.getMessage());
                    throw e;
                }
            }
            // only the xlsx file
            else {
                if (FileTypeEnum.VALIDATIONS.getValue().equals(mimeType)) {
                    mimeType = FileTypeEnum.XLSX.getValue();
                }
                nameFile = nameDataset + "." + mimeType;
                if(nameFile.contains("/")){
                    //replace slash
                    nameFile = nameFile.replaceAll("/", "_");
                }
                File fileWrite = new File(new File(pathPublicFile, "dataset-" + datasetId), nameFile);
                try (OutputStream out = new FileOutputStream(fileWrite.toString())) {
                    for (Entry<String, byte[]> entry : files.entrySet()) {
                        out.write(entry.getValue(), 0, entry.getValue().length);
                    }
                } catch (Exception e) {
                    LOG.error("Unexpected error! Error in generateFile when writing file for datasetId {}. Message: {}", datasetId, e.getMessage());
                    throw e;
                }
            }
            // Send notification
            NotificationVO notificationVO = NotificationVO.builder()
                    .user(SecurityContextHolder.getContext().getAuthentication().getName()).datasetId(datasetId)
                    .datasetName(nameFile).datasetType(datasetType).build();

            kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.EXPORT_DATASET_COMPLETED_EVENT, null,
                    notificationVO);

        }


        /**
         * Table value for.
         *
         * @param datasetId the dataset id
         * @param dataset the dataset
         * @param readOnlyTables the read only tables
         * @param fixedNumberTables the fixed number tables
         * @param allRecords the all records
         * @param tableWithAttachmentFieldSet the table with attachment field set
         * @param dataSetSchema the dataset schema
         */
        private void tableValueFor (Long datasetId, DatasetValue dataset, List < String > readOnlyTables,
                List < String > fixedNumberTables, List < RecordValue > allRecords,
                Set < String > tableWithAttachmentFieldSet, DataSetSchema dataSetSchema){
            for (TableValue tableValue : dataset.getTableValues()) {
                // Check if the table with idTableSchema has been populated already
                Long oldTableId =
                        datasetService.findTableIdByTableSchema(datasetId, tableValue.getIdTableSchema());
                fillTableId(tableValue.getIdTableSchema(), dataset.getTableValues(), oldTableId);
                DatasetTypeEnum datasetType = datasetService.getDatasetType(datasetId);
                if ((!readOnlyTables.contains(tableValue.getIdTableSchema())
                        && !fixedNumberTables.contains(tableValue.getIdTableSchema()))
                || datasetType.equals(DatasetTypeEnum.REFERENCE) || dataSetSchema.isReferenceDataset()) {
                    // Put an empty value to the field if it's an attachment type if and only if table has
                    // fields of this type
                    if (tableWithAttachmentFieldSet.contains(tableValue.getIdTableSchema())) {
                        LOG.warn("Table {} and id schema {} contains attachment field, processing",
                                tableValue.getId(), tableValue.getIdTableSchema());
                        tableValue.getRecords().stream().forEach(r -> {
                            r.getFields().stream().forEach(f -> {
                                switch (f.getType()) {
                                    case ATTACHMENT:
                                        f.setValue("");
                                        break;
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
                                        if (null != f.getValue() && f.getValue().length() >= fieldMaxLength) {
                                            f.setValue(f.getValue().substring(0, fieldMaxLength));
                                        } else {
                                            f.setValue(f.getValue());
                                        }
                                }
                            });
                        });
                    }
                    allRecords.addAll(tableValue.getRecords());
                } else if (!readOnlyTables.contains(tableValue.getIdTableSchema())
                        && fixedNumberTables.contains(tableValue.getIdTableSchema())) {
                    ObjectId tableSchemaIdTemp = new ObjectId(tableValue.getIdTableSchema());
                    TableSchema tableSchema = dataSetSchema.getTableSchemas().stream()
                            .filter(tableSchemaIt -> tableSchemaIt.getIdTableSchema().equals(tableSchemaIdTemp))
                            .findFirst().orElse(null);
                    if (tableSchema != null) {
                        datasetService.updateRecordsWithConditions(tableValue.getRecords(), datasetId,
                                tableSchema);
                    }
                }
                if (null == oldTableId) {
                    tableRepository.saveAndFlush(tableValue);
                }
            }
        }

        /**
         * Etl table for.
         *
         * @param etlDatasetVO the etl dataset VO
         * @param provider the provider
         * @param partition the partition
         * @param tableMap the table map
         * @param fieldMap the field map
         * @param dataset the dataset
         * @param tables the tables
         * @param readOnlyTables the read only tables
         * @param fixedNumberTables the fixed number tables
         * @param datasetType the dataset type
         * @param replaceData the replaceData
         */
        private void etlTableFor (ETLDatasetVO etlDatasetVO, DataProviderVO provider,
        final PartitionDataSetMetabase partition, Map<String, TableSchema > tableMap,
                Map < String, FieldSchema > fieldMap, DatasetValue dataset, List < TableValue > tables,
                List < String > readOnlyTables, List < String > fixedNumberTables, DatasetTypeEnum datasetType, Boolean replaceData){
            for (ETLTableVO etlTable : etlDatasetVO.getTables()) {
                etlBuildEntity(provider, partition, tableMap, fieldMap, dataset, tables, etlTable,
                        datasetType);
                // Check if table is read Only and save into a list
                TableSchema tableSchema = tableMap.get(etlTable.getTableName().toLowerCase());

                // if needed remove already existing data from table
                if(replaceData){
                    wipeData(dataset.getId(), String.valueOf(tableSchema.getIdTableSchema()), true, true);
                }

                if (tableSchema != null && Boolean.TRUE.equals(tableSchema.getReadOnly())) {
                    readOnlyTables.add(tableSchema.getIdTableSchema().toString());
                }
                if (!DatasetTypeEnum.DESIGN.equals(datasetType) && tableSchema != null
                        && Boolean.TRUE.equals(tableSchema.getFixedNumber())) {
                    fixedNumberTables.add(tableSchema.getIdTableSchema().toString());
                }
            }
        }

        /**
         * Etl build entity.
         *
         * @param provider the provider
         * @param partition the partition
         * @param tableMap the table map
         * @param fieldMap the field map
         * @param dataset the dataset
         * @param tables the tables
         * @param etlTable the etl table
         * @param datasetType the dataset type
         */
        private void etlBuildEntity (DataProviderVO provider,final PartitionDataSetMetabase partition,
        Map<String, TableSchema> tableMap, Map<String, FieldSchema > fieldMap, DatasetValue dataset,
                List < TableValue > tables, ETLTableVO etlTable, DatasetTypeEnum datasetType){
            TableValue table = new TableValue();
            TableSchema tableSchema = tableMap.get(etlTable.getTableName().toLowerCase());
            if (tableSchema != null) {
                table.setIdTableSchema(tableSchema.getIdTableSchema().toString());
                List<RecordValue> records = new ArrayList<>();
                for (ETLRecordVO etlRecord : etlTable.getRecords()) {
                    RecordValue recordValue = new RecordValue();
                    recordValue.setIdRecordSchema(tableMap.get(etlTable.getTableName().toLowerCase())
                            .getRecordSchema().getIdRecordSchema().toString());
                    recordValue.setTableValue(table);
                    List<FieldValue> fieldValues = new ArrayList<>();
                    List<String> idSchema = new ArrayList<>();
                    etlFieldBuildFor(fieldMap, dataset, tableSchema, etlRecord, recordValue, fieldValues,
                            idSchema, datasetType);
                    // set the fields if not declared in the records
                    setMissingField(
                            tableMap.get(etlTable.getTableName().toLowerCase()).getRecordSchema().getFieldSchema(),
                            fieldValues, idSchema, recordValue);
                    recordValue.setFields(fieldValues);
                    recordValue.setDatasetPartitionId(partition.getId());
                    recordValue.setDataProviderCode(provider != null ? provider.getCode() : null);
                    records.add(recordValue);
                }
                table.setRecords(records);
                tables.add(table);
                table.setDatasetId(dataset);
            }
        }

        /**
         * Etl field build for.
         *
         * @param fieldMap the field map
         * @param dataset the dataset
         * @param tableSchema the table schema
         * @param etlRecord the etl record
         * @param recordValue the record value
         * @param fieldValues the field values
         * @param idFieldSchemas the id field schemas
         * @param datasetType the dataset type
         */
        private void etlFieldBuildFor (Map < String, FieldSchema > fieldMap, DatasetValue dataset,
                TableSchema tableSchema, ETLRecordVO etlRecord, RecordValue recordValue,
                List < FieldValue > fieldValues, List < String > idFieldSchemas, DatasetTypeEnum datasetType){
            for (ETLFieldVO etlField : etlRecord.getFields()) {
                FieldValue field = new FieldValue();
                FieldSchema fieldSchema =
                        fieldMap.get(etlField.getFieldName().toLowerCase() + tableSchema.getIdTableSchema());
                // Fill if is a design dataset or if not readonly
                if (fieldSchema != null && ((!Boolean.TRUE.equals(fieldSchema.getReadOnly())
                        && !DatasetTypeEnum.DESIGN.equals(datasetType))
                        || DatasetTypeEnum.DESIGN.equals(datasetType) || tableSchema.getFixedNumber())) {

                    field.setIdFieldSchema(fieldSchema.getIdFieldSchema().toString());
                    field.setType(fieldSchema.getType());
                    field.setValue(etlField.getValue() != null ? etlField.getValue() : ""); // if there is null value during import then set it as empty string
                    field.setRecord(recordValue);
                    fieldValues.add(field);
                    idFieldSchemas.add(field.getIdFieldSchema());
                }
            }
        }

        /**
         * Sets the missing field.
         *
         * @param headersSchema the headers schema
         * @param fields the fields
         * @param idSchema the id schema
         * @param recordValue the record value
         */
        private void setMissingField (List < FieldSchema > headersSchema,final List<FieldValue> fields,
        List<String> idSchema, RecordValue recordValue){
            headersSchema.stream().forEach(header -> {
                if (!idSchema.contains(header.getIdFieldSchema().toString())) {
                    final FieldValue field = new FieldValue();
                    field.setIdFieldSchema(header.getIdFieldSchema().toString());
                    field.setType(header.getType());
                    field.setValue("");
                    field.setRecord(recordValue);
                    fields.add(field);
                }
            });
        }

        /**
         * Obtain partition.
         *
         * @param datasetId the dataset id
         * @param user the user
         * @return the partition data set metabase
         * @throws EEAException the EEA exception
         */
        private PartitionDataSetMetabase obtainPartition ( final Long datasetId, final String user)
      throws EEAException {
            final PartitionDataSetMetabase partition = partitionDataSetMetabaseRepository
                    .findFirstByIdDataSet_idAndUsername(datasetId, user).orElse(null);
            if (partition == null) {
                LOG.error(EEAErrorMessage.PARTITION_ID_NOTFOUND);
                throw new EEAException(EEAErrorMessage.PARTITION_ID_NOTFOUND);
            }
            return partition;
        }


        /**
         * Creates the all dataset files.
         *
         * @param dataflowId the dataflow id
         * @param dataProviderId the data provider id
         * @throws IOException Signals that an I/O exception has occurred.
         */
        private void createAllDatasetFiles (Long dataflowId, Long dataProviderId) throws IOException {
            ExportFilterVO filters = new ExportFilterVO();
            DataProviderVO dataProvider = representativeControllerZuul.findDataProviderById(dataProviderId);

            List<DataSetMetabase> datasetMetabaseList =
                    dataSetMetabaseRepository.findByDataflowIdAndDataProviderId(dataflowId, dataProviderId);

            // now we create all files depends if they are avaliable
            for (DataSetMetabase datasetToFile : datasetMetabaseList) {
                if (schemasRepository
                        .findAvailableInPublicByIdDataSetSchema(new ObjectId(datasetToFile.getDatasetSchema()))) {

                    // we put the good in the correct field
                    List<DesignDataset> desingDataset = designDatasetRepository.findByDataflowId(dataflowId);
                    // we find the name of the dataset to asing it for file
                    String datasetDesingName = "";
                    for (DesignDataset designDatasetVO : desingDataset) {
                        if (designDatasetVO.getDatasetSchema()
                                .equalsIgnoreCase(datasetToFile.getDatasetSchema())) {
                            datasetDesingName = designDatasetVO.getDataSetName();
                        }
                    }

                    try {
                        // 1º we create
                        byte[] file =
                                createFile(datasetToFile.getId(), FileTypeEnum.XLSX.getValue(), null, filters);
                        // we save the file in its files
                        if (null != file) {
                            String nameFileUnique = String.format(FILE_PUBLIC_DATASET_PATTERN_NAME,
                                    dataProvider.getCode(), datasetDesingName);
                            String nameFileScape = nameFileUnique + ".xlsx";

                            // we create the files and zip with the document if it is necessary
                            createFilesAndZip(dataflowId, dataProviderId, datasetToFile, file, nameFileUnique,
                                    nameFileScape);


                            // we save the file in metabase with the name without the route
                            datasetToFile.setPublicFileName(nameFileUnique + ".zip");
                            dataSetMetabaseRepository.save(datasetToFile);
                        }
                    } catch (EEAException e) {
                        LOG.error(
                                "File not created in dataflow {} with dataprovider {} with datasetId {} message {}",
                                dataflowId, datasetToFile.getDataProviderId(), datasetToFile.getId(), e.getMessage(),
                                e);
                    }
                    LOG.info("Start files created in DataflowId: {} with DataProviderId: {}", dataflowId,
                            datasetToFile.getDataProviderId());
                } else {
                    datasetToFile.setPublicFileName(null);
                    dataSetMetabaseRepository.save(datasetToFile);
                }
            }
        }

    @Async
    public void createAllDatasetFilesDL(Long dataflowId, Long dataProviderId) throws IOException {
        DataProviderVO dataProvider = representativeControllerZuul.findDataProviderById(dataProviderId);

        List<DataSetMetabase> datasetMetabaseList = dataSetMetabaseRepository.findByDataflowIdAndDataProviderId(dataflowId, dataProviderId);

        for (DataSetMetabase datasetToFile : datasetMetabaseList) {
            if (schemasRepository.findAvailableInPublicByIdDataSetSchema(new ObjectId(datasetToFile.getDatasetSchema()))) {

                List<DesignDataset> designDatasets = designDatasetRepository.findByDataflowId(dataflowId);
                String datasetDesignName = designDatasets.stream()
                        .filter(d -> d.getDatasetSchema().equalsIgnoreCase(datasetToFile.getDatasetSchema()))
                        .map(DesignDataset::getDataSetName)
                        .findFirst()
                        .orElse("");

                try {
                    String nameFileUnique = String.format(FILE_PUBLIC_DATASET_PATTERN_NAME, dataProvider.getCode(), datasetDesignName);
                    String zipDestinationPath;

                    if (dataProviderId != null) {
                        zipDestinationPath = pathPublicFile + "/dataflow-" + dataflowId.toString() + "/dataProvider-" + dataProviderId.toString();
                    } else {
                        zipDestinationPath = pathPublicFile + "/dataflow-" + dataflowId.toString();
                    }

                    createFilesAndZipDL(datasetToFile, zipDestinationPath, nameFileUnique);

                    // we save the file in metabase with the name without the route
                    datasetToFile.setPublicFileName(nameFileUnique + ".zip");
                    dataSetMetabaseRepository.save(datasetToFile);

                } catch (EEAException e) {
                    LOG.error("File not created in dataflow {} with dataprovider {} for datasetId {} message: {}",
                            dataflowId, datasetToFile.getDataProviderId(), datasetToFile.getId(), e.getMessage(), e);
                }
                LOG.info("Start files created in DataflowId: {} with DataProviderId: {}", dataflowId, datasetToFile.getDataProviderId());
            } else {
                datasetToFile.setPublicFileName(null);
                dataSetMetabaseRepository.save(datasetToFile);
            }
        }
    }

    private void createFilesAndZip(Long dataflowId, Long dataProviderId, DataSetMetabase datasetToFile,
                                   byte[] file, String nameFileUnique, String nameFileScape) throws IOException {
        // we create folder to save the file.zip
        File fileFolderProvider;
        if (dataProviderId != null) {
            fileFolderProvider = new File((new File(pathPublicFile, "dataflow-" + dataflowId.toString())),
                "dataProvider-" + dataProviderId.toString());
        } else {
            fileFolderProvider = new File(pathPublicFile, "dataflow-" + dataflowId.toString());
        }
        fileFolderProvider.mkdirs();

        // we create the file.zip
        File fileWriteZip = new File(fileFolderProvider, nameFileUnique + ".zip");

        // create the context to add all files in a treemap inside to attachment and file information
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(fileWriteZip.toString()))) {
            // we get the dataschema and check every table to see if find any field attachemnt
            DataSetSchema dataSetSchema =
                schemasRepository.findByIdDataSetSchema(new ObjectId(datasetToFile.getDatasetSchema()));
            for (TableSchema tableSchema : dataSetSchema.getTableSchemas()) {

                // we find if in any table have one field type ATTACHMENT
                List<FieldSchema> fieldSchemaAttachment = tableSchema.getRecordSchema().getFieldSchema()
                    .stream().filter(field -> DataType.ATTACHMENT.equals(field.getType()))
                    .collect(Collectors.toList());
                if (CollectionUtils.isEmpty(fieldSchemaAttachment)) {
                    continue;
                }

                LOG.info("We  are in tableSchema with id {} looking if we have attachments", tableSchema.getIdTableSchema());
                // We took every field for every table
                for (FieldSchema fieldAttach : fieldSchemaAttachment) {
                    datasetService.writeAttachmentsToZip(
                        datasetToFile.getId(),
                        fieldAttach.getIdFieldSchema().toString(),
                        tableSchema.getIdTableSchema().toString(),
                        tableSchema.getNameTableSchema(),
                        out);
                }
            }

            ZipEntry e = new ZipEntry(nameFileScape);
            out.putNextEntry(e);
            out.write(file, 0, file.length);
            out.closeEntry();
            LOG.info("We create file {} in the route ", fileWriteZip);
        } catch (Exception e) {
            LOG.error("Unexpected error! Error in createFilesAndZip for dataflowId {} and dataProviderId {}. Message: {}", dataflowId, dataProviderId, e.getMessage());
            throw e;
        }
    }

    private void createFilesAndZipDL(DataSetMetabase dataset, String zipDestinationPath, String nameFileUnique) throws EEAException {
        try {
            String datasetSchemaId = datasetSchemaService.getDatasetSchemaId(dataset.getId());
            List<TableSchemaIdNameVO> tableSchemas = datasetSchemaService.getTableSchemasIds(dataset.getId());

            File fileFolder = new File(exportDLPath, "dataset-" + dataset.getId());
            fileFolder.mkdirs();

            for (TableSchemaIdNameVO entry : tableSchemas) {
                TableSchemaVO tableSchemaVO = datasetSchemaService.getTableSchemaVO(entry.getIdTableSchema(), datasetSchemaId);
                if (tableSchemaVO != null && BooleanUtils.isTrue(tableSchemaVO.getDataAreManuallyEditable())
                        && BooleanUtils.isTrue(datasetTableService.icebergTableIsCreated(dataset.getId(), null, tableSchemaVO.getIdTableSchema()))) {
                    throw new EEAException("Cannot export table data because iceberg table is created");
                }
            }

            File zipFolder = new File(zipDestinationPath);
            zipFolder.mkdirs();
            File fileWriteZip = new File(zipFolder, nameFileUnique + ".zip");

            DataSetSchema dataSetSchema = schemasRepository.findByIdDataSetSchema(new ObjectId(dataset.getDatasetSchema()));
            DatasetTypeEnum datasetType = datasetMetabaseService.getDatasetType(dataset.getId());

            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(fileWriteZip.toString()))) {
                for (TableSchema tableSchema : dataSetSchema.getTableSchemas()) {

                    final String tableName = tableSchema.getNameTableSchema();
                    final String tableId = tableSchema.getIdTableSchema().toString();

                    LOG.info("Exporting tableSchema {}", tableId);
                    convertParquetFileZip(dataset.getId(), FileTypeEnum.CSV.getValue(), tableName, out, tableId, datasetType, false, null);

                    final boolean attachmentFieldExistsInSchema = tableSchema
                            .getRecordSchema()
                            .getFieldSchema()
                            .stream()
                            .anyMatch(field -> DataType.ATTACHMENT.equals(field.getType()));

                    if (attachmentFieldExistsInSchema) {
                        LOG.info("Checking for existing attachments in tableSchema {}", tableId);
                        final S3PathResolver s3PathResolver = new S3PathResolver(
                                dataset.getDataflowId(),
                                dataset.getDataProviderId(),
                                dataset.getId());
                        s3PathResolver.setPath(S3_ATTACHMENTS_TABLE_PATH);
                        s3PathResolver.setTableName(tableName);

                        final List<S3Object> attachments = s3Helper.getFilenamesFromTableNames(s3PathResolver);

                        for (S3Object s3Object : attachments) {
                            final String realFileName = getRealFileName(s3Object, dataset, tableName);

                            if (realFileName.isBlank()) {
                                return;
                            }
                            try (final InputStream s3InputStream = s3Helper.streamS3File(s3Object.key())) {

                                final ZipEntry eFieldAttach = new ZipEntry(tableName + "/" + realFileName);
                                out.putNextEntry(eFieldAttach);

                                byte[] buffer = new byte[8192];
                                int bytesRead;
                                while ((bytesRead = s3InputStream.read(buffer)) != -1) {
                                    out.write(buffer, 0, bytesRead);
                                }

                            } catch (ZipException e) {
                                LOG.info("Error creating file {} because already exist", s3Object.key(),
                                        e);
                            } catch (Exception e) {
                                LOG.error("Error when creating the attachment file {}", s3Object.key());
                            }
                            out.closeEntry();
                        }
                    }
                }
            } catch (Exception e) {
                LOG.error("Error creating zip file for datasetId {}. Message: {}", dataset.getId(), e.getMessage(), e);
                throw new EEAException("Error creating reference DL dataset ZIP", e);
            }

            LOG.info("Reference dataset DL ZIP successfully created for datasetId {} in dataflow {}", dataset.getId(), dataset.getDataflowId());
        } catch (Exception e) {
            LOG.error("Error exporting DL dataset data for datasetId {}. Message: {}", dataset.getId(), e.getMessage(), e);
            throw new EEAException("Error exporting DL reference dataset", e);
        }
    }

    /**
     * This method retrieves the real filename of an attachment from S3.
     * @param s3Object this is the S3 object that contains the attachment's data. The key of the object is of the format
     *                 rn3-dataset/rn3-dataset/{dataflowId}/{dataProviderId}/{datasetId}/current/attachments/{tableName}/{columnName}-UUID
     *                 example: rn3-dataset/rn3-dataset/df-0000072/dp-0000001/ds-0000264/current/attachments/Document/attachment_1ae19988-c9b9-4ec1-8cd3-8cc00ca0e25e.txt
     * @param dataset the dataset object
     * @param tableName the name of table
     * @return will return the real filename of the attachment stored in the S3 parquet file e.g. HabitatsSpecies.txt
     */
    private String getRealFileName(S3Object s3Object, DataSetMetabase dataset, String tableName) {

        final String[] keyParts = s3Object.key().split("/");

        /* I need the filename which is the last part of the split
           e.g. attachment_1ae19988-c9b9-4ec1-8cd3-8cc00ca0e25e.txt
         */
        final String fileName = keyParts[keyParts.length - 1];

        /* I need the filename without the suffix.
           e.g. attachment_1ae19988-c9b9-4ec1-8cd3-8cc00ca0e25e from attachment_1ae19988-c9b9-4ec1-8cd3-8cc00ca0e25e.txt
        */
        final String fileNameWithoutSuffix = fileName.split("\\.")[0];

        /* I need the fieldName (column of the table) which is the first part of the split
           e.g. attachment from attachment_1ae19988-c9b9-4ec1-8cd3-8cc00ca0e25e
           and also the record id which is the last part. Since the field name can contain
           space characters I cant split it by space, so I must split it by the length of the
           recordId which is always 36 (UUID)
         */
        int uuidLength = 36;
        final String recordId = fileNameWithoutSuffix.substring(fileNameWithoutSuffix.length() - uuidLength);
        final String fieldName = fileNameWithoutSuffix.substring(0, fileNameWithoutSuffix.length() - uuidLength - 1);

        final S3PathResolver s3TablePathResolver = new S3PathResolver(
                dataset.getDataflowId(), dataset.getDataProviderId(),
                dataset.getId(),
                tableName,
                tableName,
                S3_TABLE_AS_FOLDER_QUERY_PATH);
        s3TablePathResolver.setIsIcebergTable(false);
        final String tablePath = s3Service.getTableAsFolderQueryPath(s3TablePathResolver, S3_TABLE_AS_FOLDER_QUERY_PATH);

        final String escapedTableName = UtilityClass.addQuotesToFieldNames(tableName);
        final String escapedFieldName = UtilityClass.addQuotesToFieldNames(fieldName);

        final String sql = "SELECT " + escapedTableName + "." + escapedFieldName + " FROM " +
                tablePath + " WHERE " + escapedTableName + ".record_id = '" + recordId + "'";

        final SqlRowSet rowSet = dremioJdbcTemplate.queryForRowSet(sql);

        if (rowSet.next()) {
            return rowSet.getString(fieldName);
        }
        return "";
    }

        /**
         * Gets the code.
         *
         * @param dataflowId the dataflow id
         * @param datasetType the dataset type
         * @return the code
         */
        private String getCode (Long dataflowId, DatasetTypeEnum datasetType){
            String includeCountryCode = null;
            if (DatasetTypeEnum.EUDATASET.equals(datasetType)
                    || DatasetTypeEnum.COLLECTION.equals(datasetType)) {
                TypeDataflowEnum dataflowType = dataflowControllerZuul.getMetabaseById(dataflowId).getType();
                switch (dataflowType) {
                    case REPORTING:
                        includeCountryCode = "Country Code";
                        break;
                    case BUSINESS:
                        includeCountryCode = "Company Code";
                        break;
                    case CITIZEN_SCIENCE:
                        includeCountryCode = "Citizen Science Code";
                        break;
                    default:
                        includeCountryCode = "Country Code";
                        break;
                }
            }
            return includeCountryCode;
        }

        public int getUsedExecutionThreads () {
            return ((ThreadPoolExecutor) ((EEADelegatingSecurityContextExecutorService) importExecutorService)
                    .getDelegateExecutorService()).getActiveCount();
        }

        private boolean checkStartedProcess (String processId){
            boolean isProcessStarted = processesMap.containsKey(processId);
            if (!isProcessStarted) {
                LOG.warn("Warning, proces {} has not been initialized or it has been already finished",
                        processId);
            }
            return isProcessStarted;
        }

    public void convertParquetFileForProvider(Long datasetId, Long providerId, String tableSchemaId, String tableName, DatasetTypeEnum datasetType, Boolean etlExportV4, Long jobId, String providerOutDir, String preparationCode) throws EEAException {

      DataSetMetabaseVO dataset = datasetMetabaseService.findDatasetMetabase(datasetId);

      try {
        S3PathResolver s3PathResolver = new S3PathResolver(dataset.getDataflowId(), providerId, datasetId, tableName, preparationCode);
        List<S3Object> exportFilenames;

        if (StringUtils.isNotBlank(preparationCode)) {
            s3PathResolver.setPath(S3_PREPARATION_PROVIDER_PATH);
            exportFilenames = s3Helper.getFilenamesFromTableNames(s3PathResolver);
        }
        else if (DatasetTypeEnum.COLLECTION.equals(datasetType)) {
          s3PathResolver.setPath(S3_TABLE_NAME_DC_PROVIDER_FOLDER_PATH);
          exportFilenames = s3Helper.getFilenamesFromTableNames(s3PathResolver);
        } else if (DatasetTypeEnum.EUDATASET.equals(datasetType)) {
          s3PathResolver.setPath(S3_EU_SNAPSHOT_TABLE_PATH);
          exportFilenames = s3Helper.getFilenamesFromTableNames(s3PathResolver);

          String dpFolder = s3Service.formatFolderName(providerId, S3_DATA_PROVIDER_PATTERN);

          exportFilenames = exportFilenames.stream()
              .filter(o -> {String k = o.key();
                return k != null && (k.contains("/" + dpFolder + "/"));
              }).collect(Collectors.toList());
        } else {
          throw new EEAException("Data provider codes are not supported by any Data Collection or EU datasets");
        }

        // No files for this provider then skip.
        if (exportFilenames == null || exportFilenames.isEmpty()) {
          return;
        }

        // Convert to CSV under the provider's folder.
        new File(providerOutDir).mkdirs();
        List<String> headers = getFieldsFromSchema(datasetId, tableSchemaId);
        s3ConvertService.createCSVFileWithProviders(exportFilenames, tableName, datasetId, datasetType, headers, etlExportV4, jobId, providerOutDir);

      } catch (Exception e) {
        LOG.error("Error exporting table {} for dataset {} and provider {}", tableName, datasetId, providerId, e);
        throw new EEAException(e);
      }
    }

        private void convertParquetToCSVinZIP(List<S3Object> exportFilenames, String tableName, Long datasetId, String tableSchemaId, ZipOutputStream out, DatasetTypeEnum datasetTypeEnum, Boolean etlExportV4) {
            try {
                File csvFile;
                List<String> headers = getFieldsFromSchema(datasetId, tableSchemaId);
                if (CollectionUtils.isEmpty(exportFilenames)) {
                    csvFile = s3ConvertService.createEmptyCSVFile(tableName, datasetId, headers, etlExportV4, null, null);
                } else {
                    csvFile = s3ConvertService.createCSVFile(exportFilenames, tableName, datasetId, datasetTypeEnum, headers, etlExportV4, null, null);
                }

                s3ConvertService.convertParquetToCSVinZIP(csvFile, tableName, out);
            } catch (Exception e) {
                LOG.error("Unexpected error! Error in convertParquetToCSVinZIP for datasetId {} and tableName {}", datasetId, tableName, e);
                throw e;
            }
        }

        private void convertParquetToCSV(List<S3Object> exportFilenames, String tableName, Long datasetId, String tableSchemaId, DatasetTypeEnum datasetTypeEnum, Boolean etlExportV4, Long jobId, String preparationCode) {
            try {
                List<String> headers = getFieldsFromSchema(datasetId, tableSchemaId);
                if (CollectionUtils.isEmpty(exportFilenames)) {
                    s3ConvertService.createEmptyCSVFile(tableName, datasetId, headers, etlExportV4, jobId, preparationCode);
                } else {
                    s3ConvertService.createCSVFile(exportFilenames, tableName, datasetId, datasetTypeEnum, headers, etlExportV4, jobId, preparationCode);
                }
            } catch (Exception e) {
                LOG.error("Unexpected error! Error in convertParquetToCSV for datasetId {} and tableName {}", datasetId, tableName, e);
                throw e;
            }
        }

        private List<String> getFieldsFromSchema(Long datasetId, String tableSchemaId) {
            DataSetMetabaseVO datasetVO = datasetMetabaseService.findDatasetMetabase(datasetId);
            DataSetSchema datasetSchema =
                schemasRepository.findById(new ObjectId(datasetVO.getDatasetSchema())).orElse(null);

            TableSchema tableSchema = datasetSchema.getTableSchemas().stream()
                .filter(t -> t.getRecordSchema().getIdTableSchema().toString().equals(tableSchemaId))
                .findAny().orElse(null);

            List<String> headers = new ArrayList<>();
            if (tableSchema != null) {
                List<FieldSchema> fieldSchema = tableSchema.getRecordSchema().getFieldSchema();
                headers = fieldSchema.stream().map(FieldSchema::getHeaderName).collect(Collectors.toList());
            }

            return headers;
        }

        private void convertParquetToJSON(List<S3Object> exportFilenames, String tableName, Long datasetId, DatasetTypeEnum datasetTypeEnum, String preparationCode) {
            s3ConvertService.createJsonFile(exportFilenames, tableName, datasetId, datasetTypeEnum, preparationCode);
        }
}

