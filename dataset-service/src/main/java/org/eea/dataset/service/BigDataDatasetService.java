package org.eea.dataset.service;

import org.eea.datalake.service.model.S3PathResolver;
import org.eea.dataset.mapper.HelperMultipartFileMapper;
import org.eea.dataset.service.model.ImportFileInDremioInfo;
import org.eea.exception.EEAException;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataset.*;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaIdNameVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.orchestrator.JobPresignedUrlInfo;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.multitenancy.DatasetId;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

public interface BigDataDatasetService {

    /**
     * Import big data.
     *
     * @param datasetId the dataset id
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaId the table schema id
     * @param helperMultipartFileMapper the file
     * @param replace the replace
     * @param integrationId the integration id
     * @param delimiter the delimiter
     * @param jobId the jobId
     * @param fmeJobId the fmeJobId
     * @param dataflowVO the dataflowVO
     * @param job the job
     * @param importFileInDremioInfo the importFileInDremioInfo
     * @return
     */
    void importBigData(Long datasetId, Long dataflowId, Long providerId, String tableSchemaId,
                       Boolean replace, Long integrationId, String delimiter, Long jobId, String fmeJobId, DataFlowVO dataflowVO, HelperMultipartFileMapper helperMultipartFileMapper, JobVO job, ImportFileInDremioInfo importFileInDremioInfo) throws Exception;

    /**
     * Generate s3 presigned Url for import
     *
     * @param datasetId the dataset id
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     */
    JobPresignedUrlInfo generateImportPreSignedUrl(Long datasetId, Long dataflowId, Long providerId, String fileName);

    String generateExportPreSignedUrl(Long datasetId, Long dataflowId, Long providerId, String fileName);

    /**
     * Delete table data
     *
     * @param datasetId the dataset id
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaId the table schema id
     * @param jobId the job id
     * @param createEmptyTablesBool
     */
    void deleteTableData(Long datasetId, Long dataflowId, Long providerId, String preparationCode, String tableSchemaId, Long jobId, Boolean createEmptyTablesBool) throws Exception;

    /**
     * Delete dataset data
     *
     * @param datasetId the dataset id
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param deletePrefilledTables the deletePrefilledTables
     * @param technicallyAccepted the technicallyAccepted
     * @param jobId the job id
     */
    void deleteDatasetData(Long datasetId, Long dataflowId, Long providerId, String preparationCode, Boolean deletePrefilledTables, Boolean technicallyAccepted, Long jobId) throws Exception;

    /**
     * Gets the attachment for big data dataflows.
     *
     * @param datasetId the dataset id
     * @param preparationCode the code that identifies the preparation dataset.
     * @param dataflowId the dataset id
     * @param providerId the dataset id
     * @param tableSchemaName the table name
     * @param fieldName the field name
     * @param fileName the file name
     * @param recordId the recordId
     * @param dataProviderCode the dataProviderCode
     * @return the attachment
     *
     */
    AttachmentDLVO getAttachmentDL(@DatasetId Long datasetId, String preparationCode, Long dataflowId, Long providerId, String tableSchemaName,
                                   String fieldName, String fileName, String recordId, String dataProviderCode);

    /**
     * Delete attachment for big data dataflows.
     *
     * @param datasetId the dataset id
     * @param preparationCode the code that identifies the preparation dataset
     * @param dataflowId the dataset id
     * @param providerId the dataset id
     * @param tableSchemaName the table name
     * @param fieldName the field name
     * @param fileName the file name
     * @param recordId the recordId
     *
     * @throws EEAException the EEA exception
     */
    void deleteAttachmentDL(@DatasetId Long datasetId, String preparationCode, Long dataflowId, Long providerId, String tableSchemaName,
                            String fieldName, String fileName, String recordId);

    /**
     * Update attachment for big data dataflows.
     *
     * @param datasetId the dataset id
     * @param preparationCode the code that identifies the preparation dataset
     * @param dataflowId the dataset id
     * @param providerId the dataset id
     * @param tableSchemaName the table name
     * @param fieldName the field name
     * @param multipartFile the file
     * @param recordId the recordId
     * @param previousFileName the previousFileName
     */
    void updateAttachmentDL(@DatasetId Long datasetId, String preparationCode, Long dataflowId, Long providerId, String tableSchemaName,
                            String fieldName, MultipartFile multipartFile, String recordId, String previousFileName);

