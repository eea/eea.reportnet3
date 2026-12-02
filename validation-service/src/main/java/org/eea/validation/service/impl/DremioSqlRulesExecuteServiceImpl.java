package org.eea.validation.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.commons.lang.StringUtils;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.bson.types.ObjectId;
import org.eea.datalake.service.DremioHelperService;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.annotation.ImportDataLakeCommons;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.exception.DremioValidationException;
import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetController.DataSetControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetSchemaController.DatasetSchemaControllerZuul;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.rule.IntegrityVO;
import org.eea.interfaces.vo.dataset.schemas.rule.RuleVO;
import org.eea.interfaces.vo.validation.TaskVO;
import org.eea.utils.UtilityClass;
import org.eea.validation.persistence.repository.SchemasRepository;
import org.eea.validation.persistence.schemas.DataSetSchema;
import org.eea.validation.persistence.schemas.FieldSchema;
import org.eea.validation.persistence.schemas.TableSchema;
import org.eea.validation.service.DremioRulesExecuteService;
import org.eea.validation.service.DremioRulesService;
import org.eea.validation.service.RulesService;
import org.eea.validation.service.SqlRulesService;
import org.eea.validation.util.FKValidationUtils;
import org.eea.validation.util.UniqueValidationUtils;
import org.eea.validation.util.ValidationFullMessagesHelper;
import org.eea.validation.util.ValidationHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.eea.validation.util.ObjectWrapper;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;

import static org.eea.utils.LiteralConstants.*;
import static org.eea.validation.persistence.data.repository.DatasetExtendedRepositoryImpl.RECORD_ID;

@ImportDataLakeCommons
@Service
public class DremioSqlRulesExecuteServiceImpl implements DremioRulesExecuteService {

    @Value("${parquet.file.path}")
    private String parquetFilePath;
    @Value("${validation.parquet.max.file.size}")
    private Integer validationParquetMaxFileSize;
    @Value("${validation.split.parquet}")
    private boolean validationSplitParquet;
    /**
     * Longer messages are shortened before they are saved, and their full text is kept in S3
     * outside the validation folder: Dremio cannot read or group very long values.
     */
    @Value("${validation.message.max.length:1000}")
    private int validationMessageMaxLength;

    private JdbcTemplate dremioJdbcTemplate;
    private S3Service s3Service;
    private RulesService rulesService;
    private DatasetSchemaControllerZuul datasetSchemaControllerZuul;
    private DremioRulesService dremioRulesService;
    private S3Helper s3Helper;
    private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;
    private SchemasRepository schemasRepository;
    private DataSetControllerZuul dataSetControllerZuul;
    private SqlRulesService sqlRulesService;
    private DremioHelperService dremioHelperService;
    private RepresentativeControllerZuul representativeControllerZuul;
    private ValidationHelper validationHelper;
    /** Keeps the full text of shortened validation messages. */
    @Autowired
    private ValidationFullMessagesHelper validationFullMessagesHelper;

    private static final Logger LOG = LoggerFactory.getLogger(DremioSqlRulesExecuteServiceImpl.class);
    private static final String IS_TABLE_EMPTY = "isTableEmpty";
    private static final String TABLE_EMPTY = "tableEmpty";
    private static final String LOCK = "_lock_";
    private static final String AS_MESSAGE = " as message";
    private static final String COMMA_RECORD_ID = ",record_id";
    private static final String DOUBLE_QUOTATION_MARK = ",\'\'";
    private static final String DREMIO_SQL_VALIDATION_UTILS = "org.eea.validation.util.datalake.DremioSQLValidationUtils";


    @Autowired
    public DremioSqlRulesExecuteServiceImpl(@Qualifier("dremioJdbcTemplate") JdbcTemplate dremioJdbcTemplate, S3Service s3Service, RulesService rulesService,
                                            DatasetSchemaControllerZuul datasetSchemaControllerZuul, DremioRulesService dremioRulesService, S3Helper s3Helper,
                                            DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul, SchemasRepository schemasRepository,
                                            DataSetControllerZuul dataSetControllerZuul, SqlRulesService sqlRulesService, DremioHelperService dremioHelperService,
                                            RepresentativeControllerZuul representativeControllerZuul, ValidationHelper validationHelper) {
        this.dremioJdbcTemplate = dremioJdbcTemplate;
        this.s3Service = s3Service;
        this.rulesService = rulesService;
        this.datasetSchemaControllerZuul = datasetSchemaControllerZuul;
        this.dremioRulesService = dremioRulesService;
        this.dataSetMetabaseControllerZuul = dataSetMetabaseControllerZuul;
        this.schemasRepository = schemasRepository;
        this.dataSetControllerZuul = dataSetControllerZuul;
        this.s3Helper = s3Helper;
        this.sqlRulesService = sqlRulesService;
        this.dremioHelperService = dremioHelperService;
        this.representativeControllerZuul = representativeControllerZuul;
        this.validationHelper = validationHelper;
    }

