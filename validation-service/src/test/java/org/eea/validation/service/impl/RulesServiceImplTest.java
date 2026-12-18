package org.eea.validation.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.io.IOUtils;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.S3Service;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetSchemaController;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.interfaces.dto.dataset.schemas.rule.RuleExpressionDTO;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.enums.TypeStatusEnum;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.DesignDatasetVO;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.EntityTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.*;
import org.eea.interfaces.vo.dataset.schemas.audit.DatasetHistoricRuleVO;
import org.eea.interfaces.vo.dataset.schemas.audit.RuleHistoricInfoVO;
import org.eea.interfaces.vo.dataset.schemas.rule.IntegrityVO;
import org.eea.interfaces.vo.dataset.schemas.rule.RuleVO;
import org.eea.interfaces.vo.dataset.schemas.rule.RulesSchemaVO;
import org.eea.interfaces.vo.ums.UserRepresentationVO;
import org.eea.kafka.domain.EEAEventVO;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.validation.mapper.*;
import org.eea.validation.persistence.data.repository.DatasetRepository;
import org.eea.validation.persistence.repository.*;
import org.eea.validation.persistence.schemas.*;
import org.eea.validation.persistence.schemas.audit.Audit;
import org.eea.validation.persistence.schemas.audit.RuleHistoricInfo;
import org.eea.validation.persistence.schemas.rule.Rule;
import org.eea.validation.persistence.schemas.rule.RulesSchema;
import org.eea.validation.service.SqlRulesService;
import org.eea.validation.util.SQLCountryCompanyOrganizationCodeUtils;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/** The Class RulesServiceImplTest. */
@RunWith(MockitoJUnitRunner.class)
public class RulesServiceImplTest {

  @Mock
  private SQLCountryCompanyOrganizationCodeUtils sqlCountryCompanyOrganizationCodeUtils;

  /** The rules repository. */
  @Mock
  private RulesRepository rulesRepository;

  /** The rules schema mapper. */
  @Mock
  private RulesSchemaMapper rulesSchemaMapper;

  /** The schemas repository. */
  @Mock
  private SchemasRepository schemasRepository;

  /** The rule mapper. */
  @Mock
  private RuleMapper ruleMapper;

  /** The data set metabase controller zuul. */
  @Mock
  private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;

  /** The rules sequence repository. */
  @Mock
  private RulesSequenceRepository rulesSequenceRepository;

  /** The integrity schema repository. */
  @Mock
  private IntegritySchemaRepository integritySchemaRepository;

  /** The integrity mapper. */
  @Mock
  private IntegrityMapper integrityMapper;

  /**
   * The kafka sender utils.
   */
  @Mock
  private KafkaSenderUtils kafkaSenderUtils;

  /** The unique repository. */
  @Mock
  private UniqueConstraintRepository uniqueRepository;

  @Mock
  private AuditRepository auditRepository;

  @Mock
  private RuleHistoricInfoMapper ruleHistoricInfoMapper;

  @Mock
  private DataFlowControllerZuul dataflowControllerZuul;

  @Mock
  private DatasetHistoricRuleMapper datasetHistoricRuleMapper;

  @Mock
  private DatasetMetabaseController datasetMetabaseController;

  @Mock
  private DatasetSchemaController datasetSchemaController;

  @Mock
  private DatasetRepository datasetRepository;

  @Mock
  private UserManagementControllerZull userManagementControllerZuul;

  @Mock
  private S3Helper s3Helper;

  @Mock
  private S3Service s3Service;

  @Mock
  private SqlRulesService sqlRulesService;

  /** The rules service impl. */
  @InjectMocks
  private RulesServiceImpl rulesServiceImpl;

  private SecurityContext securityContext;

  private Authentication authentication;
  private DataFlowVO dataflow;
  
  /**
   * The QC export dataset id used by the downloadQCCSV tests.
   */
  private static final Long QC_DATASET_ID = 1L;
  
  /**
   * A legitimate QC export file of dataset 1.
   */
  private static final String QC_OWN_FILE = "dataset-1-QCS-2026-12-08_10.00.00.csv";
  
  /**
   * Whether the tests run on Windows (case-insensitive file system, junctions).
   */
  private static final boolean WINDOWS =
          System.getProperty("os.name").toLowerCase().startsWith("windows");
  
  /**
   * The temporary folder holding the QC export tree of the downloadQCCSV tests. Fully qualified
   * because this class already imports the domain type org.eea...schemas.rule.Rule.
   */
  @org.junit.Rule
  public TemporaryFolder tmp = new TemporaryFolder();
  
  /**
   * The QC export root (validationExportPathFile).
   */
  private File qcExportRoot;
  
  /**
   * The QC export folder of dataset 1.
   */
  private File qcOwnFolder;
  
  /**
   * A file outside the QC export root.
   */
  private File qcOutsideSecret;

  @Before
  public void initMocks() {
    authentication = Mockito.mock(Authentication.class);
    securityContext = Mockito.mock(SecurityContext.class);
    securityContext.setAuthentication(authentication);
    SecurityContextHolder.setContext(securityContext);
    MockitoAnnotations.openMocks(this);
    dataflow = new DataFlowVO();
    dataflow.setBigData(false);
    Mockito.when(dataflowControllerZuul.getMetabaseById(Mockito.anyLong())).thenReturn(dataflow);
  }