    /**
     * Convert Parquet To Iceberg Table
     *
     * @param datasetId the dataset id
     * @param preparationCode the preparation code
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaVO the tableSchemaVO
     * @param datasetSchemaId the datasetSchemaId
     * @param lockValue the lock value
     * @return true if table can be converted
     */
    Boolean convertParquetToIcebergTable(Long datasetId,  String preparationCode, Long dataflowId, Long providerId, TableSchemaVO tableSchemaVO, String datasetSchemaId, String lockValue) throws Exception;

    /**
     * Convert Iceberg To Parquet Table
     *
     * @param datasetId the dataset id
     * @param preparationCode the preparation code
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaVO the tableSchemaVO
     * @param datasetSchemaId the datasetSchemaId
     * @param lockValue the lock value
     * @return true if table can be converted
     */
    Boolean convertIcebergToParquetTable(Long datasetId, String preparationCode, Long dataflowId, Long providerId, TableSchemaVO tableSchemaVO, String datasetSchemaId, String lockValue) throws Exception;

    /**
     * Convert Parquet To Iceberg Tables
     *
     * @param datasetId the dataset id
     * @param preparationCode the preparationCode
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaIds the list of table ids
     * @param user the user
     * @param lockValue the lock value
     * @return
     */
    void convertParquetToIcebergTables(Long datasetId, String preparationCode, Long dataflowId, Long providerId, List<String> tableSchemaIds, String user, String lockValue) throws Exception;

    /**
     * Convert Iceberg to Parquet Tables
     *
     * @param datasetId the dataset id
     * @param preparationCode the preparation code
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaIds the list of table ids
     * @param user the user
     * @param lockValue the lock value
     * @return
     */
    void convertIcebergToParquetTables(Long datasetId, String preparationCode, Long dataflowId, Long providerId, List<String> tableSchemaIds, String user, String lockValue) throws Exception;

    /**
     * Convert Iceberg To Parquet Table
     *
     * @param datasetId the dataset id
     * @param preparationCode the preparation code
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaIds the tableSchema Ids
     * @param lockValue the lock value
     */
    void initiateParquetToIcebergConversion(Long datasetId, String preparationCode, Long dataflowId, Long providerId, List<String> tableSchemaIds, String lockValue) throws Exception;

    /**
     * Convert Iceberg To Parquet Table
     *
     * @param datasetId the dataset id
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param tableSchemaIds the tableSchema Ids
     * @param lockValue the lock value
     */
    void initiateIcebergToParquetConversion(Long datasetId, String preparationCode, Long dataflowId, Long providerId, List<String> tableSchemaIds, String lockValue) throws Exception;

    /**
     * Insert records manually
     *
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param datasetId the dataset id
     * @param preparationCode the preparation code
     * @param tableSchemaName the tableSchemaName
     * @param records the new editted records
     *
     */
    void insertRecords(Long dataflowId, Long providerId, Long datasetId, String preparationCode, String tableSchemaName, List<RecordVO> records) throws Exception;

    /**
     * Update records manually
     *
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param datasetId the dataset id
     * @param preparationCode the code identifying the preparation set
     * @param records the new editted records
     * @param updateCascadePK the updateCascadePK
     *
     */
    void updateRecords(Long dataflowId, Long providerId, Long datasetId, String preparationCode, TableSchemaVO tableSchemaVOe, List<RecordVO> records, boolean updateCascadePK) throws Exception;

    /**
     * Update field manually
     *
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param datasetId the dataset id
     * @param recordId the recordId
     * @param tableSchemaVO the tableSchemaVO
     * @param field the new field
     * @param updateCascadePK the updateCascadePK
     *
     */
    void updateField(Long dataflowId, Long providerId, Long datasetId, FieldVO field, String recordId, TableSchemaVO tableSchemaVO, boolean updateCascadePK) throws Exception;

    void updateFields(Long dataflowId, Long providerId, Long datasetId, List<FieldVO> fields, String recordId, TableSchemaVO tableSchemaVO, boolean updateCascadePK) throws Exception;

    /**
     * Delete record manually
     *
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     * @param datasetId the dataset id
     * @param preparationCode the code that identifies the preparation dataset.
     * @param tableSchemaVO the tableSchemaVO
     * @param recordIds the record ids to be removed
     * @param deleteCascadePK the deleteCascadePK
     *
     */
    void deleteRecord(Long dataflowId, Long providerId, Long datasetId, String preparationCode, TableSchemaVO tableSchemaVO, List<String> recordIds, boolean deleteCascadePK) throws Exception;