    @Override
    public void execute(Long dataflowId, Long datasetId, String datasetSchemaId, String tableName, String tableSchemaId, String ruleId, Long dataProviderId,
                        Long taskId, boolean createParquetWithSQL, String preparationCode, boolean useViews) throws DremioValidationException {
        try {
            //if the dataset to validate is of reference type, then the table path should be changed
            //TODO Fix the resolver
            S3PathResolver dataTableResolver = new S3PathResolver(dataflowId, dataProviderId != null ? dataProviderId : 0, datasetId, tableName);
            dataTableResolver.setPreparationCode(preparationCode);
            String path = getPath(datasetId, preparationCode, useViews);

            // Draw validateAsProviderCode from task json if exists.
            String validateAsProviderCode = resolveValidateAsProviderCodeFromTask(taskId);

            // If validation was without a provider code, set to XX to replace the query placeholders.
            if (validateAsProviderCode == null) {
                DataSetMetabaseVO ds = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
                String providerCode = "XX";
                if (ds.getDataProviderId() != null && ds.getDataProviderId() != 0) {
                    DataProviderVO provider = representativeControllerZuul.findDataProviderById(ds.getDataProviderId());
                    if (provider != null && provider.getCode() != null) providerCode = provider.getCode();
                }
                validateAsProviderCode = providerCode;
            }

            String tablePath = s3Service.getTableAsFolderQueryPath(dataTableResolver, path);
            S3PathResolver validationResolver = new S3PathResolver(dataflowId, dataProviderId != null ? dataProviderId : 0, datasetId, S3_VALIDATION);
            validationResolver.setPreparationCode(preparationCode);
            RuleVO ruleVO = rulesService.findRule(datasetSchemaId, ruleId);
            LOG.info("useViews {} used for ruleId {} ruleName {} datasetId {}", useViews, ruleId, ruleVO.getRuleName(), datasetId);
            deleteRuleFolderIfExists(validationResolver, ruleVO);
            int startIndex = ruleVO.getWhenConditionMethod().indexOf(OPEN_PARENTHESIS);
            int endIndex = ruleVO.getWhenConditionMethod().indexOf(CLOSE_PARENTHESIS);
            String ruleMethodName = ruleVO.getWhenConditionMethod().substring(0, startIndex);
            List<String> recordIds = new ArrayList<>();

            String numberOfRecordsQuery = "SELECT COUNT (*) FROM " + tablePath;
            Long rowCount = dremioJdbcTemplate.queryForObject(numberOfRecordsQuery, Long.class);
            if (rowCount == 0 && ruleMethodName.equals(IS_TABLE_EMPTY)) {
                recordIds.add(TABLE_EMPTY);
            }

            List<String> parameters = dremioRulesService.processRuleMethodParameters(ruleVO, startIndex, endIndex);
            String fieldName = datasetSchemaControllerZuul.getFieldName(datasetSchemaId, tableSchemaId, parameters, ruleVO.getReferenceId(), ruleVO.getReferenceFieldSchemaPKId());
            if (fieldName==null) {
                fieldName = "";
            }

            String fileName = datasetId + UNDERSCORE + tableName + UNDERSCORE + ruleVO.getShortCode();

            List<Map<String, Object>> customQueryResultSet = new ArrayList<>();
            if (!ruleMethodName.equals(IS_TABLE_EMPTY)) {
                Class<?> cls = Class.forName(DREMIO_SQL_VALIDATION_UTILS);
                Field[] fields = cls.getDeclaredFields();
                Method factoryMethod = cls.getDeclaredMethod(GET_INSTANCE);
                Object object = factoryMethod.invoke(null, null);
                Field field = Arrays.stream(fields).findFirst().get();
                field.setAccessible(true);
                field.set(object, dremioJdbcTemplate);
                Method method = dremioRulesService.getRuleMethodFromClass(ruleMethodName, cls);

                /**I have checked only the case one (method.getParameters().length) for message parameter value, I don't know if we need to check also the other cases
                 * I have added the getSqlSentence()
                 */
                if((ruleVO.getThenCondition() != null
                    && !ruleVO.getThenCondition().isEmpty()
                    && ruleVO.getThenCondition().get(0).contains("{%"))
                    || (ruleVO.getSqlSentence() != null && ruleVO.getSqlSentence().contains("{%"))) {
                    if (ruleContainCodes(ruleVO)) {
                        replaceCodes(dataTableResolver, ruleVO, validateAsProviderCode);
                    } else {
                        customQueryResultSet = getResultSet(method, ruleMethodName, cls, customQueryResultSet, dataTableResolver, ruleVO, object, validateAsProviderCode);
                    }
                }

                recordIds = getRecordIds(dataTableResolver, tableSchemaId, tablePath, ruleVO, parameters, fieldName, object, method, validateAsProviderCode);
                if (rowCount == 0 && ruleVO.getShortCode().toLowerCase().contains(LOCK.toLowerCase())) {
                    recordIds.add(TABLE_EMPTY);
                }
            }

            if (!recordIds.isEmpty()) {
                runRuleAndCreateParquet(createParquetWithSQL, dataTableResolver, validationResolver, ruleVO, recordIds, fieldName, fileName, customQueryResultSet);
            }
        } catch (Exception e) {
            LOG.error("Error creating validation folder for ruleId {}, datasetId {} and taskId {},{}", ruleId, datasetId, taskId, e.getMessage());
            throw new DremioValidationException(e.getMessage());
        }
    }

    private String getPath(Long datasetId, String preparationCode) {
        DataSetMetabaseVO dataset = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
        String path;
        if (dataset.getDatasetTypeEnum().equals(DatasetTypeEnum.REFERENCE)) {
            path = S3_DATAFLOW_REFERENCE_QUERY_PATH;
        }
        else if (StringUtils.isNotBlank(preparationCode)) {
            path = S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH;
        }
        else {
            path = S3_TABLE_AS_FOLDER_QUERY_PATH;
        }
        return path;
    }

