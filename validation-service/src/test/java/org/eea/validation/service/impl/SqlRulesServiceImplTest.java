package org.eea.validation.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.s3configuration.types.S3Configuration;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.dataset.DataCollectionController.DataCollectionControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetSchemaController.DatasetSchemaControllerZuul;
import org.eea.interfaces.controller.dataset.EUDatasetController.EUDatasetControllerZuul;
import org.eea.interfaces.controller.dataset.ReferenceDatasetController.ReferenceDatasetControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.PaginatedDataflowVO;
import org.eea.interfaces.vo.dataset.DataCollectionVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.EUDatasetVO;
import org.eea.interfaces.vo.dataset.ReferenceDatasetVO;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.dataset.enums.EntityTypeEnum;
import org.eea.interfaces.vo.dataset.enums.ErrorTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.DataSetSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.RecordSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.ReferencedFieldSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.TableSchemaVO;
import org.eea.interfaces.vo.dataset.schemas.rule.RuleVO;
import org.eea.kafka.domain.EEAEventVO;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.validation.exception.EEAForbiddenSQLCommandException;
import org.eea.validation.exception.EEAInvalidSQLException;
import org.eea.validation.mapper.RuleMapper;
import org.eea.validation.persistence.data.domain.FieldValidation;
import org.eea.validation.persistence.data.domain.FieldValue;
import org.eea.validation.persistence.data.domain.RecordValidation;
import org.eea.validation.persistence.data.domain.RecordValue;
import org.eea.validation.persistence.data.domain.TableValue;
import org.eea.validation.persistence.data.domain.Validation;
import org.eea.validation.persistence.data.repository.DatasetRepository;
import org.eea.validation.persistence.repository.RulesRepository;
import org.eea.validation.persistence.repository.SchemasRepository;
import org.eea.validation.persistence.schemas.DataSetSchema;
import org.eea.validation.persistence.schemas.rule.Rule;
import org.eea.validation.persistence.schemas.rule.RulesSchema;
import org.eea.validation.util.SQLCountryCompanyOrganizationCodeUtils;
import org.eea.validation.util.model.QueryVO;
import org.json.simple.JSONArray;
import org.json.simple.parser.ParseException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The Class SqlRulesServiceImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class SqlRulesServiceImplTest {

  @Mock
  private SQLCountryCompanyOrganizationCodeUtils sqlCountryCompanyOrganizationCodeUtils;

  /** The dataset repository. */
  @Mock
  private DatasetRepository datasetRepository;

  /** The dataset schema controller. */
  @Mock
  private DatasetSchemaControllerZuul datasetSchemaController;

  /** The kafka sender utils. */
  @Mock
  private KafkaSenderUtils kafkaSenderUtils;

  /** The rule mapper. */
  @Mock
  private RuleMapper ruleMapper;

  /** The rules repository. */
  @Mock
  private RulesRepository rulesRepository;

  /** The dataset metabase controller. */
  @Mock
  private DataSetMetabaseControllerZuul datasetMetabaseController;

  /** The data collection controller. */
  @Mock
  private DataCollectionControllerZuul dataCollectionController;

  /** The representative controller. */
  @Mock
  private RepresentativeControllerZuul representativeController;

  /** The eu dataset controller. */
  @Mock
  private EUDatasetControllerZuul euDatasetController;


  /** The schemas repository. */
  @Mock
  private SchemasRepository schemasRepository;

  @Mock
  private ReferenceDatasetControllerZuul referenceDatasetController;

  /** The dataset schema controller zuul. */
  @Mock
  private DatasetSchemaControllerZuul datasetSchemaControllerZuul;

  @Mock
  private DataFlowControllerZuul dataFlowControllerZuul;

  @Mock
  private S3Service s3Service;

  @Mock
  private S3Configuration s3PrivateConfiguration;

  @Mock
  private S3Configuration s3PublicConfiguration;

  /** The sql rules service impl. */
  @InjectMocks
  private SqlRulesServiceImpl sqlRulesServiceImpl;

  /** The dataset id. */
  private Long datasetId;

  /** The dataset schema id. */
  private String datasetSchemaId;

  /** The rule. */
  private Rule rule;

  /** The rule VO. */
  private RuleVO ruleVO;

  /** The schema. */
  private DataSetSchemaVO schema;

  /** The security context. */
  private SecurityContext securityContext;

  /** The authentication. */
  private Authentication authentication;

  private DataFlowVO dataFlowVO;
  
  /**
   * The message returned when a QC SQL references a dataset the user may not read.
   */
  private static final String NO_ACCESS = "User doesn't have access to one of the datasets";

  /**
   * Inits the mocks.
   */
  @Before
  public void initMocks() {
    datasetId = 1L;
    datasetSchemaId = new ObjectId().toString();

    rule = new Rule();

    schema = new DataSetSchemaVO();
    schema.setIdDataSetSchema("test");
    List<TableSchemaVO> tables = new ArrayList<>();
    TableSchemaVO table = new TableSchemaVO();
    table.setIdTableSchema("test");
    RecordSchemaVO record = new RecordSchemaVO();
    record.setIdRecordSchema("test");
    List<FieldSchemaVO> fields = new ArrayList<>();
    FieldSchemaVO field = new FieldSchemaVO();
    field.setId("test");
    field.setName("test");
    fields.add(field);
    record.setFieldSchema(fields);
    table.setRecordSchema(record);
    tables.add(table);
    schema.setTableSchemas(tables);

    ruleVO = new RuleVO();
    ruleVO.setSqlSentence("SELECT * from dataset_1.table_value;");


    authentication = Mockito.mock(Authentication.class);
    securityContext = Mockito.mock(SecurityContext.class);
    securityContext.setAuthentication(authentication);
    SecurityContextHolder.setContext(securityContext);

    dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
  }

  /**
   * Test validate SQL rule field.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleField() throws Exception {
    rule.setSqlSentence("SELECT * from dataset_1.table_value");
    rule.setType(EntityTypeEnum.FIELD);
    rule.setReferenceId(new ObjectId());
    rule.setRuleId(new ObjectId());

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    String auxId = new ObjectId().toString();
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
        .thenReturn(auxId);

    List<EUDatasetVO> euDatasetList = new ArrayList<>();
    EUDatasetVO euDataset = new EUDatasetVO();
    euDataset.setId(1L);
    euDataset.setDatasetSchema(auxId);
    euDatasetList.add(euDataset);

    Mockito.when(euDatasetController.findEUDatasetByDataflowId(Mockito.anyLong()))
        .thenReturn(euDatasetList);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(datasetRepository.evaluateSqlRule(Mockito.anyLong(), Mockito.anyString()))
        .thenReturn("");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("SELECT mocked-sql");

    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);

    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(Mockito.any(),
        Mockito.any(), Mockito.any());

  }

  /**
   * Test validate SQL rule record.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleRecord() throws Exception {
    rule.setSqlSentence("SELECT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.RECORD);
    rule.setReferenceId(new ObjectId());
    rule.setRuleId(new ObjectId());

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.REPORTING);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("mocked-sql");

    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);

    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(Mockito.any(),
        Mockito.any(), Mockito.any());

  }

  /**
   * Test validate SQL rule table.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleTable() throws Exception {
    TableValue tableValue = new TableValue();
    List<RecordValue> recordsValue = new ArrayList<>();
    RecordValue recordValue = new RecordValue();
    recordValue.setId("test");
    recordsValue.add(recordValue);
    tableValue.setRecords(recordsValue);

    List<FieldValidation> fieldsValidation = new ArrayList<>();
    FieldValidation fieldV = new FieldValidation();
    FieldValue fieldValue = new FieldValue();
    fieldValue.setId("test");
    fieldV.setFieldValue(fieldValue);
    fieldsValidation.add(fieldV);

    List<RecordValidation> recordsValidation = new ArrayList<>();
    RecordValidation recordV = new RecordValidation();
    recordV.setRecordValue(recordValue);
    recordsValidation.add(recordV);

    rule.setSqlSentence("SELECT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setReferenceId(new ObjectId());
    rule.setRuleId(new ObjectId());

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.REPORTING);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("mocked-sql");

    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);

    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(Mockito.any(),
        Mockito.any(), Mockito.any());

  }


  /**
   * Test validate SQL rule bad sintaxt.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleBadSintaxt() throws Exception {
    rule.setSqlSentence("INSERT * from dataset_1.table_value");
    rule.setType(EntityTypeEnum.FIELD);
    rule.setReferenceId(new ObjectId());
    rule.setRuleId(new ObjectId());

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("mocked-sql");

    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);

    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(Mockito.any(),
        Mockito.any(), Mockito.any());

  }


  /**
   * Test validate SQL rule not passed.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleNotPassed() throws Exception {
    rule = new Rule();
    rule.setSqlSentence("SELECT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setReferenceId(new ObjectId());
    rule.setRuleId(new ObjectId());

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.DESIGN);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");

    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("SELECT * from dataset_1.table_value;");

    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);

    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(Mockito.any(),
        Mockito.any(), Mockito.any());
  }


  /**
   * Test validate SQL rule from datacollection OK.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleFromDatacollectionOK() throws Exception {

    Validation validation = new Validation();
    validation.setLevelError(ErrorTypeEnum.ERROR);

    List<FieldValidation> fieldsValidation = new ArrayList<>();
    FieldValidation fieldV = new FieldValidation();
    fieldV.setValidation(validation);
    FieldValue fieldValue = new FieldValue();
    fieldValue.setId("test");
    fieldV.setFieldValue(fieldValue);
    fieldsValidation.add(fieldV);

    TableValue tableValue = new TableValue();
    List<RecordValue> recordsValue = new ArrayList<>();
    RecordValue recordValue = new RecordValue();
    List<FieldValue> fieldsValue = new ArrayList<>();
    fieldsValue.add(fieldValue);
    recordValue.setFields(fieldsValue);
    recordValue.setId("test");
    recordsValue.add(recordValue);

    tableValue.setRecords(recordsValue);

    String auxId = new ObjectId().toString();
    schema.setIdDataSetSchema(auxId);

    List<RecordValidation> recordsValidation = new ArrayList<>();

    RecordValidation recordV = new RecordValidation();
    recordV.setValidation(validation);
    recordV.setRecordValue(recordValue);
    recordsValidation.add(recordV);

    rule.setSqlSentence("SELECT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setRuleId(new ObjectId());
    rule.setReferenceId(new ObjectId());

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.COLLECTION);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(dataCollectionController.findDataCollectionIdByDataflowId(Mockito.any()))
        .thenReturn(new ArrayList<>());
    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
        .thenReturn(auxId);

    Mockito.when(ruleMapper.classToEntity(ruleVO)).thenReturn(rule);

    List<DataCollectionVO> reportingDatasetList = new ArrayList<>();
    DataCollectionVO reportingDataset = new DataCollectionVO();
    reportingDataset.setId(1L);
    reportingDataset.setDatasetSchema(auxId);
    reportingDatasetList.add(reportingDataset);

    Mockito.when(dataCollectionController.findDataCollectionIdByDataflowId(Mockito.anyLong()))
        .thenReturn(reportingDatasetList);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    sqlRulesServiceImpl.validateSQLRuleFromDatacollection(datasetId, datasetSchemaId, ruleVO);

    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Test validate SQL rule from datacollection KO.
   *
   * @throws Exception the exception
   */
  @Test
  public void testValidateSQLRuleFromDatacollectionKO() throws Exception {
    rule.setSqlSentence("INSERT * from dataset_1.table_value;");
    ruleVO.setSqlSentence("INSERT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setReferenceId(new ObjectId());
    rule.setRuleId(new ObjectId());
    String auxId = new ObjectId().toString();
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.COLLECTION);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(dataCollectionController.findDataCollectionIdByDataflowId(Mockito.any()))
        .thenReturn(new ArrayList<>());
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
        .thenReturn(auxId);
    List<DataCollectionVO> reportingDatasetList = new ArrayList<>();
    DataCollectionVO reportingDataset = new DataCollectionVO();
    reportingDataset.setId(1L);
    reportingDataset.setDatasetSchema(auxId);
    reportingDatasetList.add(reportingDataset);

    Mockito.when(dataCollectionController.findDataCollectionIdByDataflowId(Mockito.anyLong()))
        .thenReturn(reportingDatasetList);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);

    sqlRulesServiceImpl.validateSQLRuleFromDatacollection(datasetId, datasetSchemaId, ruleVO);

    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Test get rule.
   *
   * @throws Exception the exception
   */
  @Test
  public void testGetRule() throws Exception {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    ObjectId idRule = new ObjectId();
    rule.setRuleId(idRule);
    rules.add(rule);
    ruleSchema.setRules(rules);

    when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
        .thenReturn(new ObjectId().toString());
    when(rulesRepository.getActiveAndVerifiedRules(Mockito.any())).thenReturn(ruleSchema);

    assertEquals(rule, (sqlRulesServiceImpl.getRule(1L, idRule.toString())));

  }

  /**
   * Test retrieve table data.
   *
   * @throws Exception the exception
   */
  @Test
  public void testRetrieveTableData() throws Exception {

    Validation validation = new Validation();
    validation.setLevelError(ErrorTypeEnum.ERROR);

    List<FieldValidation> fieldsValidation = new ArrayList<>();
    FieldValidation fieldV = new FieldValidation();
    fieldV.setValidation(validation);
    FieldValue fieldValue = new FieldValue();
    fieldValue.setId("test");
    fieldV.setFieldValue(fieldValue);
    fieldsValidation.add(fieldV);

    TableValue tableValue = new TableValue();
    List<RecordValue> recordsValue = new ArrayList<>();
    RecordValue recordValue = new RecordValue();
    List<FieldValue> fieldsValue = new ArrayList<>();
    fieldsValue.add(fieldValue);
    recordValue.setFields(fieldsValue);
    recordValue.setId("test");
    recordsValue.add(recordValue);

    tableValue.setRecords(recordsValue);


    List<RecordValidation> recordsValidation = new ArrayList<>();

    RecordValidation recordV = new RecordValidation();
    recordV.setValidation(validation);
    recordV.setRecordValue(recordValue);
    recordsValidation.add(recordV);

    rule.setSqlSentence("SELECT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setReferenceId(new ObjectId());
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5ce524fad31fc52540abae73");
    when(datasetRepository.getTableId(Mockito.any(), Mockito.any())).thenReturn(1L);

    DataSetSchema datasetSchema = new DataSetSchema();
    datasetSchema.setTableSchemas(new ArrayList<>());
    when(schemasRepository.findByIdDataSetSchema(Mockito.any())).thenReturn(datasetSchema);
    QueryVO queryVO = new QueryVO(rule.getSqlSentence(), rule, EntityTypeEnum.TABLE.toString(),
        dataset, 1L, Boolean.FALSE);
    assertEquals(queryVO, sqlRulesServiceImpl.retrieveTableData("", queryVO, Boolean.FALSE));

  }

  /**
   * Test retrieve table dataset data.
   *
   * @throws Exception the exception
   */
  @Test
  public void testRetrieveTableDatasetData() throws Exception {

    Validation validation = new Validation();
    validation.setLevelError(ErrorTypeEnum.ERROR);

    List<FieldValidation> fieldsValidations = new ArrayList<>();
    FieldValidation fieldV = new FieldValidation();
    fieldV.setValidation(validation);
    FieldValue fieldValue = new FieldValue();
    fieldValue.setId("test");
    fieldV.setFieldValue(fieldValue);
    fieldsValidations.add(fieldV);

    TableValue tableValue = new TableValue();
    List<RecordValue> recordsValue = new ArrayList<>();
    RecordValue recordValue = new RecordValue();
    List<FieldValue> fieldsValue = new ArrayList<>();
    fieldsValue.add(fieldValue);
    recordValue.setFields(fieldsValue);
    recordValue.setId("test");
    recordsValue.add(recordValue);

    tableValue.setRecords(recordsValue);


    List<RecordValidation> recordsValidation = new ArrayList<>();

    RecordValidation recordV = new RecordValidation();
    recordV.setValidation(validation);
    recordV.setRecordValue(recordValue);
    recordsValidation.add(recordV);

    rule.setSqlSentence("SELECT * from dataset_1.table_value;");
    rule.setType(EntityTypeEnum.DATASET);
    rule.setReferenceId(new ObjectId());


    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5ce524fad31fc52540abae73");
    when(schemasRepository.findByIdDataSetSchema(Mockito.any())).thenReturn(new DataSetSchema());
    QueryVO queryVO = new QueryVO(rule.getSqlSentence(), rule, EntityTypeEnum.DATASET.toString(),
        dataset, 1L, Boolean.FALSE);

    assertEquals(queryVO, sqlRulesServiceImpl.retrieveTableData("", queryVO, Boolean.FALSE));

  }

  /**
   * Validate SQL rules test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRulesTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", false);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);
    dsMetabaseVO.setId(1L);
    dsMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.COLLECTION);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence("sentence");
    rule1.setType(EntityTypeEnum.TABLE);
    rule1.setReferenceId(new ObjectId("5ce524fad31fc52540abae73"));
    rule1.setVerified(Boolean.TRUE);
    rule1.setEnabled(Boolean.FALSE);
    rule1.setWhenCondition("when");
    rule1.setThenCondition(Arrays.asList("when", "woah"));
    rule1.setRuleId(new ObjectId());
    rules.add(rule1);
    ruleSchema.setRules(rules);

    Document recordSchema = new Document();
    Document fieldSchema = new Document();
    fieldSchema.put("_id", "5ce524fad31fc52540abae73");
    fieldSchema.put("typeData", DataType.NUMBER_INTEGER);
    List<Document> fieldSchemas = new ArrayList<>();
    fieldSchemas.add(fieldSchema);
    recordSchema.put("fieldSchemas", fieldSchemas);

    List<Rule> rulesSQL = new ArrayList<>();
    rulesSQL.add(rule1);
    EEAEventVO eeaEventVO = new EEAEventVO();
    eeaEventVO.setEventType(EventType.VALIDATE_MANUAL_QC_COMMAND);
    eeaEventVO.setData(data);

    DataSetSchemaVO schemaVO = new DataSetSchemaVO();
    schemaVO.setIdDataSetSchema("5ce524fad31fc52540abae73");
    schemaVO.setNameDatasetSchema("test");
    TableSchemaVO tableVO = new TableSchemaVO();
    RecordSchemaVO recordVO = new RecordSchemaVO();
    FieldSchemaVO fieldSchemaVO = new FieldSchemaVO();
    fieldSchemaVO.setPkReferenced(true);
    fieldSchemaVO.setId("5ce524fad31fc52540abae73");
    fieldSchemaVO.setPk(true);
    fieldSchemaVO.setType(DataType.LINK);
    ReferencedFieldSchemaVO referenced = new ReferencedFieldSchemaVO();
    referenced.setIdDatasetSchema("5ce524fad31fc52540abae73");
    referenced.setIdPk("5ce524fad31fc52540abae73");
    fieldSchemaVO.setReferencedField(referenced);
    recordVO.setFieldSchema(Arrays.asList(fieldSchemaVO));
    recordVO.setIdRecordSchema("5ce524fad31fc52540abae73");
    tableVO.setRecordSchema(recordVO);
    tableVO.setIdTableSchema("5ce524fad31fc52540abae73");
    tableVO.setNameTableSchema("");
    schemaVO.setTableSchemas(Arrays.asList(tableVO));

    Mockito.when(ruleMapper.entityListToClass(Mockito.any())).thenReturn(Arrays.asList(ruleVO));
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule1);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(dsMetabaseVO);

    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    Mockito.when(rulesRepository.getAllDisabledRules(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.getAllUncheckedRules(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataFlowVO);

    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("mocked-sql");

    sqlRulesServiceImpl.validateSQLRules(1L, "5ce524fad31fc52540abae73", true);
    Mockito.verify(rulesRepository, Mockito.times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void validateSQLRulesCompletedEventTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", false);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.COLLECTION);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence("sentence");
    rule1.setType(EntityTypeEnum.TABLE);
    rule1.setReferenceId(new ObjectId("5ce524fad31fc52540abae73"));
    rule1.setVerified(Boolean.TRUE);
    rule1.setEnabled(Boolean.FALSE);
    rule1.setWhenCondition("when");
    rule1.setThenCondition(Arrays.asList("when", "woah"));
    rule1.setRuleId(new ObjectId());
    rules.add(rule1);
    ruleSchema.setRules(rules);

    Document recordSchema = new Document();
    Document fieldSchema = new Document();
    fieldSchema.put("_id", "5ce524fad31fc52540abae73");
    fieldSchema.put("typeData", DataType.NUMBER_INTEGER);
    List<Document> fieldSchemas = new ArrayList<>();
    fieldSchemas.add(fieldSchema);
    recordSchema.put("fieldSchemas", fieldSchemas);

    List<Rule> rulesSQL = new ArrayList<>();
    rulesSQL.add(rule1);
    EEAEventVO eeaEventVO = new EEAEventVO();
    eeaEventVO.setEventType(EventType.VALIDATE_MANUAL_QC_COMMAND);
    eeaEventVO.setData(data);

    DataSetSchemaVO schemaVO = new DataSetSchemaVO();
    schemaVO.setIdDataSetSchema("5ce524fad31fc52540abae73");
    schemaVO.setNameDatasetSchema("test");
    TableSchemaVO tableVO = new TableSchemaVO();
    RecordSchemaVO recordVO = new RecordSchemaVO();
    FieldSchemaVO fieldSchemaVO = new FieldSchemaVO();
    fieldSchemaVO.setPkReferenced(true);
    fieldSchemaVO.setId("5ce524fad31fc52540abae73");
    fieldSchemaVO.setPk(true);
    fieldSchemaVO.setType(DataType.LINK);
    ReferencedFieldSchemaVO referenced = new ReferencedFieldSchemaVO();
    referenced.setIdDatasetSchema("5ce524fad31fc52540abae73");
    referenced.setIdPk("5ce524fad31fc52540abae73");
    fieldSchemaVO.setReferencedField(referenced);
    recordVO.setFieldSchema(Arrays.asList(fieldSchemaVO));
    recordVO.setIdRecordSchema("5ce524fad31fc52540abae73");
    tableVO.setRecordSchema(recordVO);
    tableVO.setIdTableSchema("5ce524fad31fc52540abae73");
    tableVO.setNameTableSchema("");
    schemaVO.setTableSchemas(Arrays.asList(tableVO));

    Mockito.when(ruleMapper.entityListToClass(Mockito.any())).thenReturn(Arrays.asList(ruleVO));
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule1);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    ruleSchema.setRules(new ArrayList<>());
    Mockito.when(rulesRepository.getAllDisabledRules(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.getAllUncheckedRules(Mockito.any())).thenReturn(ruleSchema);

    DataFlowVO dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("mocked-sql");
    
    sqlRulesServiceImpl.validateSQLRules(1L, "5ce524fad31fc52540abae73", true);
    Mockito.verify(rulesRepository, Mockito.times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void runSQLRuleTest() throws EEAException {

    String sqlRule = "SELECT * from dataset_1.table_value";

    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    DataSetSchemaVO datasetSchemaVO = new DataSetSchemaVO();
    datasetSchemaVO.setIdDataSetSchema("dsId");
    datasetSchemaVO.setTableSchemas(new ArrayList<>());

    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);

    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(datasetSchemaControllerZuul.findDataSchemaByDatasetIdPrivate(1L))
        .thenReturn(datasetSchemaVO);

    Mockito.doNothing().when(datasetRepository)
        .validateQuery(Mockito.anyString(), Mockito.anyLong());

    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString(),
            Mockito.any())).thenAnswer(inv -> inv.getArgument(1));

    sqlRulesServiceImpl.runSqlRule(1L, sqlRule, false, null);

    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + sqlRule + "\n) as q", 1L);

    Mockito.verify(datasetRepository, Mockito.times(1))
        .runSqlRule(Mockito.eq(1L),Mockito.argThat(q -> q != null
                    && q.contains("SELECT * FROM (SELECT * from table_value) as userSelect")
                    && q.contains("OFFSET 0 LIMIT 10"))
        );

    sqlRulesServiceImpl.runSqlRule(1L, sqlRule, true, null);

    Mockito.verify(datasetRepository, Mockito.times(2))
        .validateQuery("explain select * from (" + sqlRule + "\n) as q", 1L);

    Mockito.verify(datasetRepository, Mockito.times(2))
        .runSqlRule(Mockito.eq(1L),Mockito.argThat(q -> q != null && q.contains("OFFSET 0 LIMIT 10")));
  }

  @Test(expected = EEAInvalidSQLException.class)
  public void runSQLRuleInvalidSQLExceptionTest() throws EEAException {

    String sqlRule = "SELECT WRONG SQL RULE";
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(sqlRulesServiceImpl.runSqlRule(datasetId, sqlRule, false))
        .thenThrow(new EEAInvalidSQLException());

    try {
      sqlRulesServiceImpl.runSqlRule(1L, sqlRule, false);
    } catch (EEAInvalidSQLException e) {
      assertEquals("Couldn't execute the SQL Rule", e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAForbiddenSQLCommandException.class)
  public void runSQLRuleForbiddenSQLCommandExceptionTest() throws EEAException {

    String sqlRule = "DELETE * from dataset_111.table_value WHERE VALUE > 5";
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    try {
      sqlRulesServiceImpl.runSqlRule(1L, sqlRule, false);
    } catch (EEAForbiddenSQLCommandException e) {
      assertEquals("SQL Command not allowed in SQL Rule.", e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAForbiddenSQLCommandException.class)
  public void runSQLRuleCreateTableAsSelectIsForbiddenTest() throws EEAException {
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    sqlRulesServiceImpl.runSqlRule(1L, "CREATE TABLE copy_table AS SELECT * FROM dataset_1.table_value", false);
  }

  @Test(expected = EEAForbiddenSQLCommandException.class)
  public void runSQLRuleAlterIsForbiddenTest() throws EEAException {
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    sqlRulesServiceImpl.runSqlRule(1L, "ALTER TABLE dataset_1.table_value REFRESH METADATA", false);
  }

  @Test
  public void runSQLRuleDremioSourcePathsAreForbiddenTest() throws EEAException {
    Mockito.when(s3PrivateConfiguration.getS3DefaultBucketName()).thenReturn("rn3-dataset");
    Mockito.when(s3PrivateConfiguration.getS3IcebergBucketName()).thenReturn("rn3-dataset-iceberg");
    Mockito.when(s3PublicConfiguration.getS3DefaultBucketName()).thenReturn("rn3-dataset-public");
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.DESIGN);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    List<String> forbiddenRules = Arrays.asList(
        "SELECT * FROM \"rn3-dataset\".\"rn3-dataset\".\"df-0000002\".\"dp-0000000\".\"ds-0000002\".\"current\".\"t1\"",
        "SELECT * FROM \"RN3-DATASET-ICEBERG\".\"rn3-dataset-iceberg\".\"df-0000002\".\"t1\"",
        "SELECT * FROM `rn3-dataset-public`.`rn3-dataset-public`.t1",
        "SELECT * FROM sys.jobs",
        "SELECT * FROM \"sys\" . \"jobs\"",
        "SELECT * FROM sys/**/.version",
        "SELECT * FROM sys --x\n.version",
        "SELECT * FROM INFORMATION_SCHEMA.\"TABLES\"",
        "SELECT * FROM \"@user\".t1",
        "SELECT * FROM U&\"rn3\\002ddataset\".t1");
    for (String rule : forbiddenRules) {
      try {
        sqlRulesServiceImpl.runSqlRule(1L, rule, true, null);
        fail("Rule should be forbidden: " + rule);
      } catch (EEAForbiddenSQLCommandException e) {
        // expected
      }
    }
    Mockito.verifyNoInteractions(datasetRepository);
  }

  @Test
  public void runSQLRuleFunctionsReadingTablesFromTextAreForbiddenTest() throws EEAException {
    Mockito.when(s3PrivateConfiguration.getS3DefaultBucketName()).thenReturn("rn3-dataset");
    Mockito.when(s3PrivateConfiguration.getS3IcebergBucketName()).thenReturn("rn3-dataset-iceberg");
    Mockito.when(s3PublicConfiguration.getS3DefaultBucketName()).thenReturn("rn3-dataset-public");
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.DESIGN);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    List<String> forbiddenRules = Arrays.asList(
        "SELECT query_to_xml('SELECT * FROM ' || 'data' || 'set_2.t1', true, false, '') AS x",
        "SELECT QUERY_TO_XML_AND_XMLSCHEMA('SELECT 1', true, false, '')",
        "SELECT table_to_xml('16384'::regclass, true, false, '')",
        "SELECT schema_to_xml('data' || 'set_2', true, false, '')",
        "SELECT database_to_xml(true, false, '')",
        "SELECT * FROM dblink('dbname=datasets', 'SELECT 1') AS t(x int)",
        "SELECT * FROM crosstab('SELECT 1')",
        "SELECT * FROM ts_stat('SELECT to_tsvector(value) FROM data' || 'set_2.field_value')",
        "SELECT ts_rewrite('a'::tsquery, 'SELECT t, s FROM data' || 'set_2.aliases')",
        "SELECT ST_FindExtent('data' || 'set_2', 't1', 'geometry')");
    for (String rule : forbiddenRules) {
      try {
        sqlRulesServiceImpl.runSqlRule(1L, rule, true, null);
        fail("Rule should be forbidden: " + rule);
      } catch (EEAForbiddenSQLCommandException e) {
        // expected
      }
    }
    Mockito.verifyNoInteractions(datasetRepository);
  }

  @Test
  public void runSQLRuleDatasetReferenceIsAllowedWithBucketNamesSetTest() throws EEAException {
    Mockito.when(s3PrivateConfiguration.getS3DefaultBucketName()).thenReturn("rn3-dataset");
    Mockito.when(s3PrivateConfiguration.getS3IcebergBucketName()).thenReturn("rn3-dataset-iceberg");
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString(),
        Mockito.any())).thenAnswer(inv -> inv.getArgument(1));

    String rule = "select t.system_code, t.\"datasetName\" from dataset_1.table_value t";
    sqlRulesServiceImpl.runSqlRule(1L, rule, true, null);

    Mockito.verify(datasetRepository, Mockito.times(1)).validateQuery("explain select * from (" + rule + "\n) as q", 1L);
  }

  @Test
  public void runSQLRuleWithAndParenthesesAreAllowedTest() throws EEAException {
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString(),
        Mockito.any())).thenAnswer(inv -> inv.getArgument(1));

    String withRule = "with t as (select * from dataset_1.table_value) select * from t";
    String parenthesesRule = "  (SELECT * from dataset_1.table_value)";
    sqlRulesServiceImpl.runSqlRule(1L, withRule, true, null);
    sqlRulesServiceImpl.runSqlRule(1L, parenthesesRule, true, null);

    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + withRule + "\n) as q", 1L);
    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + parenthesesRule + "\n) as q", 1L);
  }

  @Test
  public void runSQLRuleLeadingCommentsAreAllowedTest() throws EEAException {
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString(),
        Mockito.any())).thenAnswer(inv -> inv.getArgument(1));

    String lineCommentRule = "--test\nselect * from dataset_1.table_value";
    String slashCommentRule = "//test\r\nselect * from dataset_1.table_value";
    String blockCommentRule = "/* test\n */ (SELECT * from dataset_1.table_value)";
    sqlRulesServiceImpl.runSqlRule(1L, lineCommentRule, true, null);
    sqlRulesServiceImpl.runSqlRule(1L, slashCommentRule, true, null);
    sqlRulesServiceImpl.runSqlRule(1L, blockCommentRule, true, null);

    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + lineCommentRule + "\n) as q", 1L);
    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + slashCommentRule + "\n) as q", 1L);
    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + blockCommentRule + "\n) as q", 1L);
  }

  @Test
  public void runSQLRuleLongLeadingSpacesAreAllowedTest() throws EEAException {
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString(),
        Mockito.any())).thenAnswer(inv -> inv.getArgument(1));

    String longSpacesRule = " \n".repeat(5000) + "SELECT * from dataset_1.table_value";
    sqlRulesServiceImpl.runSqlRule(1L, longSpacesRule, true, null);

    Mockito.verify(datasetRepository, Mockito.times(1))
        .validateQuery("explain select * from (" + longSpacesRule + "\n) as q", 1L);
  }

  @Test(expected = EEAForbiddenSQLCommandException.class)
  public void runSQLRuleCommentBeforeCreateIsForbiddenTest() throws EEAException {
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    sqlRulesServiceImpl.runSqlRule(1L, "/* SELECT */ --select\nCREATE TABLE copy_table AS SELECT * FROM dataset_1.table_value", true, null);
  }

  @Test
  public void evaluateSQLRuleTest() throws EEAException, ParseException {

    String sqlRule = "SELECT * FROM dataset_1.table_value";
    new JSONArray();
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);

    datasetRepository.evaluateSqlRule(1L, "EXPLAIN (FORMAT JSON) " + sqlRule);

    Mockito.verify(datasetRepository, Mockito.times(1)).evaluateSqlRule(1L,
        "EXPLAIN (FORMAT JSON) SELECT * FROM dataset_1.table_value");
  }

  @Test(expected = EEAForbiddenSQLCommandException.class)
  public void evaluateSQLEEAForbiddenSQLCommandExceptionTest() throws EEAException, ParseException {

    String sqlRule = "DELETE * from dataset_1";
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
        .thenReturn(datasetMetabaseVO);

    try {
      sqlRulesServiceImpl.evaluateSqlRule(1L, sqlRule);
    } catch (EEAForbiddenSQLCommandException e) {
      assertEquals("SQL Command not allowed in SQL Rule.", e.getMessage());
      throw e;
    }
  }

  @Test(expected = EEAInvalidSQLException.class)
  public void evaluateSQLEEAInvalidSQLExceptionTest() throws EEAException, ParseException {

    String sqlRule = "SELECT ME AS";
    DataSetMetabaseVO datasetMetabaseVO = new DataSetMetabaseVO();
    datasetMetabaseVO.setDataflowId(1L);
    datasetMetabaseVO.setDatasetTypeEnum(DatasetTypeEnum.EUDATASET);
    Mockito.when(datasetRepository.evaluateSqlRule(1L, sqlRule))
        .thenThrow(new EEAInvalidSQLException());

    try {
      datasetRepository.evaluateSqlRule(1L, sqlRule);
    } catch (EEAInvalidSQLException e) {
      throw e;
    }
  }
  
  // ------------------------------------------------------------------------------------------------
  // VG-026 (CWE-639): every dataset_<id> reference in a QC SQL must reach the cross-dataset
  // authorization, whatever its letter case or position. PostgreSQL treats unquoted names
  // case-insensitively, so DATASET_999.t reads the schema dataset_999.
  // Datasets used below: 1 and 5 belong to the user's dataflow 1, 300 is a reference dataset
  // (reference dataflow 3), 999 belongs to another dataflow (2).
  // ------------------------------------------------------------------------------------------------
  
  /**
   * Run SQL rule uppercase other dataflow reference test: the case from the report.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleUppercaseOtherDataflowReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    assertRunSqlRuleRefused("SELECT * FROM DATASET_999.table_value", true);
  }
  
  /**
   * Run SQL rule mixed case other dataflow reference test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleMixedCaseOtherDataflowReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    assertRunSqlRuleRefused("SELECT * FROM Dataset_999.table_value", true);
  }
  
  /**
   * Run SQL rule uppercase other dataflow reference without internal fields test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleUppercaseOtherDataflowReferenceWithoutInternalFieldsTest()
          throws EEAException {
    mockCrossDatasetChecks();
    assertRunSqlRuleRefused("SELECT * FROM DATASET_999.table_value", false);
  }
  
  /**
   * Run SQL rule other dataflow reference in a word with an allowed one test: the old parser read
   * only the first id of each space-separated word.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleOtherDataflowReferenceAfterAllowedOneTest() throws EEAException {
    mockCrossDatasetChecks();
    assertRunSqlRuleRefused(
            "SELECT a.id FROM dataset_1.table_value a,DATASET_999.table_value b WHERE a.id=b.id", false);
  }
  
  /**
   * Run SQL rule other dataflow reference spellings test: every spelling PostgreSQL resolves to
   * the schema dataset_999 is refused before anything runs.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleOtherDataflowReferenceSpellingsTest() throws EEAException {
    mockCrossDatasetChecks();
    String[] refused = {"SELECT * FROM dataset_999.table_value",
            "SELECT * FROM \"dataset_999\".table_value", "SELECT * FROM dataset_999 . table_value",
            "SELECT * FROM\tDATASET_999.table_value", "SELECT * FROM\nDATASET_999.table_value",
            "SELECT * FROM (SELECT * FROM DATASET_999.table_value) x",
            "SELECT count(*) FROM(DATASET_999.table_value)",
            "SELECT * FROM dataset_5.table_value t JOIN DaTaSeT_999.table_value u ON t.id = u.id",
            "SELECT * FROM dataset_1.table_value WHERE id IN (SELECT id FROM DATASET_999.table_value)"};
    for (String sql : refused) {
      for (boolean showInternalFields : new boolean[]{true, false}) {
        try {
          sqlRulesServiceImpl.runSqlRule(datasetId, sql, showInternalFields, null);
          fail("Cross-dataflow reference not refused: " + sql);
        } catch (EEAException e) {
          assertEquals(sql, NO_ACCESS, e.getMessage());
        }
      }
    }
    Mockito.verify(datasetRepository, never()).validateQuery(Mockito.anyString(), Mockito.anyLong());
    Mockito.verify(datasetRepository, never()).runSqlRule(Mockito.anyLong(), Mockito.anyString());
  }
  
  /**
   * Run SQL rule uppercase same dataflow reference test: a reference the user may read still runs.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleUppercaseSameDataflowReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    mockRunSqlRuleExecution();
    String sql = "SELECT * FROM DATASET_5.table_value";
    
    sqlRulesServiceImpl.runSqlRule(datasetId, sql, true, null);
    
    Mockito.verify(datasetMetabaseController, times(1)).findDatasetMetabaseById(5L);
    Mockito.verify(datasetRepository, times(1)).runSqlRule(datasetId,
            "SELECT * FROM (" + sql + ") as userSelect OFFSET 0 LIMIT 10");
  }
  
  /**
   * Run SQL rule uppercase reference dataflow reference test: reference datasets stay readable.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleUppercaseReferenceDataflowReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    mockRunSqlRuleExecution();
    String sql = "SELECT * FROM dataset_1.table_value a JOIN DATASET_300.table_value r ON a.id=r.id";
    
    sqlRulesServiceImpl.runSqlRule(datasetId, sql, true, null);
    
    Mockito.verify(datasetRepository, times(1)).runSqlRule(datasetId,
            "SELECT * FROM (" + sql + ") as userSelect OFFSET 0 LIMIT 10");
  }
  
  /**
   * Run SQL rule name containing dataset text test: an alias such as my_dataset_count is not a
   * dataset reference (the old parser failed on it with "SQL sentence has wrong format").
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleNameContainingDatasetTextTest() throws EEAException {
    mockRunSqlRuleExecution();
    String sql = "SELECT count(*) AS my_dataset_count, 'dataset_x' AS label FROM table_value";
    
    sqlRulesServiceImpl.runSqlRule(datasetId, sql, true, null);
    
    Mockito.verify(datasetMetabaseController, never()).findDatasetMetabaseById(Mockito.longThat(
            id -> !id.equals(datasetId)));
    Mockito.verify(datasetRepository, times(1)).runSqlRule(datasetId,
            "SELECT * FROM (" + sql + ") as userSelect OFFSET 0 LIMIT 10");
  }
  
  /**
   * Evaluate SQL rule uppercase other dataflow reference test: the cost (EXPLAIN) is not computed.
   *
   * @throws EEAException   the EEA exception
   * @throws ParseException the parse exception
   */
  @Test
  public void evaluateSQLRuleUppercaseOtherDataflowReferenceTest()
          throws EEAException, ParseException {
    mockCrossDatasetChecks();
    try {
      sqlRulesServiceImpl.evaluateSqlRule(datasetId, "SELECT * FROM DATASET_999.table_value");
      fail("Cross-dataflow reference not refused");
    } catch (EEAException e) {
      assertEquals(NO_ACCESS, e.getMessage());
    }
    Mockito.verify(datasetRepository, never()).validateQuery(Mockito.anyString(), Mockito.anyLong());
    Mockito.verify(datasetRepository, never()).evaluateSqlRule(Mockito.anyLong(),
            Mockito.anyString());
  }
  
  /**
   * Evaluate SQL rule uppercase same dataflow reference test.
   *
   * @throws EEAException   the EEA exception
   * @throws ParseException the parse exception
   */
  @Test
  public void evaluateSQLRuleUppercaseSameDataflowReferenceTest()
          throws EEAException, ParseException {
    mockCrossDatasetChecks();
    String sql = "SELECT * FROM DATASET_5.table_value";
    Mockito.when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    Mockito.when(datasetRepository.evaluateSqlRule(datasetId, "EXPLAIN (FORMAT JSON) " + sql))
            .thenReturn("[{\"Plan\":{\"Total Cost\":12.5}}]");
    
    assertEquals(Double.valueOf(12.5), sqlRulesServiceImpl.evaluateSqlRule(datasetId, sql));
  }
  
  /**
   * Validate SQL rule uppercase other dataflow reference test: the rule is saved disabled, with the
   * datasets it may not read in its error.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRuleUppercaseOtherDataflowReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(),
            Mockito.anyString())).thenAnswer(inv -> inv.getArgument(1));
    rule.setRuleId(new ObjectId());
    rule.setEnabled(true);
    rule.setSqlSentence("SELECT * FROM DATASET_999.table_value");
    
    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);
    
    assertFalse(rule.isEnabled());
    assertFalse(rule.getVerified());
    assertEquals("Datasets [999] not from this dataflow", rule.getSqlError());
    Mockito.verify(datasetRepository, never()).validateQuery(Mockito.anyString(), Mockito.anyLong());
    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(
            Mockito.eq(EventType.INVALIDATED_QC_RULE_EVENT), Mockito.any(), Mockito.any());
  }
  
  /**
   * Validate SQL rule uppercase same dataflow reference test: the rule is saved verified.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRuleUppercaseSameDataflowReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    String sql = "SELECT * FROM DATASET_5.table_value";
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(),
            Mockito.anyString())).thenAnswer(inv -> inv.getArgument(1));
    Mockito.when(datasetRepository.evaluateSqlRule(datasetId, "EXPLAIN (FORMAT JSON) " + sql))
            .thenReturn("[{\"Plan\":{\"Total Cost\":3.0}}]");
    rule.setRuleId(new ObjectId());
    rule.setEnabled(true);
    rule.setSqlSentence(sql);
    
    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);
    
    assertTrue(rule.isEnabled());
    assertTrue(rule.getVerified());
    assertEquals(Double.valueOf(3.0), rule.getSqlCost());
    // trial EXPLAIN in validateRule, then again in evaluateSqlRule for the cost
    Mockito.verify(datasetRepository, times(2))
            .validateQuery("explain select * from (" + sql + "\n) as q", datasetId);
    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(
            Mockito.eq(EventType.VALIDATED_QC_RULE_EVENT), Mockito.any(), Mockito.any());
  }
  
  /**
   * Run SQL rule dataset id too long test: an id that is no valid number is refused, never run.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void runSQLRuleDatasetIdTooLongTest() throws EEAException {
    mockCrossDatasetChecks();
    try {
      sqlRulesServiceImpl.runSqlRule(datasetId, "SELECT * FROM DATASET_99999999999999999999.t",
              true, null);
      fail("Invalid dataset id not refused");
    } catch (NumberFormatException e) {
      assertEquals("Wrong id for dataset in SQL Rule execution", e.getMessage());
    }
    Mockito.verify(datasetRepository, never()).runSqlRule(Mockito.anyLong(), Mockito.anyString());
  }
  
  /**
   * Evaluate SQL rule dataset id too long test.
   *
   * @throws EEAException   the EEA exception
   * @throws ParseException the parse exception
   */
  @Test
  public void evaluateSQLRuleDatasetIdTooLongTest() throws EEAException, ParseException {
    mockCrossDatasetChecks();
    try {
      sqlRulesServiceImpl.evaluateSqlRule(datasetId, "SELECT * FROM DATASET_99999999999999999999.t");
      fail("Invalid dataset id not refused");
    } catch (EEAInvalidSQLException e) {
      assertEquals("Wrong id for dataset in SQL Rule execution", e.getMessage());
    }
    Mockito.verify(datasetRepository, never()).evaluateSqlRule(Mockito.anyLong(),
            Mockito.anyString());
  }
  
  /**
   * Validate SQL rule dataset id too long test: the rule is saved disabled.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRuleDatasetIdTooLongTest() throws EEAException {
    mockCrossDatasetChecks();
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(),
            Mockito.anyString())).thenAnswer(inv -> inv.getArgument(1));
    rule.setRuleId(new ObjectId());
    rule.setEnabled(true);
    rule.setSqlSentence("SELECT * FROM DATASET_99999999999999999999.t");
    
    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);
    
    assertFalse(rule.isEnabled());
    assertEquals("Syntax not allowed", rule.getSqlError());
    Mockito.verify(datasetRepository, never()).validateQuery(Mockito.anyString(), Mockito.anyLong());
  }
  
  /**
   * Validate SQL rule quoted and spaced reference test: references written as a quoted name or
   * with a space before the dot, which Run SQL accepts, are also saved verified.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRuleQuotedAndSpacedReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    String sql = "SELECT * FROM \"dataset_5\".\"table_value\" t JOIN dataset_5 .table_value u "
            + "ON t.id = u.id";
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(),
            Mockito.anyString())).thenAnswer(inv -> inv.getArgument(1));
    Mockito.when(datasetRepository.evaluateSqlRule(datasetId, "EXPLAIN (FORMAT JSON) " + sql))
            .thenReturn("[{\"Plan\":{\"Total Cost\":4.0}}]");
    rule.setRuleId(new ObjectId());
    rule.setEnabled(true);
    rule.setSqlSentence(sql);
    
    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);
    
    assertTrue(rule.isEnabled());
    assertTrue(rule.getVerified());
    assertEquals(Double.valueOf(4.0), rule.getSqlCost());
    Mockito.verify(datasetMetabaseController, Mockito.atLeastOnce()).findDatasetSchemaIdById(5L);
    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(
            Mockito.eq(EventType.VALIDATED_QC_RULE_EVENT), Mockito.any(), Mockito.any());
  }
  
  /**
   * Validate SQL rule dataset text not reference test: "dataset_" inside an alias, a field name or
   * a LIKE pattern is no dataset reference, so the rule is saved verified.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRuleDatasetTextNotReferenceTest() throws EEAException {
    mockCrossDatasetChecks();
    String sql = "SELECT count(*) AS my_dataset_count FROM table_value "
            + "WHERE dataset_code LIKE '%dataset_%'";
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    Mockito.when(dataFlowControllerZuul.getMetabaseById(1L)).thenReturn(dataFlowVO);
    Mockito.when(datasetRepository.evaluateSqlRule(datasetId, "EXPLAIN (FORMAT JSON) " + sql))
            .thenReturn("[{\"Plan\":{\"Total Cost\":2.0}}]");
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(),
            Mockito.anyString())).thenAnswer(inv -> inv.getArgument(1));
    rule.setRuleId(new ObjectId());
    rule.setEnabled(true);
    rule.setSqlSentence(sql);
    
    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);
    
    assertTrue(rule.isEnabled());
    assertTrue(rule.getVerified());
    assertEquals(Double.valueOf(2.0), rule.getSqlCost());
    Mockito.verify(datasetMetabaseController, never()).findDatasetSchemaIdById(Mockito.anyLong());
    Mockito.verify(datasetRepository, times(2))
            .validateQuery("explain select * from (" + sql + "\n) as q", datasetId);
  }
  
  /**
   * Validate SQL rule lowercase dataset id too long test: a lowercase reference whose id is no
   * valid number stops the processing of the query before any check, so the rule is saved
   * disabled.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateSQLRuleLowercaseDatasetIdTooLongTest() throws EEAException {
    mockCrossDatasetChecks();
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    rule.setRuleId(new ObjectId());
    rule.setEnabled(true);
    rule.setSqlSentence("SELECT * FROM dataset_99999999999999999999.table_value");
    
    sqlRulesServiceImpl.validateSQLRule(datasetId, datasetSchemaId, rule);
    
    assertFalse(rule.isEnabled());
    assertFalse(rule.getVerified());
    assertEquals("Syntax not allowed", rule.getSqlError());
    Mockito.verify(datasetMetabaseController, never()).findDatasetSchemaIdById(Mockito.anyLong());
    Mockito.verify(datasetRepository, never()).validateQuery(Mockito.anyString(), Mockito.anyLong());
    Mockito.verify(kafkaSenderUtils, times(1)).releaseNotificableKafkaEvent(
            Mockito.eq(EventType.INVALIDATED_QC_RULE_EVENT), Mockito.any(), Mockito.any());
  }
  
  /**
   * Asserts that runSqlRule refuses the SQL with the no-access message and runs nothing.
   *
   * @param sql                the QC SQL
   * @param showInternalFields the show internal fields
   * @throws EEAException the EEA exception
   */
  private void assertRunSqlRuleRefused(String sql, boolean showInternalFields)
          throws EEAException {
    try {
      sqlRulesServiceImpl.runSqlRule(datasetId, sql, showInternalFields, null);
      fail("Cross-dataflow reference not refused: " + sql);
    } catch (EEAException e) {
      assertEquals(NO_ACCESS, e.getMessage());
    }
    Mockito.verify(datasetRepository, never()).validateQuery(Mockito.anyString(), Mockito.anyLong());
    Mockito.verify(datasetRepository, never()).runSqlRule(Mockito.anyLong(), Mockito.anyString());
  }
  
  /**
   * Mocks the metabase for the cross-dataset checks: datasets 1 and 5 (the user's DESIGN dataset
   * 1 among them) belong to dataflow 1, dataset 300 to reference dataflow 3 and dataset 999 to
   * dataflow 2.
   */
  private void mockCrossDatasetChecks() {
    Mockito.lenient().when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenAnswer(invocation -> {
              Long id = invocation.getArgument(0);
              DataSetMetabaseVO dataset = new DataSetMetabaseVO();
              dataset.setId(id);
              dataset.setDatasetTypeEnum(DatasetTypeEnum.DESIGN);
              dataset.setDataflowId(id == 999L ? 2L : id == 300L ? 3L : 1L);
              return dataset;
            });
    DataFlowVO referenceDataflow = new DataFlowVO();
    referenceDataflow.setId(3L);
    PaginatedDataflowVO referenceDataflows = new PaginatedDataflowVO();
    referenceDataflows.setDataflows(List.of(referenceDataflow));
    Mockito.lenient().when(dataFlowControllerZuul.findReferenceDataflows(Mockito.any(),
                    Mockito.any(), Mockito.anyBoolean(), Mockito.any(), Mockito.any()))
            .thenReturn(referenceDataflows);
    ReferenceDatasetVO referenceDataset = new ReferenceDatasetVO();
    referenceDataset.setId(300L);
    Mockito.lenient().when(referenceDatasetController.findReferenceDatasetByDataflowId(3L))
            .thenReturn(List.of(referenceDataset));
  }
  
  /**
   * Mocks what runSqlRule needs to reach the execution of an allowed SQL.
   */
  private void mockRunSqlRuleExecution() {
    Mockito.lenient().when(datasetMetabaseController.findDatasetMetabaseById(datasetId))
            .thenAnswer(invocation -> {
              DataSetMetabaseVO dataset = new DataSetMetabaseVO();
              dataset.setId(datasetId);
              dataset.setDatasetTypeEnum(DatasetTypeEnum.DESIGN);
              dataset.setDataflowId(1L);
              return dataset;
            });
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(),
            Mockito.anyString(), Mockito.any())).thenAnswer(inv -> inv.getArgument(1));
  }

}
