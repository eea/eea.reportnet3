package org.eea.interfaces.controller.dataset;

import org.eea.interfaces.vo.dataflow.enums.IntegrationOperationTypeEnum;
import org.eea.interfaces.vo.dataset.*;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.enums.ErrorTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.DatasetEditingStatusVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaIdNameVO;
import org.eea.interfaces.vo.orchestrator.JobPresignedUrlInfo;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.validation.TaskVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import javax.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;

/**
 * The Interface DatasetController.
 */
public interface DatasetController {

  /**
   * The Interface DataSetControllerZuul.
   */
  @FeignClient(value = "dataset", path = "/dataset")
  interface DataSetControllerZuul extends DatasetController {
  }

  @GetMapping("/list-imported-files")
  List<ImportedFilesDirectoriesVO> listImportedFiles(
          @RequestParam("datasetId") Long datasetId);

  @GetMapping("/download-imported-file")
  ResponseEntity<?> downloadImportedFile(
          @RequestParam("dataflowId") Long dataflowId,
          @RequestParam("datasetId") Long datasetId,
          @RequestParam("fileName") String fileName);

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
   * @param fieldSchemaId the field schema id
   * @param fieldValue the field value
   * @return the data tables values
   */
  @GetMapping("TableValueDataset/{id}")
  TableVO getDataTablesValues(@PathVariable("id") Long datasetId,
      @RequestParam("idTableSchema") String idTableSchema,
      @RequestParam(value = "pageNum", defaultValue = "0", required = false) Integer pageNum,
      @RequestParam(value = "pageSize", required = false) Integer pageSize,
      @RequestParam(value = "fields", required = false) String fields,
      @RequestParam(value = "levelError", required = false) ErrorTypeEnum[] levelError,
      @RequestParam(value = "idRules", required = false) String[] idRules,
      @RequestParam(value = "fieldSchemaId", required = false) String fieldSchemaId,
      @RequestParam(value = "fieldValue", required = false) String fieldValue);

  /**
   *
   * @param datasetId
   * @param idTableSchema
   * @param pageNum
   * @param pageSize
   * @param fields
   * @param levelError
   * @param idRules
   * @param fieldSchemaId
   * @param fieldValue
   * @return
   */
  @GetMapping("TableValueDatasetDL/{id}")
  TableVO getDataTablesValuesDL(@PathVariable("id") Long datasetId,
                              @RequestParam("idTableSchema") String idTableSchema,
                              @RequestParam(value = "pageNum", defaultValue = "0", required = false) Integer pageNum,
                              @RequestParam(value = "pageSize", required = false) Integer pageSize,
                              @RequestParam(value = "fields", required = false) String fields,
                              @RequestParam(value = "levelError", required = false) ErrorTypeEnum[] levelError,
                              @RequestParam(value = "idRules", required = false) String[] idRules,
                              @RequestParam(value = "fieldSchemaId", required = false) String fieldSchemaId,
                              @RequestParam(value = "fieldValue", required = false) String fieldValue,
                              @RequestParam(value = "qcCodes", required = false) String[] qcCodes);

  /**
   * Update dataset.
   *
   * @param dataset the dataset
   */
  @PutMapping("/update")
  void updateDataset(@RequestBody DataSetVO dataset);

  @PutMapping("/private/updateStatistics/{id}")
  void updateStatistics(@PathVariable("id") Long datasetId,
                        @RequestParam("isBigDataflow") Boolean isBigDataflow);

  /**
   * Gets the data flow id by id.
   *
   * @param datasetId the dataset id
   * @return the data flow id by id
   */
  @GetMapping("/private/{id}/dataflow")
  Long getDataFlowIdById(@PathVariable("id") Long datasetId);

  /**
   * Insert records.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the id table schema
   * @param records the records
   */
  @PostMapping("/{datasetId}/table/{tableSchemaId}/record")
  void insertRecords(@PathVariable("datasetId") Long datasetId,
                     @PathVariable("tableSchemaId") String tableSchemaId,
                     @RequestParam(value = "preparationCode", required = false) String preparationCode,
                     @RequestBody List<RecordVO> records);

  /**
   * Update records.
   *
   * @param datasetId the dataset id
   * @param records the records
   * @param updateCascadePK the update cascade PK
   * @param tableSchemaId the tableSchemaId
   */
  @PutMapping("/{id}/updateRecord")
  void updateRecords(@PathVariable("id") Long datasetId, @RequestBody List<RecordVO> records,
      @RequestParam(value = "updateCascadePK", required = false) boolean updateCascadePK,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode) throws Exception;

  /**
   * Delete record.
   *
   * @param datasetId the dataset id
   * @param recordId the record id
   * @param deleteCascadePK the delete cascade PK
   */
  @DeleteMapping("/{id}/record/{recordId}")
  void deleteRecord(@PathVariable("id") Long datasetId, @PathVariable("recordId") String recordId,
      @RequestParam(value = "deleteCascadePK", required = false) boolean deleteCascadePK,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode);