    /**
     * Resolves the main rule-evaluation table path, gated by whether typed Dremio views are
     * enabled for this dataflow/dataset. Only used by the top-level query (record count and
     * getRecordIds) - getModifiedQuery/getDheckIntegrityConstraintRecordIds keep using the
     * 2-arg getPath above, unrelated to rule evaluation.
     */
    private String getPath(Long datasetId, String preparationCode, boolean useViews) {
        DataSetMetabaseVO dataset = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
        String path;
        if (dataset.getDatasetTypeEnum().equals(DatasetTypeEnum.REFERENCE)) {
            path = S3_DATAFLOW_REFERENCE_QUERY_PATH;
        }
        else if (StringUtils.isNotBlank(preparationCode)) {
            path = useViews ? S3_PREPARATION_VIEWS_TABLE_AS_FOLDER_QUERY_PATH : S3_PREPARATION_TABLE_AS_FOLDER_QUERY_PATH;
        }
        else {
            path = useViews ? S3_VIEWS_TABLE_AS_FOLDER_QUERY_PATH : S3_TABLE_AS_FOLDER_QUERY_PATH;
        }
        return path;
    }

    /**
     * If the error message contains the 3 codes just replace them with the real provider code
     *
     * @param dataTableResolver The datatable resolver
     * @param ruleVO The ruleVo object
     */
    private void replaceCodes(S3PathResolver dataTableResolver, RuleVO ruleVO, String validateAsProviderCode) {
        DataSetMetabaseVO dataSetMetabaseVO = dataSetMetabaseControllerZuul.findDatasetMetabaseById(dataTableResolver.getDatasetId());
        // Will be XX if no validateAsProviderCode or providerId is given at all.
        String providerCode = validateAsProviderCode;
        if (dataSetMetabaseVO.getDataProviderId()!=null && dataSetMetabaseVO.getDataProviderId()!=0) {
            DataProviderVO provider = representativeControllerZuul.findDataProviderById(dataSetMetabaseVO.getDataProviderId());
            providerCode = provider.getCode();
        }
        String replacedString = ruleVO.getThenCondition().get(0)
            .replace("{%R3_COUNTRY_CODE%}", providerCode)
            .replace("{%R3_COMPANY_CODE%}", providerCode)
            .replace("{%R3_ORGANIZATION_CODE%}", providerCode);
        ruleVO.getThenCondition().set(0, replacedString);
    }

    /**
     * Check if the message error contains one of the 3 codes
     *
     * @param ruleVO The ruleVo object
     * @return True if contains
     */
    private boolean ruleContainCodes(RuleVO ruleVO) {
        return ruleVO.getThenCondition().get(0).contains("{%R3_COUNTRY_CODE%}")
            || ruleVO.getThenCondition().get(0).contains("{%R3_COMPANY_CODE%}")
            || ruleVO.getThenCondition().get(0).contains("{%R3_ORGANIZATION_CODE%}");
    }

    /**
     * Deletes rule folder if exists
     * @param validationResolver
     * @param ruleVO
     */
    private void deleteRuleFolderIfExists(S3PathResolver validationResolver, RuleVO ruleVO) {
        int ruleIdLength = ruleVO.getRuleId().length();
        String ruleFolderName = ruleVO.getShortCode() + DASH + ruleVO.getRuleId().substring(ruleIdLength-3, ruleIdLength);
        validationResolver.setFilename(ruleFolderName);
        if (StringUtils.isNotBlank(validationResolver.getPreparationCode())) {
            s3Helper.deleteFolder(validationResolver, S3_PREPARATION_TABLE_NAME_PATH);
        }
        else {
            s3Helper.deleteFolder(validationResolver, S3_TABLE_NAME_PATH);
        }
        validationFullMessagesHelper.deleteFullMessagesFile(ruleVO, validationResolver);
    }

    /**
     * runs rule and creates parquet in S3
     * @param createParquetWithSQL
     * @param dataTableResolver
     * @param validationResolver
     * @param ruleVO
     * @param recordIds
     * @param fieldName
     * @throws IOException
     */
    private void runRuleAndCreateParquet(boolean createParquetWithSQL, S3PathResolver dataTableResolver, S3PathResolver validationResolver, RuleVO ruleVO, List<String> recordIds,
                                         String fieldName, String fileName, List<Map<String, Object>> customQueryResultSet) throws Exception {
        int ruleIdLength = ruleVO.getRuleId().length();
        if (createParquetWithSQL) {
            //if the dataset to validate is of reference type, then the validation path should be changed
            StringBuilder validationQuery = dremioRulesService.getS3RuleFolderQueryBuilder(dataTableResolver.getDatasetId(), dataTableResolver.getTableName(), dataTableResolver, validationResolver, ruleVO, fieldName);
            int count = 0;
            for (String recordId : recordIds) {
                if (count != 0) {
                    validationQuery.append(",'");
                }
                validationQuery.append(recordId).append("'");
                if (count == 0) {
                    count++;
                }
            }
            validationQuery.append("))");
            String valQuery = validationQuery.toString();
            if (!recordIds.isEmpty()) {
                valQuery = processValidationQuery(dataTableResolver, ruleVO, fieldName, ruleIdLength, valQuery);
                dremioHelperService.executeSqlStatement(valQuery);
            }
        } else {
            //Defining schema
            List<String> parquetHeaders = Arrays.asList(PK, PARQUET_RECORD_ID_COLUMN_HEADER, VALIDATION_LEVEL, VALIDATION_AREA, MESSAGE, TABLE_NAME, FIELD_NAME, DATASET_ID, QC_CODE, ID_RULE);
            List<Schema.Field> fields = new ArrayList<>();
            for (String header : parquetHeaders) {
                fields.add(new Schema.Field(header, Schema.create(Schema.Type.STRING), null, null));
            }
            Schema schema = Schema.createRecord("Data", null, null, false, fields);
            Map<String, String> headerMap = dremioRulesService.createValidationParquetHeaderMap(dataTableResolver.getDatasetId(), dataTableResolver.getTableName(), ruleVO, fieldName);
            if (!recordIds.isEmpty()) {
                createParquetAndUploadToS3(ruleVO, recordIds, headerMap, schema, fileName, validationResolver, customQueryResultSet);
            }
        }
    }