    void removeRootDataflowFolderFromS3(Long dataflowId);

    void createReferenceFolder(S3PathResolver s3TablePathResolver) throws Exception;

    void createPrefilledTables(Long designDatasetId, String designDatasetSchemaId, Long datasetIdForCreation, Long providerId, String tableSchemaId) throws Exception;

    /**
     * Creates typed views (if use_views is enabled) for a newly created dataset's tables that
     * are not marked as prefilled, since those already get their view built by
     * {@link #createPrefilledTables}.
     *
     * @param designDatasetId the design dataset id the new dataset's schema/tables are resolved from
     * @param datasetIdForCreation the id of the newly created dataset
     * @param providerId the provider id
     */
    void createViewsForNewDataset(Long designDatasetId, Long datasetIdForCreation, Long providerId) throws Exception;

    List<FieldVO> getFieldValuesReferencedDL(Long datasetIdOrigin, String datasetSchemaId,
                                     String fieldSchemaId, String conditionalValue, String searchValue, Integer resultsNumber) throws EEAException;

    List<TableSchemaIdNameVO> getAvailableForManualEditingTables(Long datasetId) throws EEAException;

    /**
     * Inserts records in multiple tables
     *
     * @param dataSetMetabaseVO the dataset
     * @param tableRecords the table records
     *
     */
    void insertRecordsInMultipleTables(DataSetMetabaseVO dataSetMetabaseVO, List<TableVO> tableRecords) throws Exception;

    /**
     * Get released dataset data info DL
     *
     * @param collectionDataset the collection dataset
     * @param reportingDataset the reporting dataset
     * @param dataflowId the dataflow id
     * @param dataProviderVO the data provider object
     * @param tableSchemaId the table schema id
     * @param datasetType the dataset type
     * @return a ReleasedDatasetDataInfoVO object
     *
     */
    ReleasedDatasetDataInfoVO getReleasedDatasetDataInfoDL(DataSetMetabaseVO collectionDataset, DataSetMetabaseVO reportingDataset, Long dataflowId,
                                                           DataProviderVO dataProviderVO, String tableSchemaId, DatasetTypeEnum datasetType) throws Exception;

    /***
     * ETL export for csv
     *
     * @param datasetId The dataset id
     * @param dataflowId The dataflow id
     * @param tableSchemaId The table schema id
     * @param jobId The job id
     * @param user The user id
     * @param processUUID The process UUID
     * @param includeAttachments include attachments boolean
     * @throws EEAException The exception
     */
    void etlExportCsv(Long datasetId, Long dataflowId ,String tableSchemaId, Long jobId, String user, String processUUID, Boolean includeAttachments, String dataProviderCodes, String preparationCode) throws EEAException;

    /**
     * ETL export for parquet
     *
     * @param datasetId The dataset id
     * @param dataflowId The dataflow id
     * @param tableSchemaId The table schema id
     * @param jobId The job id
     * @param user The user id
     * @param processUUID The process UUID
     * @param includeAttachments include attachments boolean
     * @throws EEAException The exception
     */
    void etlExportParquet(Long datasetId, Long dataflowId, String tableSchemaId, Long jobId, String user, String processUUID, Boolean includeAttachments, String dataProviderCodes, String preparationCode) throws EEAException;

    /**
     * If an import job is added in the db retrieve it, else create a new one
     *
     * @param importFileInDremioInfo The importFileInDremioInfo object
     * @param fmeJobId The fme job id
     * @param jobId The job id
     * @return a job object
     * @throws Exception The exception
     */
    JobVO retrieveOrAddImportJob(ImportFileInDremioInfo importFileInDremioInfo, String fmeJobId, Long jobId) throws Exception;

    /**
     * Checks for duplicate value in field
     *
     * @param datasetId The dataset id
     * @param dataflowId The dataflow id
     * @param providerId The provider id
     * @param tableName The table name
     * @param fieldVO The field object
     */
    Boolean duplicateFieldValueExists(Long datasetId, Long dataflowId, Long providerId, String tableName, FieldVO fieldVO);

    byte[] getGeometryAsGeoJson(
            DataSetMetabaseVO dataset,
            TableSchemaVO tableSchemaVO,
            String geometryColumn,
            String recordId) throws EEAException;