  /**
   * Delete dataset data.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param deletePrefilledTables the delete prefilled tables
   */
  @DeleteMapping("/v1/{datasetId}/deleteDatasetData")
  Map<String, Object> deleteDatasetData(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode,
      @RequestParam(value = "deletePrefilledTables", defaultValue = "false",
          required = false) Boolean deletePrefilledTables);

  /**
   * Private delete dataset data.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param technicallyAccepted the technically accepted
   */
  @DeleteMapping("/private/{datasetId}/deleteDatasetData")
  void privateDeleteDatasetData(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "technicallyAccepted", required = true) boolean technicallyAccepted);

  /**
   * Delete import data legacy.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param deletePrefilledTables the delete prefilled tables
   */
  @DeleteMapping("/{datasetId}/deleteImportData")
  void deleteImportDataLegacy(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode,
      @RequestParam(value = "deletePrefilledTables", defaultValue = "false",
          required = false) Boolean deletePrefilledTables);

  /**
   * Delete table data.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   */
  @DeleteMapping("/v1/{datasetId}/deleteTableData/{tableSchemaId}")
  Map<String, Object> deleteTableData(@PathVariable("datasetId") Long datasetId,
      @PathVariable("tableSchemaId") String tableSchemaId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode);

  /**
   * Delete import table legacy.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   */
  @DeleteMapping("/{datasetId}/deleteImportTable/{tableSchemaId}")
  void deleteImportTableLegacy(@PathVariable("datasetId") Long datasetId,
      @PathVariable("tableSchemaId") String tableSchemaId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode);


  /**
   * Export file.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param mimeType the mime type
   * @param exportFilterVO the export filter VO
   */
  @GetMapping(value = "/exportFileDL", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  void exportFileDL(@RequestParam("datasetId") Long datasetId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam("mimeType") String mimeType, @RequestBody ExportFilterVO exportFilterVO,
      @RequestParam(value = "code", required = false) String preparationCode);

  @GetMapping(value = "/tablesUpdated")
  ResponseEntity<?> tablesUpdatedAfterRelease(@RequestParam("datasetId") Long datasetId);

  @GetMapping(value = "/private/datasetsUpdated")
  ResponseEntity<?> datasetsUpdatedAfterRelease(@RequestParam("datasetId") Long datasetId);

  /**
   * Export file DL.
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the table schema id
   * @param mimeType the mime type
   * @param exportFilterVO the export filter VO
   */
  @GetMapping(value = "/exportFile", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  void exportFile(@RequestParam("datasetId") Long datasetId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam("mimeType") String mimeType, @RequestBody ExportFilterVO exportFilterVO);

    /**
   * Export file through integration.
   *
   * @param datasetId the dataset id
   * @param integrationId the integration id
   * @param preparationCode the preparation code
   */
  @GetMapping("/exportFileThroughIntegration")
  void exportFileThroughIntegration(@RequestParam("datasetId") Long datasetId,
      @RequestParam("integrationId") Long integrationId,
      @RequestParam(value = "code", required = false) String preparationCode);

  /**
   * Insert id data schema.
   *
   * @param datasetId the dataset id
   * @param idDatasetSchema the id dataset schema
   */
  @PostMapping("/private/{id}/insertIdSchema")
  void insertIdDataSchema(@PathVariable("id") Long datasetId,
      @RequestParam("idDatasetSchema") String idDatasetSchema);

  /**
   * Update field.
   *
   * @param datasetId the dataset id
   * @param field the field
   * @param updateCascadePK the update cascade PK
   * @param recordId the recordId
   * @param tableSchemaId the tableSchemaId
   */
  @PutMapping("/{id}/updateField")
  void updateField(@PathVariable("id") Long datasetId, @RequestBody FieldVO field,
      @RequestParam(value = "updateCascadePK", required = false) boolean updateCascadePK,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId);

  /**
   * Update fields.
   *
   * @param datasetId the dataset id
   * @param fields the fields
   * @param updateCascadePK the update cascade PK
   * @param recordId the recordId
   * @param tableSchemaId the tableSchemaId
   */
  @PutMapping("/{id}/updateWebformFields")
  void updateWebformFields(@PathVariable("id") Long datasetId, @RequestBody List<FieldVO> fields,
                   @RequestParam(value = "updateCascadePK", required = false) boolean updateCascadePK,
                   @RequestParam(value = "recordId", required = false) String recordId,
                   @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId);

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
  @GetMapping("/{id}/datasetSchemaId/{datasetSchemaId}/fieldSchemaId/{fieldSchemaId}/getFieldsValuesReferenced")
  List<FieldVO> getFieldValuesReferenced(@PathVariable("id") Long datasetIdOrigin,
      @PathVariable("datasetSchemaId") String datasetSchemaId,
      @PathVariable("fieldSchemaId") String fieldSchemaId,
      @RequestParam(value = "conditionalValue", required = false) String conditionalValue,
      @RequestParam(value = "searchValue", required = false) String searchValue,
      @RequestParam(value = "resultsNumber", required = false) Integer resultsNumber);

  /**
   * Gets the referenced dataset id.
   *
   * @param datasetIdOrigin the dataset id origin
   * @param idFieldSchema the id field schema
   * @return the referenced dataset id
   */
  @GetMapping("/private/getReferencedDatasetId")
  Long getReferencedDatasetId(@RequestParam("id") Long datasetIdOrigin,
      @RequestParam("idFieldSchema") String idFieldSchema);

  /**
   * Gets the dataset type.
   *
   * @param datasetId the dataset id
   * @return the dataset type
   */
  @GetMapping("/private/datasetType/{datasetId}")
  DatasetTypeEnum getDatasetType(@PathVariable("datasetId") Long datasetId);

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
  @GetMapping("/v1/{datasetId}/etlExport")
  ResponseEntity<StreamingResponseBody> etlExportDataset(@PathVariable("datasetId") Long datasetId,
      @RequestParam("dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam(value = "limit", required = false) Integer limit,
      @RequestParam(value = "offset", required = false) Integer offset,
      @RequestParam(value = "filterValue", required = false) String filterValue,
      @RequestParam(value = "columnName", required = false) String columnName,
      @RequestParam(value = "dataProviderCodes", required = false) String dataProviderCodes,
      @RequestParam(value = "code", required = false) String preparationCode);

  /**
   * Etl export dataset V 2.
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
   * @return the response entity
   */
  @GetMapping("/v2/etlExport/{datasetId}")
  ResponseEntity<StreamingResponseBody> etlExportDatasetV2(
      @PathVariable("datasetId") Long datasetId, @RequestParam("dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam(value = "limit", required = false) Integer limit,
      @RequestParam(value = "offset", required = false) Integer offset,
      @RequestParam(value = "filterValue", required = false) String filterValue,
      @RequestParam(value = "columnName", required = false) String columnName,
      @RequestParam(value = "dataProviderCodes", required = false) String dataProviderCodes,
      @RequestParam(value = "code", required = false) String preparationCode);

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
  @GetMapping("/{datasetId}/etlExport")
  ResponseEntity<StreamingResponseBody> etlExportDatasetLegacy(
      @PathVariable("datasetId") Long datasetId, @RequestParam("dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam(value = "limit", required = false) Integer limit,
      @RequestParam(value = "offset", required = false) Integer offset,
      @RequestParam(value = "filterValue", required = false) String filterValue,
      @RequestParam(value = "columnName", required = false) String columnName,
      @RequestParam(value = "code", required = false) String preparationCode);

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
   * @return a hashmap
   */
  @GetMapping("/v3/etlExport/{datasetId}")
  Map<String, Object> etlExportDatasetWithJob(@PathVariable("datasetId") Long datasetId,
                                              @RequestParam("dataflowId") Long dataflowId,
                                              @RequestParam(value = "providerId", required = false) Long providerId,
                                              @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                                              @RequestParam(value = "limit", required = false) Integer limit,
                                              @RequestParam(value = "offset", required = false) Integer offset,
                                              @RequestParam(value = "filterValue", required = false) String filterValue,
                                              @RequestParam(value = "columnName", required = false) String columnName,
                                              @RequestParam(value = "dataProviderCodes", required = false) String dataProviderCodes,
                                              @RequestParam(value = "code", required = false) String preparationCode);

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
  @GetMapping("/v4/etlExport/{datasetId}")
  Map<String, Object> etlExportZipCsv(@PathVariable("datasetId") Long datasetId,
                                              @RequestParam("dataflowId") Long dataflowId,
                                              @RequestParam(value = "providerId", required = false) Long providerId,
                                              @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                                              @RequestParam(value = "dataProviderCodes", required = false) String dataProviderCodes,
                                              @RequestParam(value = "includeAttachments", required = false) Boolean includeAttachments,
                                              @RequestParam(value = "code", required = false) String preparationCode);

  @GetMapping("/v5/etlExport/{datasetId}")
  Map<String, Object> etlExportZipParquet(@PathVariable("datasetId") Long datasetId,
                                      @RequestParam("dataflowId") Long dataflowId,
                                      @RequestParam(value = "providerId", required = false) Long providerId,
                                      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                                      @RequestParam(value = "dataProviderCodes", required = false) String dataProviderCodes,
                                      @RequestParam(value = "includeAttachments", required = false) Boolean includeAttachments,
                                      @RequestParam(value = "code", required = false) String preparationCode);

  /**
   * Etl import dataset.
   *
   * @param datasetId the dataset id
   * @param etlDatasetVO the etl dataset VO
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param replaceData
   */
  @PostMapping("/v1/{datasetId}/etlImport")
  Map<String, Object> etlImportDataset(@PathVariable("datasetId") Long datasetId,
      @RequestBody ETLDatasetVO etlDatasetVO, @RequestParam("dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "replaceData", required = false) Boolean replaceData);

  /**
   * Etl import dataset legacy.
   *
   * @param datasetId the dataset id
   * @param etlDatasetVO the etl dataset VO
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param replaceData
   */
  @PostMapping("/{datasetId}/etlImport")
  Map<String, Object> etlImportDatasetLegacy(@PathVariable("datasetId") Long datasetId,
      @RequestBody ETLDatasetVO etlDatasetVO, @RequestParam("dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "replaceData", required = false) Boolean replaceData);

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
  @PostMapping("/{datasetId}/etlImportDL")
  Map<String, Object> etlImportDatasetDL(@PathVariable("datasetId") Long datasetId, @RequestParam("dataflowId") Long dataflowId,
                                       @RequestParam(value = "providerId", required = false) Long providerId,
                                       @RequestParam(value = "replaceData", required = false) Boolean replaceData,
                                       @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                                       @RequestParam(value = "delimiter") String delimiter,
                                       @RequestBody String filePathInS3,
                                       @RequestParam(value = "code", required = false) String preparationCode) throws Exception;


  /**
   * Gets the attachment.
   *
   * @param datasetId the dataset id
   * @param fieldId the field id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param fileName the file name
   * @param recordId the recordId
   * @param providerCode the providerCode
   * @param preparationCode the code that identifies the preparation dataset.
   * @return the attachment
   */
  @GetMapping(value = "/v1/{datasetId}/field/{fieldId}/attachment",
      produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  ResponseEntity<byte[]> getAttachment(@PathVariable("datasetId") Long datasetId,
      @PathVariable("fieldId") String fieldId, @RequestParam(value = "dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
      @RequestParam(value = "fieldName", required = false) String fieldName,
      @RequestParam(value = "fileName", required = false) String fileName,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "providerCode", required = false) String providerCode,
      @RequestParam(value = "preparationCode", required = false) String preparationCode);
  /**
   * Gets the attachment legacy.
   *
   * @param datasetId the dataset id
   * @param fieldId the field id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param fileName the file name
   * @param recordId the recordId
   * @param providerCode the providerCode
   * @return the attachment legacy
   */
  @GetMapping(value = "/{datasetId}/field/{fieldId}/attachment",
      produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  ResponseEntity<byte[]> getAttachmentLegacy(@PathVariable("datasetId") Long datasetId,
      @PathVariable("fieldId") String fieldId, @RequestParam(value = "dataflowId") Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
      @RequestParam(value = "fieldName", required = false) String fieldName,
      @RequestParam(value = "fileName", required = false) String fileName,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "providerCode", required = false) String providerCode);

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
   * @param preparationCode the code that identifies the preparation dataset.
   */
  @PutMapping("/v1/{datasetId}/field/{fieldId}/attachment")
  void updateAttachment(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @PathVariable("fieldId") String idField, @RequestParam("file") MultipartFile file,
      @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
      @RequestParam(value = "fieldName", required = false) String fieldName,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "previousFileName", required = false) String previousFileName,
      @RequestParam(value = "preparationCode", required = false) String preparationCode);

  /**
   * Update attachment legacy.
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param idField the id field
   * @param file the file
   * @param tableSchemaName the table name
   * @param fieldName the field name
   * @param recordId the recordId
   */
  @PutMapping("/{datasetId}/field/{fieldId}/attachment")
  void updateAttachmentLegacy(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @PathVariable("fieldId") String idField, @RequestParam("file") MultipartFile file,
      @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
      @RequestParam(value = "fieldName", required = false) String fieldName,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "previousFileName", required = false) String previousFileName);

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
   * @param preparationCode the code that identifies the preparation dataset.
   */
  @DeleteMapping("/v1/{datasetId}/field/{fieldId}/attachment")
  void deleteAttachment(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @PathVariable("fieldId") String idField,
      @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
      @RequestParam(value = "fieldName", required = false) String fieldName,
      @RequestParam(value = "fileName", required = false) String fileName,
      @RequestParam(value = "recordId", required = false) String recordId,
      @RequestParam(value = "preparationCode", required = false) String preparationCode);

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
  @DeleteMapping("/{datasetId}/field/{fieldId}/attachment")
  void deleteAttachmentLegacy(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @PathVariable("fieldId") String idField,
      @RequestParam(value = "tableSchemaName", required = false) String tableSchemaName,
      @RequestParam(value = "fieldName", required = false) String fieldName,
      @RequestParam(value = "fileName", required = false) String fileName,
      @RequestParam(value = "recordId", required = false) String recordId);

  /**
   * Delete data before replacing.
   *
   * @param datasetId the dataset id
   * @param integrationId the integration id
   * @param operation the operation
   */
  @DeleteMapping("/private/{id}/deleteForReplacing")
  void deleteDataBeforeReplacing(@PathVariable("id") Long datasetId,
      @RequestParam("integrationId") Long integrationId,
      @RequestParam("operation") IntegrationOperationTypeEnum operation);

  /**
   * Insert records multi table.
   *
   * @param datasetId the dataset id
   * @param tableRecords the table records
   */
  @PostMapping("/{datasetId}/insertRecordsMultiTable")
  void insertRecordsMultiTable(@PathVariable("datasetId") Long datasetId,
      @RequestBody List<TableVO> tableRecords) throws Exception;


  /**
   * Import big file data.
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
  @PostMapping("/v2/importFileData/{datasetId}")
  Map<String, Object> importBigFileData(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam("file") MultipartFile file,
      @RequestParam(value = "replace", required = false) boolean replace,
      @RequestParam(value = "integrationId", required = false) Long integrationId,
      @RequestParam(value = "delimiter", required = false) String delimiter,
      @RequestParam(value = "jobId", required = false) Long jobId,
      @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
      @RequestParam(value = "code", required = false) String preparationCode) throws Exception;

  /**
   * Import big file data private.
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
  @PostMapping("/private/importFileData/{datasetId}")
  void importBigFileDataPrivate(@PathVariable("datasetId") Long datasetId,
                         @RequestParam(value = "dataflowId", required = false) Long dataflowId,
                         @RequestParam(value = "providerId", required = false) Long providerId,
                         @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
                         @RequestParam("file") MultipartFile file,
                         @RequestParam(value = "replace", required = false) boolean replace,
                         @RequestParam(value = "integrationId", required = false) Long integrationId,
                         @RequestParam(value = "delimiter", required = false) String delimiter,
                         @RequestParam(value = "jobId", required = false) Long jobId,
                         @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
                         @RequestParam(value = "code", required = false) String preparationCode);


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
  @PostMapping("/v1/{datasetId}/importFileData")
  void importFileData(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam("file") MultipartFile file,
      @RequestParam(value = "replace", required = false) boolean replace,
      @RequestParam(value = "integrationId", required = false) Long integrationId,
      @RequestParam(value = "delimiter", required = false) String delimiter,
      @RequestParam(value = "jobId", required = false) Long jobId,
      @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
      @RequestParam(value = "code", required = false) String preparationCode) throws Exception;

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
  @PostMapping("/{datasetId}/importFileData")
  void importFileDataLegacy(@PathVariable("datasetId") Long datasetId,
      @RequestParam(value = "dataflowId", required = false) Long dataflowId,
      @RequestParam(value = "providerId", required = false) Long providerId,
      @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
      @RequestParam("file") MultipartFile file,
      @RequestParam(value = "replace", required = false) boolean replace,
      @RequestParam(value = "integrationId", required = false) Long integrationId,
      @RequestParam(value = "delimiter", required = false) String delimiter,
      @RequestParam(value = "jobId", required = false) Long jobId,
      @RequestParam(value = "fmeJobId", required = false) String fmeJobId,
      @RequestParam(value = "code", required = false) String preparationCode) throws Exception;


  /**
   * Export file.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @param fileName the file name
   * @return the response entity
   */
  @GetMapping("/exportPublicFile/dataflow/{dataflowId}/dataProvider/{dataProviderId}")
  ResponseEntity<InputStreamResource> exportPublicFile(@PathVariable Long dataflowId,
      @PathVariable Long dataProviderId, @RequestParam String fileName);


  /**
   * Check any schema available in public.
   *
   * @param dataflowId the dataflow id
   * @return true, if successful
   */
  @GetMapping("/private/checkAnySchemaAvailableInPublic")
  boolean checkAnySchemaAvailableInPublic(@RequestParam("dataflowId") Long dataflowId);


  /**
   * Export dataset file.
   *
   * @param datasetId the dataset id
   * @param mimeType the mime type
   */
  @GetMapping(value = "/{datasetId}/exportDatasetFile")
  void exportDatasetFile(@PathVariable("datasetId") Long datasetId,
      @RequestParam("mimeType") String mimeType);


  /**
   * Export dataset file DL.
   *
   * @param datasetId the dataset id
   * @param mimeType the mime type
   */
  @GetMapping(value = "/{datasetId}/exportDatasetFile")
  void exportDatasetFileDL(
      @PathVariable("datasetId") Long datasetId,
      @RequestParam("mimeType") String mimeType,
      @RequestParam(value = "code", required = false) String preparationCode);


  /**
   * Download file.
   *
   * @param datasetId the dataset id
   * @param fileName the file name
   * @param response the response
   */
  @GetMapping("/{datasetId}/downloadFile")
  void downloadFile(@PathVariable Long datasetId, @RequestParam String fileName,
      HttpServletResponse response);



  /**
   * Export reference dataset file.
   *
   * @param dataflowId the dataflow id
   * @param fileName the file name
   * @return the response entity
   */
  @GetMapping("/exportPublicFile/dataflow/{dataflowId}")
  ResponseEntity<InputStreamResource> exportReferenceDatasetFile(@PathVariable Long dataflowId,
      @RequestParam String fileName);

  /**
   * Download file.
   *
   * @param datasetId the dataset id
   * @param fileName the file name
   * @param response the response
   */
  @GetMapping(value = "/{datasetId}/downloadFileDL",
        produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
  void downloadFileDL(@PathVariable Long datasetId, @RequestParam String fileName, HttpServletResponse response,
                      @RequestParam(value = "code", required = false) String preparationCode);

    /**
   * Update check view.
   *
   * @param datasetId the dataset id
   * @param updated the updated
   */
  @PutMapping("/private/viewUpdated/{datasetId}")
  void updateCheckView(@PathVariable("datasetId") Long datasetId, @RequestParam Boolean updated);

  /**
   * Gets the check view.
   *
   * @param datasetId the dataset id
   * @return the check view
   */
  @GetMapping("/{datasetId}/viewUpdated")
  Boolean getCheckView(@PathVariable("datasetId") Long datasetId);

  /**
   * Delete temp etl export.
   *
   * @param datasetId the dataset id
   */
  @DeleteMapping("/private/deleteTempEtlExport/{datasetId}")
  void deleteTempEtlExport(@PathVariable("datasetId") Long datasetId);

  /**
   * Deletes the locks related to import
   * @param datasetId
   * @return
   */
  @DeleteMapping(value = "/deleteLocksToImportProcess/{datasetId}")
  void deleteLocksToImportProcess(@PathVariable("datasetId") Long datasetId);


  /**
   * Deletes the locks related to delete
   * @param datasetId
   * @param tableSchemaId
   * @return
   */
  @DeleteMapping(value = "/private/deleteLocksToDeleteProcess/{datasetId}")
  void deleteLocksToDeleteProcess(@PathVariable("datasetId") Long datasetId,
                                  @RequestParam(value="tableSchemaId", required = false) String tableSchemaId,
                                  @RequestParam(value="preparationCode", required = false) String preparationCode);



  /**
   * Finds tasks by processId and status
   * @param processId
   * @param status
   * @return
   */
  @GetMapping("/private/findTasksByProcessIdAndStatusIn/{processId}")
  List<TaskVO> findTasksByProcessIdAndStatusIn(@PathVariable("processId") String processId, @RequestParam("status") List<ProcessStatusEnum> status);

  /**
   * Creates public files
   *
   * @param dataflowId the dataset id
   * @param providerId the provider id
   */
  @PostMapping("/createPublicFiles")
  void createPublicFiles(@RequestParam("dataflowId") Long dataflowId, @RequestParam("providerId") Long providerId, @RequestParam("createReferenceDatasets") Boolean createReferenceDatasets);

  /**
   * Exports records in zipped file
   * @param datasetId
   * @param dataflowId
   * @param providerId
   * @param tableSchemaId
   * @param limit
   * @param offset
   * @param filterValue
   * @param columnName
   * @param dataProviderCodes
   * @param exportCsv
   * @param includeAttachments
   * @param jobId
   * @return
   */
  @GetMapping("/private/etlExport/createFile/{datasetId}")
  void createFileForEtlExport(
          @PathVariable("datasetId") Long datasetId, @RequestParam("dataflowId") Long dataflowId,
          @RequestParam(value = "providerId", required = false) Long providerId,
          @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
          @RequestParam(value = "limit", required = false) Integer limit,
          @RequestParam(value = "offset", required = false) Integer offset,
          @RequestParam(value = "filterValue", required = false) String filterValue,
          @RequestParam(value = "columnName", required = false) String columnName,
          @RequestParam(value = "dataProviderCodes", required = false) String dataProviderCodes,
          @RequestParam(value = "exportCsv", required = false) Boolean exportCsv,
          @RequestParam(value = "exportParquet", required = false) Boolean exportParquet,
          @RequestParam(value = "includeAttachments", required = false) Boolean includeAttachments,
          @RequestParam(name = "jobId", required = false) Long jobId,
          @RequestParam(value = "code", required = false) String preparationCode) throws Exception;

  /**
   * Update geometry field
   * @param datasetId
   * @return
   */
  @PutMapping("/{datasetId}/updateGeometry")
  void updateGeometry(@PathVariable("datasetId") Long datasetId);

  /**
   * Update geometry field
   * @param datasetId
   * @return
   */
  @PutMapping("/v2/{datasetId}/updateGeometry")
  void updateGeometryV2(@PathVariable("datasetId") Long datasetId);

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
   * @param fileName
   * @param etlImport
   */
  @GetMapping("/{datasetId}/generateImportPresignedUrl")
  JobPresignedUrlInfo generateImportPresignedUrl(@PathVariable("datasetId") Long datasetId,
           @RequestParam(value = "dataflowId", required = false) Long dataflowId,
           @RequestParam(value = "providerId", required = false) Long providerId,
           @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId,
           @RequestParam(value = "replace", required = false) boolean replace,
           @RequestParam(value = "integrationId", required = false) Long integrationId,
           @RequestParam(value = "delimiter", required = false) String delimiter,
           @RequestParam(value = "fileName", required = false) String fileName,
           @RequestParam(value = "etlImport", required = false) Boolean etlImport,
           @RequestParam(value = "code", required = false) String preparationCode);

  /**
   * Convert Parquet To Iceberg Tables
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaIds the tableSchemaIds
   * @param preparationCode the code that identifies the preparation set.
   *
   */
  @PostMapping("/convertParquetToIcebergTables/{datasetId}")
  void convertParquetToIcebergTables(@PathVariable("datasetId") Long datasetId,
                                    @RequestParam(value = "dataflowId") Long dataflowId,
                                    @RequestParam(value = "providerId", required = false) Long providerId,
                                    @RequestParam(value = "tableSchemaIds", required = false) List<String> tableSchemaIds,
                                    @RequestParam(value = "preparationCode", required = false) String preparationCode) throws Exception;

  /**
   * Convert Iceberg To Parquet Tables
   *
   * @param datasetId the dataset id
   * @param dataflowId the dataflow id
   * @param providerId the provider id
   * @param tableSchemaIds the tableSchemaIds
   * @param preparationCode the code that identifies the preparation set.
   *
   */
  @PostMapping("/convertIcebergToParquetTables/{datasetId}")
  void convertIcebergToParquetTables(@PathVariable("datasetId") Long datasetId,
                                    @RequestParam(value = "dataflowId") Long dataflowId,
                                    @RequestParam(value = "providerId", required = false) Long providerId,
                                    @RequestParam(value = "tableSchemaIds", required = false) List<String> tableSchemaIds,
                                    @RequestParam(value = "preparationCode", required = false) String preparationCode) throws Exception;

  /**
   * Check if iceberg table is created
   *
   * @param datasetId the dataset id
   * @param tableSchemaId the tableSchemaId
   * @param preparationCode the code that identifies a preparation dataset
   * @return if the iceberg table is created
   *
   */
  @GetMapping("/isIcebergTableCreated/{datasetId}/{tableSchemaId}")
  Boolean isIcebergTableCreated(@PathVariable("datasetId") Long datasetId,
                                @PathVariable("tableSchemaId") String tableSchemaId,
                                @RequestParam(value = "preparationCode", required = false) String preparationCode);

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
  @GetMapping("/getIcebergTables")
  List<DatasetTableVO> getIcebergTables(@RequestParam(value = "dataflowId") Long dataflowId,
                                        @RequestParam(value = "providerId", required = false) Long providerId,
                                        @RequestParam(value = "datasetId", required = false) Long datasetId,
                                        @RequestParam(value = "preparationCode", required = false) String preparationCode);

  /**
   * Get available for manual editing tables in dataflow
   *
   * @param datasetId the dataset id
   * @return list of tables info
   *
   */
  @GetMapping("/getAvailableForManualEditingTables/{datasetId}")
  List<TableSchemaIdNameVO> getAvailableForManualEditingTables(@PathVariable("datasetId") Long datasetId) throws Exception;

  /**
   * Remove big data folder for dataflow id
   *
   * @param dataflowId the dataset id
   *
   */
  @DeleteMapping("/private/bigDataFolder/dataflow/{dataflowId}")
  void deleteBigDataRootFolder(@PathVariable("dataflowId") Long dataflowId);

  /**
   * Restore prefilled tables
   *
   * @param datasetId the dataset id to be restored
   * @param tableSchemaId the table schema id
   * @return
   *
   */
  @PostMapping("/restorePrefilledTables/{datasetId}")
  void restorePrefilledTables(@PathVariable("datasetId") Long datasetId, @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId) throws Exception;

  /**
   * Get import date and imported number of records
   *
   * @param datasetId the dataset id
   * @return a hashmap where key is tableSchemaId and value are the statistics
   *
   */
  @GetMapping("/getImportRelatedStatistics/{datasetId}")
  Map<String, ImportStatisticsVO> getImportRelatedStatistics(@PathVariable("datasetId") Long datasetId) throws Exception;

  /***
   * Create empty tables for each dataset schema of the dataflow
   *
   * @param datasetMetabaseVO The datasetMetabaseVO object
   * @throws Exception The exception
   */
  @PostMapping("/private/createEmptyTables")
  void createEmptyTables(@RequestBody DataSetMetabaseVO datasetMetabaseVO) throws Exception;

  /***
   * Create empty tables for each table schema of the dataflow
   *
   * @param datasetMetabaseVO The datasetMetabaseVO object
   * @throws Exception The exception
   */
  @PostMapping("/private/{tableSchemaId}/createEmptyTablesV2")
  void createEmptyTablesV2(@RequestBody DataSetMetabaseVO datasetMetabaseVO, @PathVariable("tableSchemaId") String tableSchemaId);

  /***
   * This endpoint was implemented as part of #297461 to create empty tables if needed via postman or curl command
   *
   * @param datasetId The dataset id
   * @param tableSchemaId The table schema id
   * @throws Exception The exception
   */
  @PostMapping("/{datasetId}/createEmptyTablesV3")
  void createEmptyTablesV3(@PathVariable Long datasetId, @RequestParam(value = "tableSchemaId", required = false) String tableSchemaId) throws Exception;

  /**
   * Get released dataset data info
   *
   * @param collectionDatasetId the dataset id
   * @param providerCode the provider code
   * @param tableSchemaId the table schema id
   * @return a ReleasedDatasetDataInfoVO object
   *
   */
  @GetMapping("/getReleasedDatasetDataInfo")
  ReleasedDatasetDataInfoVO getReleasedDatasetDataInfo(@RequestParam("collectionDatasetId") Long collectionDatasetId, @RequestParam(value = "providerCode") String providerCode,
                                                       @RequestParam(value = "tableSchemaId") String tableSchemaId) throws Exception;

  @PostMapping("/private/clearOldLocks")
  int clearOldLocks();

  @PostMapping("/duplicateFieldValueExists/{datasetId}")
  Boolean duplicateFieldValueExists(@PathVariable("datasetId") Long datasetId, @RequestParam(value = "tableSchemaId") String tableSchemaId, @RequestBody FieldVO fieldVO) throws Exception;

  @PutMapping("/{id}/enableEditing")
  void enableEditing(@PathVariable("id") Long datasetId,
  @RequestParam(value = "tableSchemaIds", required = false) List<String> tableSchemaIds);

  @PutMapping("/{id}/disableEditing")
  void disableEditing(@PathVariable("id") Long datasetId);

  @GetMapping("/{id}/editingStatus")
  DatasetEditingStatusVO getEditingStatus(
          @PathVariable("id") Long datasetId,
          @RequestParam(value = "preparationCode", required = false) String preparationCode);

  @GetMapping("/hasEnabledEditingDatasets")
  Boolean hasEnabledEditingDatasets(@RequestParam(value = "dataflowId") Long dataflowId,
                                           @RequestParam(value = "providerId") Long providerId);

  @GetMapping("/v1/{datasetId}/record/{recordId}/geometry")
  ResponseEntity<byte[]> getRecordGeometry(
          @PathVariable("datasetId") Long datasetId,
          @PathVariable("recordId") String recordId,
          @RequestParam("fieldId") String fieldId,
          @RequestParam("fieldName") String fieldName,
          @RequestParam("dataflowId") Long dataflowId,
          @RequestParam(value = "providerId", required = false) Long providerId,
          @RequestParam("idTableSchema") String idTableSchema,
          @RequestParam(value = "downloadFile", required = false, defaultValue = "true") boolean downloadFile
  );

  @DeleteMapping("private/clearDatasetTableForUser")
  void clearDatasetTableForUser(@RequestParam("username") String username);

  @DeleteMapping("/private/clearExpiredDatasetTableLocks")
  void clearExpiredDatasetTableLocks();

  @GetMapping("/private/expiredDatasetTables")
  List<DatasetTableVO> getDatasetTablesWithExpiredEditingLocks();

  @DeleteMapping("/clearDatasetTableLocksByDataset")
  void clearDatasetTableLocksByDataset(@RequestParam("datasetId") Long datasetId);

  @DeleteMapping("/clearDatasetTableLocksByDataflow")
  void clearDatasetTableLocksByDataflow(@RequestParam("dataflowId") Long dataflowId);

  @DeleteMapping("/clearDatasetTableLocksByUser")
  void clearDatasetTableLocksByUser(@RequestParam(value = "username") String username);

  @PostMapping("/createView")
  ResponseEntity<Void> createTypedView(
          @RequestParam Long dataflowId,
          @RequestParam Long providerId,
          @RequestParam Long datasetId,
          @RequestParam String tableName,
          @RequestParam String tableSchemaId,
          @RequestParam(required = false) String preparationCode);
}