    /**
     * processes validation query
     * @param dataTableResolver
     * @param ruleVO
     * @param fieldName
     * @param ruleIdLength
     * @param valQuery
     * @return
     */
    private String processValidationQuery(S3PathResolver dataTableResolver, RuleVO ruleVO, String fieldName, int ruleIdLength, String valQuery) {
        if (valQuery.contains(PK_NOT_USED)) {
            valQuery = getModifiedQuery(dataTableResolver, valQuery, "('pkNotUsed')");
            valQuery = valQuery.replace(COMMA_RECORD_ID, DOUBLE_QUOTATION_MARK);
            valQuery = valQuery.replace(fieldName, "");
        } else if (valQuery.contains(TABLE_EMPTY)) {
            valQuery = getModifiedQuery(dataTableResolver, valQuery, "('tableEmpty')");
            valQuery = valQuery.replace(COMMA_RECORD_ID, DOUBLE_QUOTATION_MARK);
        } else if (valQuery.contains(OMISSION)) {
            if (valQuery.contains("('OMISSION','COMISSION')")) {
                valQuery = getModifiedQuery(dataTableResolver, valQuery, "('OMISSION','COMISSION')");
                valQuery = valQuery.replace(COMMA_RECORD_ID, DOUBLE_QUOTATION_MARK);
                valQuery = valQuery.replace("'" + ruleVO.getThenCondition().get(0) + "'" + AS_MESSAGE, "'" + ruleVO.getThenCondition().get(0) + " (COMISSION)'" + AS_MESSAGE);
                dremioJdbcTemplate.execute(valQuery);
                String ruleFolderName = ruleVO.getShortCode()+"-"+ ruleVO.getRuleId().substring(ruleIdLength -3, ruleIdLength);
                valQuery = valQuery.replace(ruleFolderName, ruleFolderName+"-om");
                valQuery = valQuery.replace(COMISSION, OMISSION);
                dremioJdbcTemplate.execute(valQuery);
                return null;
            } else if (valQuery.contains(COMISSION)) {
                valQuery = getModifiedQuery(dataTableResolver, valQuery, "('COMISSION')");
                valQuery = valQuery.replace(COMMA_RECORD_ID, DOUBLE_QUOTATION_MARK);
                valQuery = valQuery.replace("'" + ruleVO.getThenCondition().get(0) + "'" + AS_MESSAGE, "'" + ruleVO.getThenCondition().get(0) + " (COMISSION)'" + AS_MESSAGE);
            } else {
                valQuery = getModifiedQuery(dataTableResolver, valQuery, "('OMISSION')");
                valQuery = valQuery.replace(COMMA_RECORD_ID, DOUBLE_QUOTATION_MARK);
                valQuery = valQuery.replace("'" + ruleVO.getThenCondition().get(0) + "'" + AS_MESSAGE, "'" + ruleVO.getThenCondition().get(0) + " (OMISSION)'" + AS_MESSAGE);

            }
        }
        return valQuery;
    }

    private String getModifiedQuery(S3PathResolver dataTableResolver, String valQuery, String replace) {
        valQuery = valQuery.replace("from " + s3Service.getTableAsFolderQueryPath(dataTableResolver, getPath(dataTableResolver.getDatasetId(), dataTableResolver.getPreparationCode())) + " where record_id in " + replace, "");
        return valQuery;
    }