    /**
     * Etl import dataset DL.
     *
     * @param datasetId    the dataset id
     * @param dataflowId the dataflowa id
     * @param providerId   the provider id
     * @param replaceData
     * @param tableSchemaId
     * @param delimiter
     * @param filePathInS3
     * @param jobId
     * @param dataFlowVO
     * @param dataSetMetabaseVO
     * @throws EEAException the EEA exception
     */
     void etlImportDataset(Long datasetId, Long dataflowId, Long providerId, Boolean replaceData, String tableSchemaId, String delimiter, String filePathInS3, Long jobId, DataFlowVO dataFlowVO, DataSetMetabaseVO dataSetMetabaseVO, String preparationCode) throws Exception;

    /**
     * Generate s3 presigned Url for import
     *
     * @param datasetId the dataset id
     * @param dataflowId the dataflow id
     * @param providerId the provider id
     */
    JobPresignedUrlInfo generatePreparationImportPreSignedUrl(Long datasetId, Long dataflowId, Long providerId, String fileName, String preparationCode);

    String resolvePreparationCode(String requestPreparationCode, JobVO job);
    /**
     * Is table Empty.
     * @param s3PathResolver table resolver
     */
     boolean isTableEmpty(S3PathResolver s3PathResolver);

     void createEmptyTablesForSpecificTableSchema(Long datasetId, String tableSchemaId) throws EEAException;

    /**
     * Creates a typed Dremio view for a given dataset table by reading its schema definition
     * from Mongo metadata and generating a CTAS query that casts dynamic Mongo fields into
     * Citus-compatible SQL types.
     *
     * <p>The method will:
     * <ul>
     *     <li>Load dataset schema from MongoDB</li>
     *     <li>Resolve field types dynamically from FieldSchema</li>
     *     <li>Generate a Dremio CTAS query with TRY_CAST for safe conversions</li>
     *     <li>Create a "views" folder in Dremio if it does not exist</li>
     *     <li>Execute the CTAS query to generate a Parquet-backed typed view</li>
     * </ul>
     *
     * <p>Any field that cannot be safely cast will be converted to NULL using TRY_CAST semantics.
     *
     * @param dataflowId the dataflow identifier used in the dataset path
     * @param providerId the provider identifier used in the dataset path
     * @param datasetId the dataset identifier in metadata storage
     * @param tableSchemaId the schema identifier of the table to be transformed
     * @param tableName the physical table name used in Dremio/S3 paths
     * @param preparationCode the preparation dataset's code, or blank/null to build the view for
     *                        the main dataset. When set, the view is built from and written to the
     *                        preparation dataset's own {@code preparation/<code>/current} and
     *                        {@code preparation/<code>/views} paths instead of the main ones.
     *
     * @throws Exception if schema resolution fails, Dremio promotion fails,
     *                   or CTAS execution fails
     */
    void createTypedView(
            Long dataflowId,
            Long providerId,
            Long datasetId,
            String tableSchemaId,
            String tableName,
            String preparationCode
    ) throws Exception;

    /**
     * Attempts to create a typed Dremio view for a given dataset table with up to 3 retries.
     * On failure of all attempts, updates the job info with an error.
     *
     * @param dataflowId the dataflow identifier used in the dataset path
     * @param providerId the provider identifier used in the dataset path
     * @param datasetId the dataset identifier in metadata storage
     * @param tableSchemaId the schema identifier of the table to be transformed
     * @param tableName the physical table name used in Dremio/S3 paths
     * @param preparationCode the preparation dataset's code, or blank/null to build the view for
     *                        the main dataset. When set, the view is built from and written to the
     *                        preparation dataset's own {@code preparation/<code>/current} and
     *                        {@code preparation/<code>/views} paths instead of the main ones.
     */
    void createTypedViewWithRetry(Long dataflowId, Long providerId, Long datasetId, String tableSchemaId, String tableName, String preparationCode) throws Exception;

    /** Whether typed views are enabled for this dataset - dataset-level override wins, else dataflow-level. */
    boolean isUseViewsEnabled(Long dataflowId, Long datasetId);

    /** Drops the typed view (table + S3 folder) for a table, if it exists. No-op otherwise. */
    void deleteTypedViewIfExists(Long dataflowId, Long providerId, Long datasetId, String tableName, String preparationCode);

    /**
     * Same as createTypedViewWithRetry above, but with datasetSchemaId given explicitly - use when
     * the dataset was just created in the same transaction, so a fresh read of its metabase row
     * might not see it yet.
     */
    void createTypedViewWithRetry(Long dataflowId, Long providerId, Long datasetId, String tableSchemaId, String tableName, String datasetSchemaId, String preparationCode) throws Exception;
}