  /**
   * Execute test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", Boolean.TRUE);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence(null);
    rule1.setType(EntityTypeEnum.FIELD);
    rule1.setReferenceId(new ObjectId());
    rule1.setVerified(Boolean.TRUE);
    rule1.setEnabled(Boolean.FALSE);
    rules.add(rule1);
    ruleSchema.setRules(rules);

    Document fieldSchema = new Document();
    fieldSchema.put("typeData", DataType.NUMBER_INTEGER);

    List<Rule> rulesSQL = new ArrayList<>();

    EEAEventVO eeaEventVO = new EEAEventVO();
    eeaEventVO.setEventType(EventType.VALIDATE_MANUAL_QC_COMMAND);
    eeaEventVO.setData(data);

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());
  }

  /**
   * Execute record test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeRecordTest() throws EEAException {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", Boolean.TRUE);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence(null);
    rule1.setType(EntityTypeEnum.RECORD);
    rule1.setReferenceId(new ObjectId());
    rule1.setVerified(Boolean.TRUE);
    rule1.setEnabled(Boolean.FALSE);
    rule1.setWhenCondition("when");
    rules.add(rule1);
    ruleSchema.setRules(rules);

    Document recordSchema = new Document();
    Document fieldSchema = new Document();
    fieldSchema.put("_id", "5cf0e9b3b793310e9ceca190");
    fieldSchema.put("typeData", DataType.NUMBER_INTEGER);
    List<Document> fieldSchemas = new ArrayList<>();
    fieldSchemas.add(fieldSchema);
    recordSchema.put("fieldSchemas", fieldSchemas);

    List<Rule> rulesSQL = new ArrayList<>();

    EEAEventVO eeaEventVO = new EEAEventVO();
    eeaEventVO.setEventType(EventType.VALIDATE_MANUAL_QC_COMMAND);
    eeaEventVO.setData(data);

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());
  }

  /**
   * Execute default dataset test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeDefaultDatasetTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", Boolean.TRUE);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence(null);
    rule1.setType(EntityTypeEnum.DATASET);
    rule1.setReferenceId(new ObjectId());
    rule1.setVerified(Boolean.TRUE);
    rule1.setEnabled(Boolean.FALSE);
    rule1.setWhenCondition("when");
    rules.add(rule1);
    ruleSchema.setRules(rules);

    Document recordSchema = new Document();
    Document fieldSchema = new Document();
    fieldSchema.put("_id", "5cf0e9b3b793310e9ceca190");
    fieldSchema.put("typeData", DataType.NUMBER_INTEGER);
    List<Document> fieldSchemas = new ArrayList<>();
    fieldSchemas.add(fieldSchema);
    recordSchema.put("fieldSchemas", fieldSchemas);

    List<Rule> rulesSQL = new ArrayList<>();

    EEAEventVO eeaEventVO = new EEAEventVO();
    eeaEventVO.setEventType(EventType.VALIDATE_MANUAL_QC_COMMAND);
    eeaEventVO.setData(data);

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());
  }

  /**
   * Execute table test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeTableTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", Boolean.TRUE);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence(null);
    rule1.setType(EntityTypeEnum.TABLE);
    rule1.setReferenceId(new ObjectId());
    rule1.setVerified(Boolean.TRUE);
    rule1.setEnabled(Boolean.FALSE);
    rule1.setWhenCondition("when");
    rule1.setThenCondition(Arrays.asList("when", "woah"));
    rule1.setRuleId(new ObjectId());
    rules.add(rule1);
    ruleSchema.setRules(rules);

    Document recordSchema = new Document();
    Document fieldSchema = new Document();
    fieldSchema.put("_id", "5cf0e9b3b793310e9ceca190");
    fieldSchema.put("typeData", DataType.NUMBER_INTEGER);
    List<Document> fieldSchemas = new ArrayList<>();
    fieldSchemas.add(fieldSchema);
    recordSchema.put("fieldSchemas", fieldSchemas);

    List<Rule> rulesSQL = new ArrayList<>();

    EEAEventVO eeaEventVO = new EEAEventVO();
    eeaEventVO.setEventType(EventType.VALIDATE_MANUAL_QC_COMMAND);
    eeaEventVO.setData(data);

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());
  }

  /**
   * Execute SQL test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeSQLTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", false);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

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

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    Mockito.when(datasetSchemaController.findDataSchemaByDatasetId(Mockito.any()))
            .thenReturn(schemaVO);
    Mockito.when(datasetRepository.getTableId(Mockito.any(), Mockito.any())).thenReturn(1L);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString()))
            .thenReturn(Mockito.anyString());

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());  }

  @Test
  public void validateAllRulesSQLWithDremioSourceIsNotVerifiedTest() throws EEAException {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    String sql = "SELECT * FROM \"rn3-dataset\".\"rn3-dataset\".\"df-0000002\".\"current\".\"t1\"";
    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    Rule rule = new Rule();
    rule.setAutomatic(Boolean.FALSE);
    rule.setSqlSentence(sql);
    rule.setType(EntityTypeEnum.TABLE);
    rule.setReferenceId(new ObjectId());
    rule.setVerified(Boolean.FALSE);
    rule.setEnabled(Boolean.FALSE);
    rule.setRuleId(new ObjectId());
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<>(Arrays.asList(rule)));

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong())).thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong())).thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(Arrays.asList(rule));
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString()))
        .thenAnswer(inv -> inv.getArgument(1));
    Mockito.when(sqlRulesService.referencesDremioSource(sql)).thenReturn(true);

    rulesServiceImpl.validateAllRules(1L, false, "user");

    assertFalse(rule.getVerified());
    Mockito.verifyNoInteractions(datasetRepository);
  }

  /**
   * Execute SQL field test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateAllRulesSQLFieldTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", false);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence("sentence");
    rule1.setType(EntityTypeEnum.FIELD);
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

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    Mockito.when(datasetSchemaController.findDataSchemaByDatasetId(Mockito.any()))
            .thenReturn(schemaVO);
    Mockito.when(datasetRepository.getTableId(Mockito.any(), Mockito.any())).thenReturn(1L);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString()))
                    .thenReturn(Mockito.anyString());

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());
  }

  /**
   * Execute SQL record test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeSQLRecordTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", false);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence("sentence");
    rule1.setType(EntityTypeEnum.RECORD);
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

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    Mockito.when(datasetSchemaController.findDataSchemaByDatasetId(Mockito.any()))
            .thenReturn(schemaVO);
    Mockito.when(datasetRepository.getTableId(Mockito.any(), Mockito.any())).thenReturn(1L);
    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(Mockito.anyLong(), Mockito.anyString()))
            .thenReturn(Mockito.anyString());

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());  }

  /**
   * Execute SQL query error test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void allQcRuleValidation_executeSQLQueryErrorTest() throws EEAException {

    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");

    Map<String, Object> data = new HashMap<>();
    data.put("dataset_id", "1");
    data.put("user", "user");
    data.put("checkNoSQL", false);

    String schema = new ObjectId().toString();
    DataSetMetabaseVO dsMetabaseVO = new DataSetMetabaseVO();
    dsMetabaseVO.setDataflowId(1L);

    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule1 = new Rule();
    rule1.setAutomatic(Boolean.FALSE);
    rule1.setSqlSentence("delete");
    rule1.setType(EntityTypeEnum.RECORD);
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

    Mockito.when(datasetMetabaseController.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(schema);
    Mockito.when(datasetMetabaseController.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dsMetabaseVO);
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(ruleSchema);
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(rulesSQL);

    Mockito.when(sqlCountryCompanyOrganizationCodeUtils.replaceCodesIfNeeded(
                    Mockito.anyLong(),
                    Mockito.anyString()))
            .thenReturn("mocked-sql");

    Mockito.when(datasetSchemaController.findDataSchemaByDatasetId(Mockito.anyLong()))
            .thenReturn(schemaVO);

    rulesServiceImpl.validateAllRules(1L, false, "user");
    Mockito.verify(kafkaSenderUtils, Mockito.times(1)).releaseNotificableKafkaEvent(Mockito.any(),
            Mockito.any(), Mockito.any());
  }


  /**
   * Delete rule by id.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void deleteRuleByIdTest() throws EEAException {
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn("5e44110d6a9e3a270ce13fac");
    Mockito.when(rulesRepository.deleteRuleById(Mockito.any(), Mockito.any())).thenReturn(true);
    rulesServiceImpl.deleteRuleById(1L, "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteRuleById(Mockito.any(), Mockito.any());
  }

  /**
   * Delete rule by id exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void deleteRuleByIdExceptionTest() throws EEAException {
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(null);
    try {
      rulesServiceImpl.deleteRuleById(1L, "5e44110d6a9e3a270ce13fac");
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getMessage());
      throw e;
    }
  }

  /**
   * Delete rule by id dataset test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void deleteRuleByIdDatasetTest() throws EEAException {
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId());
    integritySchema.setReferencedDatasetSchemaId(new ObjectId());
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setIntegrityConstraintId(new ObjectId());
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn("5e44110d6a9e3a270ce13fac");
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(rule);
    Mockito.when(integritySchemaRepository.findById(Mockito.any()))
            .thenReturn(Optional.of(integritySchema));

    Mockito.when(rulesRepository.deleteRuleById(Mockito.any(), Mockito.any())).thenReturn(true);
    rulesServiceImpl.deleteRuleById(1L, "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteRuleById(Mockito.any(), Mockito.any());
  }

  /**
   * Delete rule by reference id.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void deleteRuleByReferenceId() throws EEAException {
    rulesServiceImpl.deleteRuleByReferenceId("5e44110d6a9e3a270ce13fac",
            "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteRuleByReferenceId(Mockito.any(), Mockito.any());
  }


  /**
   * Delete rule by reference field schema PK id.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void deleteRuleByReferenceFieldSchemaPKId() throws EEAException {
    rulesServiceImpl.deleteRuleByReferenceFieldSchemaPKId("5e44110d6a9e3a270ce13fac",
            "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteRuleByReferenceFieldSchemaPKId(Mockito.any(),
            Mockito.any());
  }

  /**
   * Gets the rules schema by dataset id not found test.
   *
   * @return the rules schema by dataset id not found test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getRulesSchemaByDatasetIdNotFoundTest() throws EEAException {
    when(rulesRepository.getRulesWithActiveCriteria(Mockito.any(), Mockito.anyBoolean()))
            .thenReturn(null);
    assertNull(rulesServiceImpl.getRulesSchemaByDatasetId("5e44110d6a9e3a270ce13fac"));
  }

  /**
   * Gets the rules schema by dataset id success test.
   *
   * @return the rules schema by dataset id success test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getRulesSchemaByDatasetIdSuccessTest() throws EEAException {
    List<IntegritySchema> integrities = new ArrayList<>();
    List<Rule> rules = new ArrayList<>();
    List<RuleVO> rulesVO = new ArrayList<>();
    List<IntegrityVO> listIntegrityVO = new ArrayList<>();
    ObjectId id = new ObjectId();
    Rule rule = new Rule();
    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId(id.toString());
    rulesVO.add(ruleVO);
    rule.setRuleId(id);
    rule.setIntegrityConstraintId(id);
    rules.add(rule);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(rules);
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId(id.toString());
    integrities.add(new IntegritySchema());
    listIntegrityVO.add(integrityVO);
    RulesSchemaVO ruleSchemaVO = new RulesSchemaVO();
    ruleSchemaVO.setRules(rulesVO);

    when(rulesRepository.getRulesWithActiveCriteria(Mockito.any(), Mockito.anyBoolean()))
            .thenReturn(ruleSchema);
    when(rulesSchemaMapper.entityToClass(Mockito.any())).thenReturn(ruleSchemaVO);
    assertEquals(ruleSchemaVO,
            rulesServiceImpl.getRulesSchemaByDatasetId("5e44110d6a9e3a270ce13fac"));
  }

  /**
   * Gets the active rules schema by dataset id not found test.
   *
   * @return the active rules schema by dataset id not found test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getActiveRulesSchemaByDatasetIdNotFoundTest() throws EEAException {
    when(rulesRepository.getRulesWithActiveCriteria(Mockito.any(), Mockito.anyBoolean()))
            .thenReturn(null);
    assertNull(rulesServiceImpl.getActiveRulesSchemaByDatasetId("5e44110d6a9e3a270ce13fac"));
  }

  /**
   * Gets the active rules schema by dataset id success test.
   *
   * @return the active rules schema by dataset id success test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getActiveRulesSchemaByDatasetIdSuccessTest() throws EEAException {
    List<IntegritySchema> integrities = new ArrayList<>();
    List<Rule> rules = new ArrayList<>();
    List<RuleVO> rulesVO = new ArrayList<>();
    List<IntegrityVO> listIntegrityVO = new ArrayList<>();
    ObjectId id = new ObjectId();
    Rule rule = new Rule();
    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId(id.toString());
    rulesVO.add(ruleVO);
    rule.setRuleId(id);
    rule.setIntegrityConstraintId(id);
    rules.add(rule);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(rules);
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId(id.toString());
    integrities.add(new IntegritySchema());
    listIntegrityVO.add(integrityVO);
    RulesSchemaVO ruleSchemaVO = new RulesSchemaVO();
    ruleSchemaVO.setRules(rulesVO);
    when(rulesRepository.getRulesWithActiveCriteria(Mockito.any(), Mockito.anyBoolean()))
            .thenReturn(ruleSchema);
    when(rulesSchemaMapper.entityToClass(Mockito.any())).thenReturn(ruleSchemaVO);
    when(integrityMapper.entityToClass(Mockito.any())).thenReturn(integrityVO);
    assertEquals(ruleSchemaVO,
            rulesServiceImpl.getActiveRulesSchemaByDatasetId("5e44110d6a9e3a270ce13fac"));
  }

  /**
   * Creates the automatic rules required test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesPointRequiredTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.POINT, EntityTypeEnum.FIELD, 1L, Boolean.TRUE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());

  }

  /**
   * Creates the automatic rules required test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesRequiredTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.TEXT, EntityTypeEnum.FIELD, 1L, Boolean.TRUE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());

  }


  /**
   * Creates the automatic rules boolean test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesBooleanTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.BOOLEAN, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());

  }


  /**
   * Creates the automatic rules PK test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesPKTest() throws EEAException {
    DataSetSchema datasetSchema = new DataSetSchema();
    List<TableSchema> tableSchemaList = new ArrayList<>();
    TableSchema tableSchema = new TableSchema();
    RecordSchema recordSchema = new RecordSchema();
    FieldSchema fieldSchema = new FieldSchema();
    List<FieldSchema> fieldSchemaList = new ArrayList<>();
    fieldSchema.setIdFieldSchema(new ObjectId("5e44110d6a9e3a270ce13fac"));
    fieldSchemaList.add(fieldSchema);
    recordSchema.setFieldSchema(fieldSchemaList);
    tableSchema.setRecordSchema(recordSchema);
    tableSchema.setIdTableSchema(new ObjectId());
    tableSchemaList.add(tableSchema);
    datasetSchema.setTableSchemas(tableSchemaList);
    datasetSchema.setIdDataSetSchema(new ObjectId());
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());
    Mockito.when(schemasRepository.findByIdDataSetSchema(Mockito.any())).thenReturn(datasetSchema);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.LINK, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());

  }


  /**
   * Creates the automatic rules codelist test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesCodelistTest() throws EEAException {
    Document doc = new Document();
    doc.put("codelistItems", new ArrayList<>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.CODELIST, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());

  }

  /**
   * Creates the automatic rules codelist test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesMultiCodelistTest() throws EEAException {
    Document doc = new Document();
    doc.put("codelistItems", new ArrayList<>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.MULTISELECT_CODELIST, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());

  }

  /**
   * Creates the automatic rules date test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesDateTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.DATE, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the automatic rules number decimal test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesNumberDecimalTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.NUMBER_DECIMAL, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the automatic rules URL test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesURLTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.URL, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the automatic rules email test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesEmailTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.EMAIL, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the automatic rules phone test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesPhoneTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.PHONE, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesPositionTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    findServerPath();
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.MULTIPOLYGON, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesPointTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    findServerPath();

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.POINT, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesMultipointTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    List<Rule> rules = new ArrayList<>();
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    findServerPath();
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);


    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.MULTIPOINT, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesLinestringTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    findServerPath();

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.LINESTRING, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesMultilinestringTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    findServerPath();
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.MULTILINESTRING, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesPolygonTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    findServerPath();
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.POLYGON, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test
  public void createAutomaticRulesGeometrycollectionTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Document doc = new Document();
    when(schemasRepository.findFieldSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac"))
            .thenReturn(doc);
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    findServerPath();


    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.GEOMETRYCOLLECTION, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(4)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the automatic rules number integer test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesNumberIntegerTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    List<Rule> rules = new ArrayList<>();
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rules.add(rule);
    ruleSchema.setRules(rules);
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.NUMBER_INTEGER, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the automatic rules text test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void createAutomaticRulesTextTest() throws EEAException {
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(new ArrayList<Rule>());
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);

    RulesSchema rulesSchema = new RulesSchema();
    Mockito.when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(rulesSchema);
    rulesServiceImpl.createAutomaticRules("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.TEXT, EntityTypeEnum.FIELD, 1L, Boolean.FALSE);
    Mockito.verify(rulesSequenceRepository, times(1)).updateSequence(Mockito.any());
  }

  /**
   * Creates the empty rules schema test.
   */
  @Test
  public void createEmptyRulesSchemaTest() {
    rulesServiceImpl.createEmptyRulesSchema("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).save(Mockito.any());
  }

  /**
   * Delete empty rules scehma test.
   */
  @Test
  public void deleteEmptyRulesSchemaTest() {
    when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(new RulesSchema());
    rulesServiceImpl.deleteEmptyRulesSchema("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(rulesRepository, times(1)).deleteByIdDatasetSchema(Mockito.any());
  }

  /**
   * Delete empty rules scehma no schema test.
   */
  @Test
  public void deleteEmptyRulesScehmaNoSchemaTest() {
    when(rulesRepository.findByIdDatasetSchema(Mockito.any())).thenReturn(null);
    rulesServiceImpl.deleteEmptyRulesSchema("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(rulesRepository, times(1)).findByIdDatasetSchema(Mockito.any());
  }

  /**
   * Creates the new rule test.
   *
   * @throws EEAException the EEA exception
   * @throws JsonProcessingException
   */
  @Test
  public void createNewRuleTest() throws EEAException, JsonProcessingException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setThenCondition(Arrays.asList("success", "error"));
    rule.setType(EntityTypeEnum.FIELD);
    UserRepresentationVO userRepresentationVO = new UserRepresentationVO();
    userRepresentationVO.setUsername("userName");
    userRepresentationVO.setFirstName("First Name");
    userRepresentationVO.setLastName("Last Name");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DESIGN);
    Mockito.when(rulesRepository.createNewRule(Mockito.any(), Mockito.any())).thenReturn(true);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    // Mockito.doNothing().when(auditRepository).createAudit(Mockito.any(), Mockito.any(),
    // Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean());
    rulesServiceImpl.createNewRule(1L, new RuleVO());
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the new rule dataset test.
   *
   * @throws EEAException the EEA exception
   * @throws JsonProcessingException
   */
  @Test
  public void createNewRuleDatasetTest() throws EEAException, JsonProcessingException {

    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.TABLE);
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId("5e44110d6a9e3a270ce13fac");
    ruleVO.setIntegrityVO(integrityVO);
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId());
    integritySchema.setReferencedDatasetSchemaId(new ObjectId());
    Rule rule = new Rule();
    rule.setType(EntityTypeEnum.TABLE);
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setThenCondition(Arrays.asList("success", "error"));
    rule.setIntegrityConstraintId(new ObjectId());
    rule.setRuleId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setReferenceId(new ObjectId());
    rule.setDescription("");
    rule.setRuleName("");
    rule.setThenCondition(Arrays.asList("success", "error"));
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DESIGN);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    Mockito.when(integrityMapper.classToEntity(Mockito.any())).thenReturn(integritySchema);
    Mockito.when(rulesRepository.createNewRule(Mockito.any(), Mockito.any())).thenReturn(true);
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    UserRepresentationVO userRepresentationVO = new UserRepresentationVO();
    userRepresentationVO.setUsername("userName");
    userRepresentationVO.setFirstName("First Name");
    userRepresentationVO.setLastName("Last Name");
    rulesServiceImpl.createNewRule(1L, ruleVO);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the new rule dataset id exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleDatasetIdExceptionTest() throws EEAException {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(null);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule repository exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleRepositoryExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setType(EntityTypeEnum.FIELD);
    rule.setThenCondition(Arrays.asList("success", "error"));
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(rulesRepository.createNewRule(Mockito.any(), Mockito.any())).thenReturn(false);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    RuleVO ruleVO = new RuleVO();
    ruleVO.setWhenCondition(new RuleExpressionDTO());
    try {
      rulesServiceImpl.createNewRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ERROR_CREATING_RULE, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule short code null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleShortCodeNullExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setThenCondition(Arrays.asList("success", "error"));

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.SHORT_CODE_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule entity type null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleEntityTypeNullExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setThenCondition(Arrays.asList("success", "error"));

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ENTITY_TYPE_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule then condition size exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleThenConditionSizeExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setThenCondition(Arrays.asList("success"));

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.THEN_CONDITION_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule then condition null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleThenConditionNullExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.THEN_CONDITION_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule when condition null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleWhenConditionNullExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setDescription("description");
    rule.setRuleName("ruleName");

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.WHEN_CONDITION_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule rule name null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleRuleNameNullExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());
    rule.setDescription("description");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);

    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.RULE_NAME_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule description null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleDescriptionNullExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setReferenceId(new ObjectId());

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.DESCRIPTION_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the new rule reference id null exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createNewRuleReferenceIdNullExceptionTest() throws EEAException {

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(new Rule());
    try {
      rulesServiceImpl.createNewRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.REFERENCE_ID_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Delete rule required test.
   */
  @Test
  public void deleteRuleRequiredTest() {
    rulesServiceImpl.deleteRuleRequired("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            DataType.TEXT);
    Mockito.verify(rulesRepository, times(1)).deleteRuleRequired(Mockito.any(), Mockito.any());
  }

  /**
   * Exists rule required test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void existsRuleRequiredTest() throws EEAException {
    rulesServiceImpl.existsRuleRequired("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).existsRuleRequired(Mockito.any(), Mockito.any());
  }

  /**
   * Update rule test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void updateRuleTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.DATASET);
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);
    ruleVO.setWhenCondition(null);
    ruleVO.setIntegrityVO(null);
    Rule rule = new Rule();
    rule.setRuleId(new ObjectId());
    rule.setReferenceId(new ObjectId());
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition");
    rule.setThenCondition(Arrays.asList("success", "error"));
    rule.setType(EntityTypeEnum.FIELD);
    UserRepresentationVO userRepresentationVO = new UserRepresentationVO();
    userRepresentationVO.setUsername("userName");
    userRepresentationVO.setFirstName("First Name");
    userRepresentationVO.setLastName("Last Name");
    Audit audit = new Audit();
    audit.setIdAudit(new ObjectId());
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DRAFT);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(rule);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    Mockito.when(rulesRepository.updateRule(Mockito.any(), Mockito.any())).thenReturn(true);
    Mockito.when(auditRepository.getAuditByRuleId(Mockito.any())).thenReturn(audit);
    Mockito.when(userManagementControllerZuul.getUserByUserId()).thenReturn(userRepresentationVO);
    rulesServiceImpl.updateRule(1L, ruleVO);
    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Update rule dataset test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void updateRuleDatasetTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.TABLE);
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId("5e44110d6a9e3a270ce13fac");
    ruleVO.setWhenCondition(null);
    ruleVO.setIntegrityVO(integrityVO);
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId());
    integritySchema.setReferencedDatasetSchemaId(new ObjectId());
    Rule rule = new Rule();
    rule.setShortCode("ft01");
    rule.setType(EntityTypeEnum.TABLE);
    rule.setIntegrityConstraintId(new ObjectId());
    rule.setRuleId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setReferenceId(new ObjectId());
    rule.setDescription("");
    rule.setRuleName("");
    rule.setThenCondition(Arrays.asList("success", "error"));
    UserRepresentationVO userRepresentationVO = new UserRepresentationVO();
    userRepresentationVO.setUsername("userName");
    userRepresentationVO.setFirstName("First Name");
    userRepresentationVO.setLastName("Last Name");
    Audit audit = new Audit();
    audit.setIdAudit(new ObjectId());
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("name");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DRAFT);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(rule);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    Mockito.when(integrityMapper.classToEntity(Mockito.any())).thenReturn(integritySchema);
    Mockito.when(rulesRepository.updateRule(Mockito.any(), Mockito.any())).thenReturn(true);
    // Mockito.when(auditRepository.getAuditByRuleId(Mockito.any())).thenReturn(audit);
    Mockito.when(userManagementControllerZuul.getUserByUserId()).thenReturn(userRepresentationVO);
    rulesServiceImpl.updateRule(1L, ruleVO);
    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Update rule exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateRuleRuleIdExceptionTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(new Rule());
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(new Rule());
    dataflow.setStatus(TypeStatusEnum.DESIGN);

    try {
      rulesServiceImpl.updateRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.RULE_ID_REQUIRED, e.getMessage());
      throw e;
    }
  }

  /**
   * Update rule table test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateRuleTableTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.TABLE);
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    try {
      rulesServiceImpl.updateRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ERROR_CREATING_RULE_TABLE, e.getMessage());
      throw e;
    }
  }

  /**
   * Update rule field record test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateRuleFieldRecordTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.FIELD);
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    try {
      rulesServiceImpl.updateRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ERROR_CREATING_RULE_FIELD_RECORD, e.getMessage());
      throw e;
    }
  }

  /**
   * Update rule exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateRuleExceptionTest() throws EEAException {

    Rule rule = new Rule();
    rule.setRuleId(new ObjectId());
    rule.setReferenceId(new ObjectId());
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("testWhenCondition");
    rule.setThenCondition(Arrays.asList("success", "error"));
    rule.setType(EntityTypeEnum.FIELD);

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);

    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(rule);
    Mockito.when(ruleMapper.classToEntity(Mockito.any())).thenReturn(rule);
    Mockito.when(rulesRepository.updateRule(Mockito.any(), Mockito.any())).thenReturn(false);
    RuleVO ruleVO = new RuleVO();
    ruleVO.setWhenCondition(new RuleExpressionDTO());
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);
    ruleVO.setRuleName("ruleName");
    ruleVO.setDescription("description");
    ruleVO.setShortCode("shortCode");
    ruleVO.setThenCondition(Arrays.asList("ERROR", "error message"));
    dataflow.setStatus(TypeStatusEnum.DESIGN);

    try {
      rulesServiceImpl.updateRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ERROR_UPDATING_RULE, e.getMessage());
      throw e;
    }
  }

  /**
   * Update rule dataset id exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateRuleDatasetIdExceptionTest() throws EEAException {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(null);
    try {
      rulesServiceImpl.updateRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getMessage());
      throw e;
    }
  }


  /**
   * Udate automatic rule all properties updated test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void udateAutomaticRuleAllPropertiesUpdatedTest() throws EEAException {

    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);
    ruleVO.setRuleName("ruleName");
    ruleVO.setDescription("description");
    ruleVO.setShortCode("shortCode");
    ruleVO.setThenCondition(Arrays.asList("ERROR", "error message"));

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DESIGN);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(new Rule());
    Mockito.when(rulesRepository.updateRule(Mockito.any(), Mockito.any())).thenReturn(true);

    rulesServiceImpl.updateAutomaticRule(1L, ruleVO);
    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Udate automatic rule only enabled property updated test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void udateAutomaticRuleOnlyEnabledPropertyUpdatedTest() throws EEAException {

    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DESIGN);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(new Rule());
    Mockito.when(rulesRepository.updateRule(Mockito.any(), Mockito.any())).thenReturn(true);

    rulesServiceImpl.updateAutomaticRule(1L, ruleVO);
    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Udate automatic rule empty then condition array test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void updateAutomaticRuleEmptyThenConditionArrayTest() throws EEAException {

    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");
    ruleVO.setEnabled(true);
    ruleVO.setThenCondition(new ArrayList<String>());

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    dataflow.setStatus(TypeStatusEnum.DESIGN);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(new Rule());
    Mockito.when(rulesRepository.updateRule(Mockito.any(), Mockito.any())).thenReturn(true);

    rulesServiceImpl.updateAutomaticRule(1L, ruleVO);
    Mockito.verify(rulesRepository, times(1)).updateRule(Mockito.any(), Mockito.any());
  }

  /**
   * Update automatic rule invalid dataset id exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateAutomaticRuleInvalidDatasetIdExceptionTest() throws EEAException {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(null);
    try {
      rulesServiceImpl.updateAutomaticRule(1L, new RuleVO());
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getMessage());
      throw e;
    }
  }

  /**
   * Update automatic rule invalid rule id exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void updateAutomaticRuleInvalidRuleIdExceptionTest() throws EEAException {

    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId("notObjectIdComplaining");

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    try {
      rulesServiceImpl.updateAutomaticRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.RULEID_INCORRECT, e.getMessage());
      throw e;
    }
  }

  /**
   * Udate automatic rule rule not found exception test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void udateAutomaticRuleRuleNotFoundExceptionTest() throws EEAException {

    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId("5e44110d6a9e3a270ce13fac");

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(null);

    try {
      rulesServiceImpl.updateAutomaticRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(String.format(EEAErrorMessage.RULE_NOT_FOUND, "5e44110d6a9e3a270ce13fac",
              "5e44110d6a9e3a270ce13fac"), e.getMessage());
      throw e;
    }
  }

  /**
   * Delete unique constraint test.
   */
  @Test
  public void deleteUniqueConstraintTest() {
    rulesServiceImpl.deleteUniqueConstraint("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteByUniqueConstraintId(Mockito.any(),
            Mockito.any());
  }

  /**
   * Creates the unique constraint test.
   */
  @Test
  public void createUniqueConstraintTest() {
    when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    UniqueConstraintSchema unique = new UniqueConstraintSchema();
    unique.setFieldSchemaIds(new ArrayList<>());
    when(uniqueRepository.findById(Mockito.any())).thenReturn(Optional.of(unique));
    DataSetSchema datasetSchema = new DataSetSchema();
    List<TableSchema> tableSchemaList = new ArrayList<>();
    TableSchema tableSchema = new TableSchema();
    RecordSchema recordSchema = new RecordSchema();
    FieldSchema fieldSchema = new FieldSchema();
    List<FieldSchema> fieldSchemaList = new ArrayList<>();
    fieldSchema.setIdFieldSchema(new ObjectId("5e44110d6a9e3a270ce13fac"));
    fieldSchemaList.add(fieldSchema);
    recordSchema.setFieldSchema(fieldSchemaList);
    tableSchema.setRecordSchema(recordSchema);
    tableSchema.setIdTableSchema(new ObjectId());
    tableSchemaList.add(tableSchema);
    datasetSchema.setTableSchemas(tableSchemaList);
    datasetSchema.setIdDataSetSchema(new ObjectId());
    when(schemasRepository.findByIdDataSetSchema(Mockito.any())).thenReturn(datasetSchema);
    rulesServiceImpl.createUniqueConstraint("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  /**
   * Creates the rule table test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createRuleTableTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.TABLE);
    ruleVO.setRuleName("name");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    try {
      rulesServiceImpl.createNewRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ERROR_CREATING_RULE_TABLE, e.getMessage());
      throw e;
    }
  }

  /**
   * Creates the rule field record test.
   *
   * @throws EEAException the EEA exception
   */
  @Test(expected = EEAException.class)
  public void createRuleFieldRecordTest() throws EEAException {
    RuleVO ruleVO = new RuleVO();
    ruleVO.setType(EntityTypeEnum.FIELD);
    ruleVO.setRuleName("name");
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);
    try {
      rulesServiceImpl.createNewRule(1L, ruleVO);
    } catch (EEAException e) {
      Assert.assertEquals(EEAErrorMessage.ERROR_CREATING_RULE_FIELD_RECORD, e.getMessage());
      throw e;
    }
  }

  /**
   * Delete rule high level like like test.
   */
  @Test
  public void deleteRuleHighLevelLikeLikeTest() {
    when(rulesRepository.deleteRuleHighLevelLike(new ObjectId("5e44110d6a9e3a270ce13fac"),
            "5e44110d6a9e3a270ce13fac")).thenReturn(true);
    rulesServiceImpl.deleteRuleHighLevelLike("5e44110d6a9e3a270ce13fac",
            "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteRuleHighLevelLike(
            new ObjectId("5e44110d6a9e3a270ce13fac"), "5e44110d6a9e3a270ce13fac");
  }

  /**
   * Delete rule high level like non delete test.
   */
  @Test
  public void deleteRuleHighLevelLikeNonDeleteTest() {
    when(rulesRepository.deleteRuleHighLevelLike(new ObjectId("5e44110d6a9e3a270ce13fac"),
            "5e44110d6a9e3a270ce13fac")).thenReturn(false);
    rulesServiceImpl.deleteRuleHighLevelLike("5e44110d6a9e3a270ce13fac",
            "5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1)).deleteRuleHighLevelLike(
            new ObjectId("5e44110d6a9e3a270ce13fac"), "5e44110d6a9e3a270ce13fac");
  }

  /**
   * Delete dataset rule and integrity by field schema id test.
   */
  @Test
  public void deleteDatasetRuleAndIntegrityByFieldSchemaIdTest() {
    List<IntegritySchema> integritySchemaList = new ArrayList<>();
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId());
    integritySchema.setReferencedDatasetSchemaId(new ObjectId());
    integritySchemaList.add(integritySchema);
    when(integritySchemaRepository.findByOriginOrReferenceFields(Mockito.any()))
            .thenReturn(integritySchemaList);
    rulesServiceImpl.deleteDatasetRuleAndIntegrityByFieldSchemaId("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(integritySchemaRepository, times(1))
            .findByOriginOrReferenceFields(Mockito.any());
  }

  /**
   * Delete dataset rule and integrity by dataset schema id.
   */
  @Test
  public void deleteDatasetRuleAndIntegrityByDatasetSchemaIdEmptyTest() {
    when(integritySchemaRepository.findByOriginOrReferenceFields(Mockito.any())).thenReturn(null);
    rulesServiceImpl.deleteDatasetRuleAndIntegrityByFieldSchemaId("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(integritySchemaRepository, times(1))
            .findByOriginOrReferenceFields(Mockito.any());
  }

  /**
   * Delete dataset rule and integrity by dataset schema id test.
   */
  @Test
  public void deleteDatasetRuleAndIntegrityByDatasetSchemaIdTest() {
    List<IntegritySchema> integritySchemaList = new ArrayList<>();
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId());
    integritySchema.setReferencedDatasetSchemaId(new ObjectId());
    integritySchemaList.add(integritySchema);
    when(integritySchemaRepository.findByOriginOrReferenceDatasetSchemaId(Mockito.any()))
            .thenReturn(integritySchemaList);
    rulesServiceImpl.deleteDatasetRuleAndIntegrityByDatasetSchemaId("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(integritySchemaRepository, times(1))
            .findByOriginOrReferenceDatasetSchemaId(Mockito.any());
  }

  /**
   * Delete dataset rule and integrity by field schema id empty test.
   */
  @Test
  public void deleteDatasetRuleAndIntegrityByFieldSchemaIdEmptyTest() {
    when(integritySchemaRepository.findByOriginOrReferenceDatasetSchemaId(Mockito.any()))
            .thenReturn(null);
    rulesServiceImpl.deleteDatasetRuleAndIntegrityByDatasetSchemaId("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(integritySchemaRepository, times(1))
            .findByOriginOrReferenceDatasetSchemaId(Mockito.any());

  }

  /**
   * Gets the integrity constraint null test.
   *
   * @return the integrity constraint null test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getIntegrityConstraintNullTest() throws EEAException {
    when(integritySchemaRepository.findById(Mockito.any())).thenReturn(Optional.empty());
    assertNull(rulesServiceImpl.getIntegrityConstraint("5e44110d6a9e3a270ce13fac"));
  }

  /**
   * Gets the integrity constraint test.
   *
   * @return the integrity constraint test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getIntegrityConstraintTest() throws EEAException {
    when(integritySchemaRepository.findById(Mockito.any()))
            .thenReturn(Optional.of(new IntegritySchema()));
    when(integrityMapper.entityToClass(Mockito.any())).thenReturn(new IntegrityVO());
    assertEquals(new IntegrityVO(),
            rulesServiceImpl.getIntegrityConstraint("5e44110d6a9e3a270ce13fac"));
  }

  /**
   * Copy rule test.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void copyRuleTest() throws EEAException {
    CopySchemaVO copy = new CopySchemaVO();
    List<String> listDatasetSchemaIdToCopy = new ArrayList<>();
    Map<String, String> dictionaryOriginTargetObjectId = new HashMap<>();
    listDatasetSchemaIdToCopy.add("5e44110d6a9e3a270ce13fac");
    dictionaryOriginTargetObjectId.put("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac");
    copy.setDictionaryOriginTargetObjectId(dictionaryOriginTargetObjectId);
    copy.setOriginDatasetSchemaIds(listDatasetSchemaIdToCopy);

    List<IntegritySchema> integrities = new ArrayList<>();
    List<Rule> rules = new ArrayList<>();
    List<RuleVO> rulesVO = new ArrayList<>();
    List<IntegrityVO> listIntegrityVO = new ArrayList<>();
    ObjectId id = new ObjectId();
    new RulesSchemaVO();
    Rule rule = new Rule();
    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId(id.toString());
    rulesVO.add(ruleVO);
    rule.setRuleId(id);
    rule.setIntegrityConstraintId(id);
    rule.setType(EntityTypeEnum.TABLE);
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("whenCondition 5e44110d6a9e3a270ce13fac");
    rule.setThenCondition(Arrays.asList("success", "error"));
    rule.setReferenceId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setReferenceFieldSchemaPKId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setUniqueConstraintId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rules.add(rule);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(rules);
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId(id.toString());
    integrities.add(new IntegritySchema());
    listIntegrityVO.add(integrityVO);
    RulesSchemaVO ruleSchemaVO = new RulesSchemaVO();
    ruleSchemaVO.setRules(rulesVO);
    when(rulesRepository.getRulesWithActiveCriteria(Mockito.any(), Mockito.anyBoolean()))
            .thenReturn(ruleSchema);
    Mockito.when(rulesRepository.createNewRule(Mockito.any(), Mockito.any())).thenReturn(true);

    List<IntegritySchema> integritySchemaList = new ArrayList<>();
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    integritySchema.setReferencedDatasetSchemaId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    integritySchema.setOriginFields(Arrays.asList(new ObjectId("5e44110d6a9e3a270ce13fac")));
    integritySchema.setReferencedFields(Arrays.asList(new ObjectId("5e44110d6a9e3a270ce13fac")));
    integritySchemaList.add(integritySchema);
    when(integritySchemaRepository.findByOriginOrReferenceDatasetSchemaId(Mockito.any()))
            .thenReturn(integritySchemaList);
    dataflow.setBigData(true);
    DataSetMetabaseVO vo = new DataSetMetabaseVO();
    vo.setId(3L);
    when(datasetMetabaseController.findDatasetMetabaseById(Mockito.any()))
            .thenReturn(vo);

    rulesServiceImpl.copyRulesSchema(copy);
    Mockito.verify(rulesRepository, times(1)).getRulesWithActiveCriteria(Mockito.any(),
            Mockito.anyBoolean());
  }

  /**
   * Delete not empty rule test.
   */
  @Test
  public void deleteNotEmptyRuleTest() {
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn("5e44110d6a9e3a270ce13fac");
    Mockito.when(rulesRepository.deleteNotEmptyRule(Mockito.any(), Mockito.any())).thenReturn(true);
    rulesServiceImpl.deleteNotEmptyRule("5e44110d6a9e3a270ce13fac", 1L);
    Mockito.verify(rulesRepository, times(1)).deleteNotEmptyRule(Mockito.any(), Mockito.any());
  }

  /**
   * Update sequence test.
   */
  @Test
  public void updateSequenceTest() {
    Mockito.when(rulesSequenceRepository.updateSequence(Mockito.any())).thenReturn(1L);
    Assert.assertEquals(1L,
            rulesServiceImpl.updateSequence("5e44110d6a9e3a270ce13fac").longValue());
  }



  /**
   * Find sql sentences by dataset schema id.
   */
  @Test
  public void findSqlSentencesByDatasetSchemaIdTest() {
    Mockito.when(rulesRepository.findSqlRules(Mockito.any())).thenReturn(new ArrayList<>());
    rulesServiceImpl.findSqlSentencesByDatasetSchemaId("5e44110d6a9e3a270ce13fac");
    Mockito.verify(rulesRepository, times(1))
            .findSqlRules(new ObjectId("5e44110d6a9e3a270ce13fac"));
  }

  @Test
  public void getIntegritySchemasTest() {
    Mockito.when(integritySchemaRepository.findByOriginDatasetSchemaId(Mockito.any()))
            .thenReturn(new ArrayList<>());
    rulesServiceImpl.getIntegritySchemas("5e44110d6a9e3a270ce13fac");
    Mockito.verify(integritySchemaRepository, times(1))
            .findByOriginDatasetSchemaId(new ObjectId("5e44110d6a9e3a270ce13fac"));
  }


  @Test
  public void insertIntegritySchemasTest() {
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId("1");
    integrityVO.setRuleId("5e44110d6a9e3a270ce13fac");
    integrityVO.setOriginDatasetSchemaId("5e44110d6a9e3a270ce13fac");
    integrityVO.setReferencedDatasetSchemaId("5e44110d6a9e3a270ce13fac");
    integrityVO.setIsDoubleReferenced(false);
    integrityVO.setOriginFields(Arrays.asList("5e44110d6a9e3a270ce13fac"));
    integrityVO.setReferencedFields(Arrays.asList("5e44110d6a9e3a270ce13fac"));
    List<IntegrityVO> integritiesVO = new ArrayList<>();
    integritiesVO.add(integrityVO);
    List<IntegritySchema> integrities = new ArrayList<>();
    IntegritySchema integrity = new IntegritySchema();
    integrity.setId(new ObjectId());
    integrity.setOriginDatasetSchemaId(new ObjectId());
    integrity.setReferencedDatasetSchemaId(new ObjectId());
    integrities.add(integrity);
    when(integrityMapper.classListToEntity(Mockito.any())).thenReturn(integrities);

    rulesServiceImpl.insertIntegritySchemas(integritiesVO);
    Mockito.verify(integritySchemaRepository, times(1)).save(Mockito.any());
  }


  @Test
  public void getAllDisabledRulesTest() {
    DesignDatasetVO design = new DesignDatasetVO();
    design.setId(1L);
    design.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    List<DesignDatasetVO> designs = new ArrayList<>();
    designs.add(design);
    Rule rule = new Rule();
    rule.setRuleId(new ObjectId());
    List<Rule> rules = new ArrayList<>();
    rules.add(rule);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(rules);
    Mockito.when(rulesRepository.getAllDisabledRules(Mockito.any())).thenReturn(ruleSchema);
    Assert.assertEquals(Integer.valueOf(1), rulesServiceImpl.getAllDisabledRules(1L, designs));
  }

  @Test
  public void getAllUncheckedRulesTest() {
    DesignDatasetVO design = new DesignDatasetVO();
    design.setId(1L);
    design.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    List<DesignDatasetVO> designs = new ArrayList<>();
    designs.add(design);
    Rule rule = new Rule();
    rule.setRuleId(new ObjectId());
    List<Rule> rules = new ArrayList<>();
    rules.add(rule);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setRules(rules);
    Mockito.when(rulesRepository.getAllUncheckedRules(Mockito.any())).thenReturn(ruleSchema);
    Assert.assertEquals(Integer.valueOf(1), rulesServiceImpl.getAllUncheckedRules(1L, designs));
  }


  @Test
  public void importRuleTest() throws EEAException, IOException {

    List<String> listDatasetSchemaIdToCopy = new ArrayList<>();
    Map<String, String> dictionaryOriginTargetObjectId = new HashMap<>();
    listDatasetSchemaIdToCopy.add("5e44110d6a9e3a270ce13fac");
    dictionaryOriginTargetObjectId.put("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac");


    List<IntegritySchema> integrities = new ArrayList<>();
    List<Rule> rules = new ArrayList<>();
    List<RuleVO> rulesVO = new ArrayList<>();
    List<IntegrityVO> listIntegrityVO = new ArrayList<>();
    ObjectId id = new ObjectId();
    new RulesSchemaVO();
    Rule rule = new Rule();
    RuleVO ruleVO = new RuleVO();
    ruleVO.setRuleId(id.toString());
    rulesVO.add(ruleVO);
    rule.setRuleId(id);
    rule.setIntegrityConstraintId(id);
    rule.setType(EntityTypeEnum.TABLE);
    rule.setShortCode("shortCode");
    rule.setDescription("description");
    rule.setRuleName("ruleName");
    rule.setWhenCondition("isSQLSentence 5e44110d6a9e3a270ce13fac");
    rule.setThenCondition(Arrays.asList("success", "error"));
    rule.setReferenceId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setReferenceFieldSchemaPKId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setUniqueConstraintId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    rule.setSqlSentence("sqlSentence");
    rules.add(rule);
    RulesSchema ruleSchema = new RulesSchema();
    ruleSchema.setIdDatasetSchema(new ObjectId("5e44110d6a9e3a270ce13fac"));
    ruleSchema.setRules(rules);
    IntegrityVO integrityVO = new IntegrityVO();
    integrityVO.setId(id.toString());
    integrityVO.setRuleId(new ObjectId().toString());
    integrityVO.setOriginDatasetSchemaId("5e44110d6a9e3a270ce13fac");
    integrityVO.setReferencedDatasetSchemaId("5e44110d6a9e3a270ce13fac");
    integrityVO.setOriginFields(Arrays.asList("5e44110d6a9e3a270ce13fac"));
    integrityVO.setReferencedFields(Arrays.asList("5e44110d6a9e3a270ce13fac"));
    integrities.add(new IntegritySchema());
    listIntegrityVO.add(integrityVO);
    RulesSchemaVO ruleSchemaVO = new RulesSchemaVO();
    ruleSchemaVO.setRules(rulesVO);

    Mockito.when(rulesRepository.createNewRule(Mockito.any(), Mockito.any())).thenReturn(true);

    List<IntegritySchema> integritySchemaList = new ArrayList<>();
    IntegritySchema integritySchema = new IntegritySchema();
    integritySchema.setRuleId(new ObjectId());
    integritySchema.setOriginDatasetSchemaId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    integritySchema.setReferencedDatasetSchemaId(new ObjectId("5e44110d6a9e3a270ce13fac"));
    integritySchema.setOriginFields(Arrays.asList(new ObjectId("5e44110d6a9e3a270ce13fac")));
    integritySchema.setReferencedFields(Arrays.asList(new ObjectId("5e44110d6a9e3a270ce13fac")));
    integritySchemaList.add(integritySchema);

    Mockito.when(rulesRepository.createNewRule(Mockito.any(), Mockito.any())).thenReturn(true);
    Mockito.when(integrityMapper.classListToEntity(Mockito.any())).thenReturn(integritySchemaList);


    ObjectMapper objectMapperRules = new ObjectMapper();
    InputStream rulesStream =
            new ByteArrayInputStream(objectMapperRules.writeValueAsBytes(ruleSchema));
    List<byte[]> qcRulesList = new ArrayList<>();
    qcRulesList.add(IOUtils.toByteArray(rulesStream));

    dataflow.setBigData(true);
    DataSetMetabaseVO vo = new DataSetMetabaseVO();
    vo.setDataflowId(3L);
    when(datasetMetabaseController.findDatasetMetabaseById(Mockito.any()))
            .thenReturn(vo);
    Mockito.when(dataflowControllerZuul.getMetabaseById(vo.getDataflowId())).thenReturn(dataflow);

    rulesServiceImpl.importRulesSchema(qcRulesList, dictionaryOriginTargetObjectId,
            listIntegrityVO);
    Mockito.verify(rulesRepository, times(1)).createNewRule(Mockito.any(), Mockito.any());
  }

  @Test(expected = EEAException.class)
  public void getRuleHistoricInfoDatasetIncorrectTest() throws EEAException {
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn(null);
    try {
      ObjectId id = new ObjectId();
      rulesServiceImpl.getRuleHistoricInfo(1L, id.toString());
    } catch (EEAException e) {
      assertNotNull(e);
      throw e;
    }
  }

  @Test(expected = EEAException.class)
  public void getRuleHistoricInfoRuleNotFoundTest() throws EEAException {
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn("5e44110d6a9e3a270ce13fac");
    try {
      ObjectId id = new ObjectId();
      rulesServiceImpl.getRuleHistoricInfo(1L, id.toString());
    } catch (EEAException e) {
      assertNotNull(e);
      throw e;
    }
  }

  @Test
  public void getRuleHistoricInfoRuleAuditExistTest() throws EEAException {
    Audit audit = new Audit();
    audit.setDatasetId(1L);
    audit.setIdAudit(new ObjectId());
    List<RuleHistoricInfo> historicExpected = new ArrayList<>();
    RuleHistoricInfo ruleInfo = new RuleHistoricInfo();
    ruleInfo.setExpression(true);
    ruleInfo.setMetadata(false);
    ruleInfo.setRuleBefore("");
    ruleInfo.setRuleId(new ObjectId());
    ruleInfo.setRuleInfoId(new ObjectId());
    ruleInfo.setStatus(false);
    ruleInfo.setTimestamp(new Date());
    ruleInfo.setUser("user");
    historicExpected.add(ruleInfo);
    audit.setHistoric(historicExpected);

    List<RuleHistoricInfoVO> historicVO = new ArrayList<>();
    RuleHistoricInfoVO ruleInfoVO = new RuleHistoricInfoVO();
    ruleInfo.setExpression(true);
    ruleInfo.setMetadata(false);
    ruleInfo.setRuleBefore("");
    ruleInfo.setRuleId(new ObjectId());
    ruleInfo.setRuleInfoId(new ObjectId());
    ruleInfo.setStatus(false);
    ruleInfo.setTimestamp(new Date());
    ruleInfo.setUser("user");
    historicExpected.add(ruleInfo);

    Mockito.when(dataSetMetabaseControllerZuul.findDatasetSchemaIdById(Mockito.anyLong()))
            .thenReturn("5e44110d6a9e3a270ce13fac");
    Mockito.when(rulesRepository.findRule(Mockito.any(), Mockito.any())).thenReturn(new Rule());
    Mockito.when(auditRepository.getAuditByRuleId(Mockito.any())).thenReturn(audit);
    Mockito.when(ruleHistoricInfoMapper.entityListToClass(Mockito.anyList()))
            .thenReturn(historicVO);

    assertEquals(rulesServiceImpl.getRuleHistoricInfo(1L, new ObjectId().toString()), historicVO);
  }

  @Test
  public void getRuleHistoricInfoByDatasetIdTest() {
    List<Audit> audits = new ArrayList<>();
    Audit audit = new Audit();
    audit.setIdAudit(new ObjectId());
    audit.setDatasetId(1L);
    RuleHistoricInfo ruleHistoricInfo = new RuleHistoricInfo();
    ruleHistoricInfo.setExpression(false);
    ruleHistoricInfo.setMetadata(false);
    ruleHistoricInfo.setRuleBefore("");
    ruleHistoricInfo.setRuleId(new ObjectId());
    ruleHistoricInfo.setRuleInfoId(new ObjectId());
    ruleHistoricInfo.setStatus(false);
    ruleHistoricInfo.setTimestamp(new Date());
    ruleHistoricInfo.setUser("email@reportnet.net");
    List<RuleHistoricInfo> historic = new ArrayList<>();
    historic.add(ruleHistoricInfo);
    audit.setHistoric(historic);
    audits.add(audit);
    DatasetHistoricRuleVO datasetHistoricVO = new DatasetHistoricRuleVO();
    datasetHistoricVO.setRuleId("ruleId");
    Mockito.when(auditRepository.getAuditsByDatasetId(Mockito.anyLong())).thenReturn(audits);
    Mockito.when(datasetHistoricRuleMapper.entityToClass(Mockito.any()))
            .thenReturn(datasetHistoricVO);
    assertNotNull(rulesServiceImpl.getRuleHistoricInfoByDatasetId(1L));

  }

  @Test
  public void deleteAutomaticRuleByReferenceIdTest() {
    rulesServiceImpl.deleteAutomaticRuleByReferenceId(new ObjectId().toString(),
            new ObjectId().toString());
    Mockito.verify(rulesRepository, times(1)).deleteAutomaticRuleByReferenceId(Mockito.any(),
            Mockito.any());
  }

  @Test
  public void deleteRuleRequiredDataPointTest() {
    rulesServiceImpl.deleteRuleRequired(new ObjectId().toString(), new ObjectId().toString(),
            DataType.POINT);
    Mockito.verify(rulesRepository, times(1)).deleteRulePointRequired(Mockito.any(), Mockito.any());
  }

  private void findServerPath() {

    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDatasetSchema("5e44110d6a9e3a270ce13fac");
    dataset.setDataflowId(1L);
    dataflow.setBigData(true);
    Mockito.when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.anyLong()))
            .thenReturn(dataset);

    DataSetSchema datasetSchema = new DataSetSchema();
    List<TableSchema> tableSchemaList = new ArrayList<>();
    TableSchema tableSchema = new TableSchema();
    RecordSchema recordSchema = new RecordSchema();
    FieldSchema fieldSchema = new FieldSchema();
    List<FieldSchema> fieldSchemaList = new ArrayList<>();
    fieldSchema.setIdFieldSchema(new ObjectId("5e44110d6a9e3a270ce13fac"));
    fieldSchemaList.add(fieldSchema);
    recordSchema.setFieldSchema(fieldSchemaList);
    tableSchema.setRecordSchema(recordSchema);
    tableSchema.setIdTableSchema(new ObjectId());
    tableSchemaList.add(tableSchema);
    datasetSchema.setTableSchemas(tableSchemaList);
    datasetSchema.setIdDataSetSchema(new ObjectId());
    when(schemasRepository.findByIdDataSetSchema(Mockito.any())).thenReturn(datasetSchema);
    rulesServiceImpl.createUniqueConstraint("5e44110d6a9e3a270ce13fac", "5e44110d6a9e3a270ce13fac",
            "5e44110d6a9e3a270ce13fac");

    Document document = new Document();
    document.put("nameTableSchema", "");
    document.put("_id", "");

    Mockito.when(schemasRepository.findTableSchema(Mockito.any(), Mockito.any()))
            .thenReturn(document);
  }
  
  // ------------------------------------------------------------------------------------------------
  // downloadQCCSV: CWE-22 (Path Traversal). The fileName comes from the request and the controller
  // deletes the returned file, so only regular files really located inside
  // <validationExportPathFile>/dataset-<id>-QCS/ may be returned; everything else is a 404.
  // ------------------------------------------------------------------------------------------------
  
  /**
   * Download QCCSV plain export file test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVPlainExportFileTest() throws IOException {
    prepareQcExportFolders();
    assertQcFileServed(QC_OWN_FILE, new File(qcOwnFolder, QC_OWN_FILE));
  }
  
  /**
   * Download QCCSV dot slash prefix test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVDotSlashPrefixTest() throws IOException {
    prepareQcExportFolders();
    assertQcFileServed("./" + QC_OWN_FILE, new File(qcOwnFolder, QC_OWN_FILE));
  }
  
  /**
   * Download QCCSV non existing subfolder then parent test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVNonExistingSubfolderThenParentTest() throws IOException {
    prepareQcExportFolders();
    assertQcFileServed("sub/../" + QC_OWN_FILE, new File(qcOwnFolder, QC_OWN_FILE));
  }
  
  /**
   * Download QCCSV leave and reenter own folder test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVLeaveAndReenterOwnFolderTest() throws IOException {
    prepareQcExportFolders();
    assertQcFileServed("../dataset-1-QCS/" + QC_OWN_FILE, new File(qcOwnFolder, QC_OWN_FILE));
  }
  
  /**
   * Download QCCSV name containing double dot test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVNameContainingDoubleDotTest() throws IOException {
    prepareQcExportFolders();
    assertQcFileServed("report..v2.csv", new File(qcOwnFolder, "report..v2.csv"));
  }
  
  /**
   * Download QCCSV name starting with double dot test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVNameStartingWithDoubleDotTest() throws IOException {
    prepareQcExportFolders();
    assertQcFileServed("..hidden.csv", new File(qcOwnFolder, "..hidden.csv"));
  }
  
  /**
   * Download QCCSV case insensitive folder test (Windows only).
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVCaseInsensitiveFolderTest() throws IOException {
    Assume.assumeTrue(WINDOWS);
    prepareQcExportFolders();
    assertQcFileServed("..\\DATASET-1-QCS\\" + QC_OWN_FILE, new File(qcOwnFolder, QC_OWN_FILE));
  }
  
  /**
   * Download QCCSV link inside own folder returns real file test. The real path is returned, so
   * the controller deletes the real file and not a path through the link.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVLinkInsideOwnFolderReturnsRealFileTest() throws IOException {
    prepareQcExportFolders();
    File archive = new File(qcOwnFolder, "archive");
    writeQcFile(new File(archive, "old-export.csv"));
    createDirectoryLink(new File(qcOwnFolder, "link-to-archive"), archive);
    assertQcFileServed("link-to-archive/old-export.csv", new File(archive, "old-export.csv"));
  }
  
  /**
   * Download QCCSV export root behind link test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVExportRootBehindLinkTest() throws IOException {
    prepareQcExportFolders();
    File linkedRoot = new File(tmp.getRoot(), "exports-link");
    createDirectoryLink(linkedRoot, qcExportRoot);
    ReflectionTestUtils.setField(rulesServiceImpl, "pathPublicFile",
            linkedRoot.getAbsolutePath() + File.separator);
    assertQcFileServed(QC_OWN_FILE, new File(qcOwnFolder, QC_OWN_FILE));
  }
  
  /**
   * Download QCCSV parent directory traversal test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVParentDirectoryTraversalTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "../CANARY-export-root.txt");
  }
  
  /**
   * Download QCCSV backslash traversal test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVBackslashTraversalTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "..\\CANARY-export-root.txt");
  }
  
  /**
   * Download QCCSV outside export root test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVOutsideExportRootTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "../../outside/secret.txt");
  }
  
  /**
   * Download QCCSV deep traversal back into root test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVDeepTraversalBackIntoRootTest() throws IOException {
    prepareQcExportFolders();
    String deep = String.join("", Collections.nCopies(30, "../"));
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, deep
            + qcExportRoot.getAbsolutePath().replaceFirst("^[A-Za-z]:", "") + "/CANARY-export-root.txt");
  }
  
  /**
   * Download QCCSV other dataset folder test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVOtherDatasetFolderTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "../dataset-2-QCS/dataset-2-QCS-secret.csv");
  }
  
  /**
   * Download QCCSV sibling folder sharing prefix test. A plain String.startsWith check would accept
   * ".../dataset-1-QCS-backup/...".
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVSiblingFolderSharingPrefixTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "../dataset-1-QCS-backup/leaked.csv");
  }
  
  /**
   * Download QCCSV own folder itself test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVOwnFolderItselfTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, ".");
  }
  
  /**
   * Download QCCSV parent folder itself test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVParentFolderItselfTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "..");
  }
  
  /**
   * Download QCCSV traversal after legit name test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVTraversalAfterLegitNameTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, QC_OWN_FILE + "/../../CANARY-export-root.txt");
  }
  
  /**
   * Download QCCSV absolute path test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVAbsolutePathTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, qcOutsideSecret.getAbsolutePath());
  }
  
  /**
   * Download QCCSV root relative path test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVRootRelativePathTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "/etc/passwd");
  }
  
  /**
   * Download QCCSV UNC path test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVUncPathTest() throws IOException {
    prepareQcExportFolders();
    String abs = qcOutsideSecret.getAbsolutePath();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID,
            "\\\\localhost\\" + abs.charAt(0) + "$" + abs.substring(2));
  }
  
  /**
   * Download QCCSV device name test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVDeviceNameTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "NUL");
  }
  
  /**
   * Download QCCSV alternate data stream test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVAlternateDataStreamTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "../CANARY-export-root.txt::$DATA");
  }
  
  /**
   * Download QCCSV null byte test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVNullByteTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "../CANARY-export-root.txt\u0000.csv");
  }
  
  /**
   * Download QCCSV invalid path segment test. On Windows a segment ending in a space makes
   * java.nio throw the unchecked InvalidPathException, which must still end as a 404 (not a 500).
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVInvalidPathSegmentTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, ".. /CANARY-export-root.txt");
  }
  
  /**
   * Download QCCSV invalid character test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVInvalidCharacterTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "a<b.csv");
  }
  
  /**
   * Download QCCSV junction to other dataset test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVJunctionToOtherDatasetTest() throws IOException {
    prepareQcExportFolders();
    createDirectoryLink(new File(qcOwnFolder, "link-to-dataset-2"),
            new File(qcExportRoot, "dataset-2-QCS"));
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "link-to-dataset-2/dataset-2-QCS-secret.csv");
  }
  
  /**
   * Download QCCSV junction outside export root test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVJunctionOutsideExportRootTest() throws IOException {
    prepareQcExportFolders();
    createDirectoryLink(new File(qcOwnFolder, "link-outside"), qcOutsideSecret.getParentFile());
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "link-outside/secret.txt");
  }
  
  /**
   * Download QCCSV file symlink outside test (skipped where file symlinks are not permitted, e.g.
   * Windows without admin rights or Developer Mode).
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVFileSymlinkOutsideTest() throws IOException {
    prepareQcExportFolders();
    File link = new File(qcOwnFolder, "innocent.csv");
    try {
      Files.createSymbolicLink(link.toPath(), qcOutsideSecret.toPath());
    } catch (IOException | UnsupportedOperationException e) {
      Assume.assumeNoException("file symlinks not permitted here", e);
    }
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "innocent.csv");
  }
  
  /**
   * Download QCCSV missing file test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVMissingFileTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, "does-not-exist.csv");
  }
  
  /**
   * Download QCCSV dataset folder not found test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVDatasetFolderNotFoundTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(99L, "../dataset-1-QCS/" + QC_OWN_FILE);
  }
  
  /**
   * Download QCCSV missing export root test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVMissingExportRootTest() throws IOException {
    prepareQcExportFolders();
    ReflectionTestUtils.setField(rulesServiceImpl, "pathPublicFile",
            new File(tmp.getRoot(), "does-not-exist").getAbsolutePath());
    rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, QC_OWN_FILE);
  }
  
  /**
   * Download QCCSV negative dataset id test.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test(expected = ResponseStatusException.class)
  public void downloadQCCSVNegativeDatasetIdTest() throws IOException {
    prepareQcExportFolders();
    rulesServiceImpl.downloadQCCSV(-1L, "../CANARY-export-root.txt");
  }
  
  /**
   * Download QCCSV rejection is always 404 test. Every rejected fileName must end as a 404
   * ResponseStatusException: the controller maps only IOException/ResponseStatusException to 404,
   * anything else becomes an HTTP 500.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadQCCSVRejectionIsAlways404Test() throws IOException {
    prepareQcExportFolders();
    String abs = qcOutsideSecret.getAbsolutePath();
    String[] rejected = {"", "./", "../", "..\\/..\\/outside/secret.txt", "../..\\outside\\secret.txt",
            "....//CANARY-export-root.txt", "..;/CANARY-export-root.txt", ".../CANARY-export-root.txt",
            "..%2fCANARY-export-root.txt", abs.replace('\\', '/'), File.separator + "Windows"
            + File.separator + "win.ini", abs.substring(0, 2) + "CANARY-export-root.txt",
            "\\\\?\\" + abs, "\\\\.\\" + abs, "CON", "COM1.csv", "../NUL",
            "..\\dataset-2-QCS\\dataset-2-QCS-secret.csv:secret", "../CANARY-export-root.txt.",
            "../CANARY-export-root.txt   ", QC_OWN_FILE + "\u0000", QC_OWN_FILE + " /x", "a|b.csv",
            "a?b.csv", "*.csv", "../CANARY\"export.txt", "link/../../x", "\uFF0E\uFF0E\uFF0Fx"};
    for (String fileName : rejected) {
      try {
        File served = rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, fileName);
        fail("Path traversal not blocked: fileName=[" + fileName + "] resolved to " + served);
      } catch (ResponseStatusException e) {
        assertEquals("fileName=[" + fileName + "]", HttpStatus.NOT_FOUND, e.getStatus());
      } catch (RuntimeException | IOException e) {
        fail("fileName=[" + fileName + "] threw " + e + " (would become HTTP 500)");
      }
    }
  }
  
  /**
   * Creates the QC export tree used by the downloadQCCSV tests and points pathPublicFile to it.
   *
   * <pre>
   * tmp/exports/                                   (validationExportPathFile)
   *   CANARY-export-root.txt
   *   dataset-1-QCS/{QC_OWN_FILE, report..v2.csv, ..hidden.csv}
   *   dataset-1-QCS-backup/leaked.csv              (sibling folder sharing the prefix)
   *   dataset-2-QCS/dataset-2-QCS-secret.csv       (another dataset's export)
   * tmp/outside/secret.txt                         (outside the export root)
   * </pre>
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  private void prepareQcExportFolders() throws IOException {
    qcExportRoot = tmp.newFolder("exports");
    qcOwnFolder = new File(qcExportRoot, "dataset-1-QCS");
    writeQcFile(new File(qcOwnFolder, QC_OWN_FILE));
    writeQcFile(new File(qcOwnFolder, "report..v2.csv"));
    writeQcFile(new File(qcOwnFolder, "..hidden.csv"));
    writeQcFile(new File(qcExportRoot, "CANARY-export-root.txt"));
    writeQcFile(new File(qcExportRoot, "dataset-1-QCS-backup/leaked.csv"));
    writeQcFile(new File(qcExportRoot, "dataset-2-QCS/dataset-2-QCS-secret.csv"));
    qcOutsideSecret = new File(tmp.getRoot(), "outside/secret.txt");
    writeQcFile(qcOutsideSecret);
    // production value ends with a separator ("C:\validationExportFiles\")
    ReflectionTestUtils.setField(rulesServiceImpl, "pathPublicFile",
            qcExportRoot.getAbsolutePath() + File.separator);
  }
  
  /**
   * Asserts that downloadQCCSV returns the real path of the expected file.
   *
   * @param fileName the requested file name
   * @param expected the expected file
   * @throws IOException Signals that an I/O exception has occurred.
   */
  private void assertQcFileServed(String fileName, File expected) throws IOException {
    File served = rulesServiceImpl.downloadQCCSV(QC_DATASET_ID, fileName);
    assertEquals(expected.toPath().toRealPath(), served.toPath());
    assertTrue(served.isFile());
  }
  
  /**
   * Creates a directory junction on Windows (no admin rights needed) or a symbolic link elsewhere.
   *
   * @param link   the link to create
   * @param target the link target
   * @throws IOException Signals that an I/O exception has occurred.
   */
  private static void createDirectoryLink(File link, File target) throws IOException {
    if (WINDOWS) {
      try {
        Process process = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.getAbsolutePath(),
                target.getAbsolutePath()).redirectErrorStream(true).start();
        if (process.waitFor() != 0 || !link.exists()) {
          throw new IOException("mklink /J failed for " + link);
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
    } else {
      Files.createSymbolicLink(link.toPath(), target.toPath());
    }
  }
  
  /**
   * Writes a small QC export file, creating its parent folders.
   *
   * @param file the file
   * @throws IOException Signals that an I/O exception has occurred.
   */
  private static void writeQcFile(File file) throws IOException {
    file.getParentFile().mkdirs();
    Files.write(file.toPath(), ("content of " + file.getName()).getBytes(StandardCharsets.UTF_8));
  }

}