    /**
     * Gets recordIds
     * @param datatableResolver
     * @param tableSchemaId
     * @param tablePath
     * @param ruleVO
     * @param parameters
     * @param fieldName
     * @param object
     * @param method
     * @return
     * @throws IllegalAccessException
     * @throws InvocationTargetException
     */
    private List<String> getRecordIds(S3PathResolver datatableResolver, String tableSchemaId, String tablePath, RuleVO ruleVO, List<String> parameters, String fieldName, Object object, Method method, String validateAsProviderCode) throws IllegalAccessException, InvocationTargetException {
        List<String> recordIds = new ArrayList<>();
        int parameterLength = method.getParameters().length;
        switch (parameterLength) {
            case 1:
                DataSetMetabaseVO dataSetMetabaseVO = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datatableResolver.getDatasetId());
                String sqlCode = sqlRulesService.proccessQuery(dataSetMetabaseVO, ruleVO.getSqlSentence());
                sqlCode = sqlRulesService.replaceTableNamesWithS3Path(sqlCode, datatableResolver.getDatasetId(), datatableResolver.getPreparationCode());
                // Will be XX if no provider is given at all.
                String providerCode = validateAsProviderCode;
                if (dataSetMetabaseVO.getDataProviderId()!=null && dataSetMetabaseVO.getDataProviderId()!=0) {
                    DataProviderVO provider = representativeControllerZuul.findDataProviderById(dataSetMetabaseVO.getDataProviderId());
                    providerCode = provider.getCode();
                }
                // Will be XX if no validateAsProviderCode or providerId is given at all.
                sqlCode = sqlCode.replace("{%R3_COUNTRY_CODE%}", providerCode);
                sqlCode = sqlCode.replace("{%R3_COMPANY_CODE%}", providerCode);
                sqlCode = sqlCode.replace("{%R3_ORGANIZATION_CODE%}", providerCode);
                recordIds = (List<String>) method.invoke(object, sqlCode);    //isSQLSentenceWithCode
                break;
            case 2:
                recordIds = (List<String>) method.invoke(object, UtilityClass.addQuotesToFieldNames(fieldName), tablePath);  //isUniqueConstraint
                break;
            case 5:
                //checkIntegrityConstraint
                recordIds = getDheckIntegrityConstraintRecordIds(datatableResolver.getDataflowId(), datatableResolver.getDatasetId(), datatableResolver.getDataProviderId(), parameters, object, method);
                break;
            case 9:
                //isfieldFK
                recordIds = getIsFieldFKRecordIds(datatableResolver.getDataflowId(), datatableResolver.getDatasetId(), tableSchemaId, datatableResolver.getDataProviderId(), tablePath, parameters, object, method);
                break;
        }
        return recordIds;
    }

    private List<Map<String, Object>> getResultSet(Method method, String ruleMethodName, Class<?> cls, List<Map<String, Object>> customQueryResultSet, S3PathResolver dataTableResolver, RuleVO ruleVO, Object object, String validateAsProviderCode) throws IllegalAccessException, InvocationTargetException {
        int parameterLength = method.getParameters().length;
        if (parameterLength == 1 && ruleMethodName.equalsIgnoreCase("isSQLSentenceWithCode")) {
            Method method1 = dremioRulesService.getRuleMethodFromClass("isSQLSentenceWithCodeMap", cls);
            customQueryResultSet = getCustomQueryResultSet(dataTableResolver, ruleVO, object, method1, validateAsProviderCode);
        }
        return customQueryResultSet;
    }

    private List<Map<String, Object>> getCustomQueryResultSet(S3PathResolver datatableResolver, RuleVO ruleVO, Object object, Method method, String validateAsProviderCode) throws IllegalAccessException, InvocationTargetException {
        DataSetMetabaseVO dataSetMetabaseVO = dataSetMetabaseControllerZuul.findDatasetMetabaseById(datatableResolver.getDatasetId());
        String sqlCode = sqlRulesService.proccessQuery(dataSetMetabaseVO, ruleVO.getSqlSentence());
        sqlCode = sqlRulesService.replaceTableNamesWithS3Path(sqlCode, datatableResolver.getDatasetId(), datatableResolver.getPreparationCode());
        // Will be XX if no provider is given at all.
        String providerCode = validateAsProviderCode;
        if (dataSetMetabaseVO.getDataProviderId()!=null && dataSetMetabaseVO.getDataProviderId()!=0) {
            DataProviderVO provider = representativeControllerZuul.findDataProviderById(dataSetMetabaseVO.getDataProviderId());
            providerCode = provider.getCode();
        }
        sqlCode = sqlCode.replace("{%R3_COUNTRY_CODE%}", providerCode);
        sqlCode = sqlCode.replace("{%R3_COMPANY_CODE%}", providerCode);
        sqlCode = sqlCode.replace("{%R3_ORGANIZATION_CODE%}", providerCode);
        return (List<Map<String, Object>>) method.invoke(object, sqlCode);
    }

    /**
     * Gets recordsIds in case of isfieldFK rule
     * @param dataflowId
     * @param datasetId
     * @param tableSchemaId
     * @param dataProviderId
     * @param tablePath
     * @param parameters
     * @param object
     * @param method
     * @return
     * @throws IllegalAccessException
     * @throws InvocationTargetException
     */
    private List<String> getIsFieldFKRecordIds(Long dataflowId, Long datasetId, String tableSchemaId, Long dataProviderId, String tablePath, List<String> parameters, Object object, Method method) throws IllegalAccessException, InvocationTargetException {
        List<String> recordIds;
        String fkDatasetSchemaId = dataSetMetabaseControllerZuul.findDatasetSchemaIdById(datasetId);
        String idFieldSchema = parameters.get(1);
        boolean pkMustBeUsed = Boolean.parseBoolean(parameters.get(3));
        DataSetSchema datasetSchemaFK =
                schemasRepository.findByIdDataSetSchema(new ObjectId(fkDatasetSchemaId));
        String idFieldSchemaPKString = FKValidationUtils.getIdFieldSchemaPK(idFieldSchema, datasetSchemaFK);
        FieldSchema fkFieldSchema = FKValidationUtils.getPKFieldFromFKField(datasetSchemaFK, idFieldSchema);
        Long datasetIdRefered =
                dataSetControllerZuul.getReferencedDatasetId(datasetId, idFieldSchemaPKString);

        DataSetSchema datasetSchemaPK = null;
        if (datasetId ==datasetIdRefered) {
            datasetSchemaPK = datasetSchemaFK;
        } else {
            String pkDatasetSchemaId = dataSetMetabaseControllerZuul.findDatasetSchemaIdById(datasetIdRefered);
            datasetSchemaPK =
                    schemasRepository.findByIdDataSetSchema(new ObjectId(pkDatasetSchemaId));
        }
        String foreignKey = fkFieldSchema.getHeaderName();
        List<String> pkAndFkDetailsList = getPkAndFkHeaderValues(datasetSchemaPK, datasetSchemaFK, fkFieldSchema, tableSchemaId);
        String pkTableName = pkAndFkDetailsList.get(0);
        String primaryKey = pkAndFkDetailsList.get(1);
        String optionalPK = pkAndFkDetailsList.get(2);
        String optionalFK = pkAndFkDetailsList.get(3);

        FieldSchema masterConditionalFieldSchema = null;
        if (fkFieldSchema.getReferencedField() != null
                && fkFieldSchema.getReferencedField().getMasterConditionalFieldId() != null) {
            ObjectId masterConditionalFieldId = fkFieldSchema.getReferencedField().getMasterConditionalFieldId();
            masterConditionalFieldSchema = datasetSchemaFK.getTableSchemas().stream()
                    .filter(t -> t.getIdTableSchema().toString().equals(tableSchemaId))
                    .findFirst()
                    .flatMap(t -> t.getRecordSchema().getFieldSchema().stream()
                            .filter(f -> f.getIdFieldSchema().toString().equals(masterConditionalFieldId.toString()))
                            .findFirst())
                    .orElse(null);
        }

        S3PathResolver pkTableResolver = new S3PathResolver(dataflowId, dataProviderId != null ? dataProviderId : 0, datasetIdRefered, pkTableName);
        String pkTablePath = s3Service.getTablePathByDatasetType(datasetSchemaPK.getIdDataFlow(), datasetIdRefered, pkTableName, pkTableResolver);
        recordIds = (List<String>) method.invoke(object, fkFieldSchema, pkMustBeUsed, tablePath, pkTablePath, foreignKey, primaryKey, optionalFK, optionalPK, masterConditionalFieldSchema);  //isfieldFK
        return recordIds;
    }

    /**
     * Gets recordIds in case of checkIntegrityConstraint rule
     * @param dataflowId
     * @param datasetId
     * @param dataProviderId
     * @param parameters
     * @param object
     * @param method
     * @return
     * @throws IllegalAccessException
     * @throws InvocationTargetException
     */
    private List<String> getDheckIntegrityConstraintRecordIds(Long dataflowId, Long datasetId, Long dataProviderId, List<String> parameters, Object object, Method method) throws IllegalAccessException, InvocationTargetException {
        List<String> recordIds;
        List<String> origFieldNames = new ArrayList<>();
        List<String> referFieldNames = new ArrayList<>();
        DataSetSchema originDatasetSchema;
        DataSetSchema referDatasetSchema;
        IntegrityVO integrityVO = rulesService.getIntegrityConstraint(parameters.get(1));
        long datasetIdOrigin = datasetId;
        String originSchemaId = integrityVO.getOriginDatasetSchemaId();
        String referencedSchemaId = integrityVO.getReferencedDatasetSchemaId();
        long datasetIdReferenced;
        originDatasetSchema = schemasRepository.findByIdDataSetSchema(new ObjectId(originSchemaId));
        if (originSchemaId.equals(referencedSchemaId)) {
            datasetIdReferenced = datasetIdOrigin;
            referDatasetSchema = originDatasetSchema;
        } else {
            datasetIdReferenced = dataSetMetabaseControllerZuul.getIntegrityDatasetId(datasetIdOrigin,
                    integrityVO.getOriginDatasetSchemaId(), integrityVO.getReferencedDatasetSchemaId());
            referDatasetSchema = schemasRepository.findByIdDataSetSchema(new ObjectId(referencedSchemaId));
        }
        TableSchema originTableSchema = UniqueValidationUtils.getTableSchemaFromIdFieldSchema(originDatasetSchema, integrityVO.getOriginFields().get(0));
        TableSchema referencedTableSchema = UniqueValidationUtils.getTableSchemaFromIdFieldSchema(referDatasetSchema, integrityVO.getReferencedFields().get(0));
        integrityVO.getOriginFields().forEach(originField -> {
            FieldSchemaVO fieldSchema = datasetSchemaControllerZuul.getFieldSchema(originSchemaId, originField);
            origFieldNames.add(UtilityClass.addQuotesToFieldNames(fieldSchema.getName()));

        });
        integrityVO.getReferencedFields().forEach(referField -> {
            FieldSchemaVO fieldSchema = datasetSchemaControllerZuul.getFieldSchema(referencedSchemaId, referField);
            referFieldNames.add(UtilityClass.addQuotesToFieldNames(fieldSchema.getName()));

        });
        S3PathResolver origTableTableResolver = new S3PathResolver(dataflowId, dataProviderId != null ? dataProviderId : 0, datasetIdOrigin, originTableSchema.getNameTableSchema());
        //if the dataset to validate is of reference type, then the table path should be changed
        String originTablePath = s3Service.getTableAsFolderQueryPath(origTableTableResolver, getPath(datasetId, origTableTableResolver.getPreparationCode()));
        S3PathResolver referTableResolver = new S3PathResolver(dataflowId, dataProviderId != null ? dataProviderId : 0, datasetIdReferenced, referencedTableSchema.getNameTableSchema());
        String referTablePath = s3Service.getTablePathByDatasetType(dataflowId, datasetIdReferenced, referencedTableSchema.getNameTableSchema(), referTableResolver);
        recordIds =  (List<String>) method.invoke(object, originTablePath, referTablePath, origFieldNames, referFieldNames, integrityVO.getIsDoubleReferenced());  //checkIntegrityConstraint
        return recordIds;
    }

    /**
     * creates parquet file
     * @param ruleVO
     * @param recordIds
     * @param headerMap
     * @param schema
     * @throws Exception
     */
    private void createParquetAndUploadToS3(RuleVO ruleVO, List<String> recordIds, Map<String, String> headerMap, Schema schema, String fileName,
                                            S3PathResolver validationResolver, List<Map<String, Object>> customQueryResultSet) throws Exception {
        if (validationSplitParquet) {
            createSplitParquetFilesAndUploadToS3(ruleVO, recordIds, headerMap, schema, fileName, validationResolver, customQueryResultSet);
        } else {
            createParquetFileAndUploadToS3(ruleVO, recordIds, headerMap, schema, fileName, validationResolver, customQueryResultSet);
        }
    }

    /**
     * Creates split parquet files
     * @param ruleVO
     * @param recordIds
     * @param headerMap
     * @param schema
     * @param fileName
     * @param validationResolver
     * @throws Exception
     */
    private void createSplitParquetFilesAndUploadToS3(RuleVO ruleVO, List<String> recordIds, Map<String, String> headerMap, Schema schema, String fileName,
                                                      S3PathResolver validationResolver, List<Map<String, Object>> customQueryResultSet) throws Exception {
        int count = 1;
        int ruleIdLength = ruleVO.getRuleId().length();
        Map<String, String> fullMessages = new HashMap<>();
        for (List<String> recordSubList : Lists.partition(recordIds, validationParquetMaxFileSize)) {
            String subFile = fileName + "_" + count + PARQUET_TYPE;
            String parquetFile = parquetFilePath + subFile;
            try {
                dremioHelperService.deleteFileFromR3IfExists(parquetFile);
                try (ParquetWriter<GenericRecord> writer = AvroParquetWriter
                        .<GenericRecord>builder(new Path(parquetFile))
                        .withSchema(schema)
                        .withCompressionCodec(CompressionCodecName.SNAPPY)
                        .build()) {
                    for (String recordId : recordSubList) {
                        ObjectWrapper objectWrapper = new ObjectWrapper(ruleVO.getThenCondition().get(0), recordId);
                        GenericRecord record = createParquetGenericRecord(headerMap, schema, customQueryResultSet, objectWrapper, fullMessages);
                        writer.write(record);
                    }
                } catch (Exception e1) {
                    LOG.error("Error creating parquet file {},{}", parquetFile, e1.getMessage());
                    throw e1;
                }
                LOG.info("Created validation parquet file {}", parquetFile);
                validationHelper.uploadValidationParquetToS3(ruleVO, validationResolver, subFile, ruleIdLength, parquetFile);
                count++;
            } finally {
                dremioHelperService.deleteFileFromR3IfExists(parquetFile);
            }
        }
        validationFullMessagesHelper.uploadFullMessages(ruleVO, validationResolver, fullMessages);
    }

    /**
     * Creates parquet file
     * @param ruleVO
     * @param recordIds
     * @param headerMap
     * @param schema
     * @param fileName
     * @param validationResolver
     * @throws Exception
     */
    private void createParquetFileAndUploadToS3(RuleVO ruleVO, List<String> recordIds, Map<String, String> headerMap, Schema schema, String fileName,
                                                S3PathResolver validationResolver, List<Map<String, Object>> customQueryResultSet) throws Exception {
        String file = fileName + PARQUET_TYPE;
        String parquetFile = parquetFilePath + file;
        int ruleIdLength = ruleVO.getRuleId().length();
        Map<String, String> fullMessages = new HashMap<>();
        try {
            dremioHelperService.deleteFileFromR3IfExists(parquetFile);
            try (ParquetWriter<GenericRecord> writer = AvroParquetWriter
                    .<GenericRecord>builder(new Path(parquetFile))
                    .withSchema(schema)
                    .withCompressionCodec(CompressionCodecName.SNAPPY)
                    .withPageSize(4 * 1024)
                    .withRowGroupSize(16 * 1024)
                    .build()) {

                for (String recordId : recordIds) {
                    ObjectWrapper objectWrapper = new ObjectWrapper(ruleVO.getThenCondition().get(0), recordId);
                    GenericRecord record = createParquetGenericRecord(headerMap, schema, customQueryResultSet, objectWrapper, fullMessages);
                    writer.write(record);
                }
            } catch (Exception e1) {
                LOG.error("Error creating parquet file {},{}", parquetFile, e1.getMessage());
                throw e1;
            }
           validationHelper.uploadValidationParquetToS3(ruleVO, validationResolver, file, ruleIdLength, parquetFile);
           validationFullMessagesHelper.uploadFullMessages(ruleVO, validationResolver, fullMessages);
        } finally {
            dremioHelperService.deleteFileFromR3IfExists(parquetFile);
        }
    }

    /**
     * Creates parquet generic record
     * @param headerMap
     * @param schema
     * @return The generic Record
     */
    private GenericRecord createParquetGenericRecord(Map<String, String> headerMap, Schema schema, List<Map<String, Object>> customQueryResultSet,
                                                     ObjectWrapper objectWrapper, Map<String, String> fullMessages) {
        GenericRecord record = new GenericData.Record(schema);
        refactorMessage(customQueryResultSet, objectWrapper);
        objectWrapper.setMessage(ValidationFullMessagesHelper.shortenMessage(objectWrapper.getMessage(), fullMessages, validationMessageMaxLength));

        headerMap.put(MESSAGE, objectWrapper.getMessage());
        if (objectWrapper.getRecordId().equals(PK_NOT_USED) || objectWrapper.getRecordId().equals(TABLE_EMPTY)) {
            objectWrapper.setRecordId("");
        } else if (objectWrapper.getRecordId().equals(COMISSION)) {
            objectWrapper.setRecordId("");
            headerMap.put(MESSAGE, objectWrapper.getMessage() + " (COMISSION)");
        } else if (objectWrapper.getRecordId().equals(OMISSION)) {
            objectWrapper.setRecordId("");
            headerMap.put(MESSAGE, objectWrapper.getMessage() + " (OMISSION)");
        }

        for (Map.Entry<String,String> entry : headerMap.entrySet()) {
            record.put(entry.getKey(), entry.getValue());
        }
        record.put(PK, UUID.randomUUID().toString());
        record.put(PARQUET_RECORD_ID_COLUMN_HEADER, objectWrapper.getRecordId());
        return record;
    }

  private static void refactorMessage(List<Map<String, Object>> customQueryResultSet, ObjectWrapper objectWrapper) {
    if (!customQueryResultSet.isEmpty()) {
      for (Map<String, Object> map : customQueryResultSet) {
        if (!objectWrapper.getRecordId().equals(String.valueOf(map.get(RECORD_ID)))) {
          continue;
        }
        if (!map.containsKey("reason")) {
          for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            if (!key.equals(RECORD_ID)) {
              String placeholder = "{%" + key + "%}";
              if (objectWrapper.getMessage().contains(placeholder)) {
                objectWrapper.setMessage(objectWrapper.getMessage().replace(placeholder, String.valueOf(value)));
              }
            }
          }
        } else {
          for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            if (key.equals("reason")) {
              objectWrapper.setMessage(objectWrapper.getMessage().replace("{%reason%}", String.valueOf(value)));
            }
          }
        }
      }
    }
  }

    /**
     * Finds primary key and foreign key field name values
     * @param datasetSchemaPK
     * @param datasetSchemaFK
     * @param fkFieldSchema
     * @param tableSchemaId
     * @return
     */
    private List<String> getPkAndFkHeaderValues(DataSetSchema datasetSchemaPK, DataSetSchema datasetSchemaFK, FieldSchema fkFieldSchema, String tableSchemaId) {
        String primaryKey = null;
        String optionalFK = null;
        String optionalPK = null;
        String pkTableName = null;
        List<String> pkAndFkDetailsList = new ArrayList<>();
        for (TableSchema tableSchema : datasetSchemaPK.getTableSchemas()) {
            for (FieldSchema pKFieldSchema : tableSchema.getRecordSchema().getFieldSchema()) {
                if (pKFieldSchema.getIdFieldSchema().toString().equals(fkFieldSchema.getReferencedField().getIdPk().toString())) {
                    pkTableName = tableSchema.getNameTableSchema();
                    primaryKey = pKFieldSchema.getHeaderName();
                    ObjectId optionalPKId = fkFieldSchema.getReferencedField().getLinkedConditionalFieldId();
                    if (optionalPKId!=null) {
                        Optional<FieldSchema> optionalPKValue = tableSchema.getRecordSchema().getFieldSchema().stream().filter(f -> f.getIdFieldSchema().toString().equals(optionalPKId.toString())).findFirst();
                        if (optionalPKValue.isPresent()) {
                            optionalPK = optionalPKValue.get().getHeaderName();
                        }
                    }
                    ObjectId optionalFKId = fkFieldSchema.getReferencedField().getMasterConditionalFieldId();
                    if (optionalFKId!=null) {
                        Optional<FieldSchema> optionalFKValue = datasetSchemaFK.getTableSchemas().stream().filter(t -> t.getIdTableSchema().toString().equals(tableSchemaId))
                                .findFirst().get().getRecordSchema().getFieldSchema().stream().filter(f -> f.getIdFieldSchema().toString().equals(optionalFKId.toString())).findFirst();
                        if (optionalFKValue.isPresent()) {
                            optionalFK = optionalFKValue.get().getHeaderName();
                        }
                    }
                    break;
                }
            }
        }
        pkAndFkDetailsList.add(pkTableName);
        pkAndFkDetailsList.add(primaryKey);
        pkAndFkDetailsList.add(optionalPK);
        pkAndFkDetailsList.add(optionalFK);
        return pkAndFkDetailsList;
    }

    /**
     * Finds validateAsProviderCode from task json.
     *
     * @param taskId
     * @return String
     */
    private String resolveValidateAsProviderCodeFromTask(Long taskId) {
        if (taskId == null) {
            return null;
        }

        TaskVO task = validationHelper.findTaskById(taskId);
        if (task == null || task.getJson() == null || task.getJson().isBlank()) {
            return null;
        }

        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(task.getJson());
            JsonNode data = root.get("data");
            if (data == null) {
                return null;
            }

            JsonNode node = data.get("validateAsProviderCode");
            if (node == null || node.isNull()) {
                return null;
            }

            String code = node.asText().trim();
            return code.isEmpty() ? null : code;
        } catch (Exception e) {
            LOG.error("Could not parse validateAsProviderCode from task json for taskId {}: {}",
                taskId, e.getMessage());
            return null;
        }
    }
}





















