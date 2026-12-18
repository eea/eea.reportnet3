package org.eea.dataset.persistence.data.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.eea.datalake.service.S3Service;
import org.eea.dataset.persistence.schemas.domain.DataSetSchema;
import org.eea.dataset.persistence.schemas.domain.FieldSchema;
import org.eea.dataset.persistence.schemas.domain.RecordSchema;
import org.eea.dataset.persistence.schemas.domain.TableSchema;
import org.eea.dataset.persistence.schemas.repository.SchemasRepository;
import org.eea.dataset.service.DatasetMetabaseService;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The Class RecordRepositoryImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class RecordRepositoryImplTest {

  /** The Constant DATASET_ID. */
  private static final Long DATASET_ID = 43L;

  /** The Constant DATAFLOW_ID. */
  private static final Long DATAFLOW_ID = 13L;

  /** The Constant TABLE_NAME. */
  private static final String TABLE_NAME = "tb1";

  /** The record repository impl. */
  @InjectMocks
  private RecordRepositoryImpl recordRepositoryImpl;

  /** The dataset metabase service. */
  @Mock
  private DatasetMetabaseService datasetMetabaseService;

  /** The schemas repository. */
  @Mock
  private SchemasRepository schemasRepository;

  /** The s3 service. */
  @Mock
  private S3Service s3Service;

  /** The dremio jdbc template. */
  @Mock
  private JdbcTemplate dremioJdbcTemplate;

  /** The temporary folder. */
  @Rule
  public TemporaryFolder temporaryFolder = new TemporaryFolder();

  /** The json file. */
  private File jsonFile;

  /** The only table of the dataset schema. */
  private TableSchema tableSchema;

  /**
   * Inits the mocks.
   *
   * @throws Exception the exception
   */
  @Before
  public void initMocks() throws Exception {
    ObjectId datasetSchemaId = new ObjectId();
    tableSchema = new TableSchema();
    tableSchema.setIdTableSchema(new ObjectId());
    tableSchema.setNameTableSchema(TABLE_NAME);
    DataSetSchema dataSetSchema = new DataSetSchema();
    dataSetSchema.setTableSchemas(Collections.singletonList(tableSchema));

    when(datasetMetabaseService.findDatasetSchemaIdById(DATASET_ID))
        .thenReturn(datasetSchemaId.toString());
    when(schemasRepository.findById(datasetSchemaId)).thenReturn(Optional.of(dataSetSchema));
    when(dremioJdbcTemplate.queryForObject(Mockito.anyString(), ArgumentMatchers.eq(Long.class)))
        .thenReturn(0L);

    jsonFile = temporaryFolder.newFile("etlExport.json");
  }

  /**
   * Big data: a filter value with a quote stays inside the string and the column is the table
   * field, double-quoted.
   *
   * @throws Exception the exception
   */
  @Test
  public void findAndGenerateETLJsonDLFilterValueWithQuoteIsEscapedTest() throws Exception {
    withFields("countryCode");
    when(datasetMetabaseService.findDatasetMetabase(DATASET_ID))
        .thenReturn(datasetMetabase(DatasetTypeEnum.TEST));

    recordRepositoryImpl.findAndGenerateETLJsonDL(DATASET_ID, null, null, null, "d'Ivoire",
        "countrycode", null, jsonFile, null);

    verify(dremioJdbcTemplate).queryForObject(
        ArgumentMatchers.contains("where \"countryCode\" = 'd''Ivoire'"),
        ArgumentMatchers.eq(Long.class));
  }

  /**
   * Count query: provider codes with a quote stay inside their strings.
   *
   * @throws Exception the exception
   */
  @Test
  public void totalRecordsQueryProviderCodeWithQuoteIsEscapedTest() throws Exception {
    withFields("countryCode");
    Method method = RecordRepositoryImpl.class.getDeclaredMethod("totalRecordsQuery", Long.class,
        TableSchema.class, String.class, String.class, String.class);
    method.setAccessible(true);

    String query = (String) method.invoke(recordRepositoryImpl, DATASET_ID, tableSchema, null,
        null, "BE'x, DK");

    assertTrue(query.contains("rv.data_provider_code in ('BE''x','DK')"));
  }

  /**
   * ETL export query: quotes in the column name and in the filter value are doubled.
   *
   * @throws Exception the exception
   */
  @Test
  public void createEtlExportQueryEscapesColumnNameAndFilterValueTest() throws Exception {
    withFields("city");

    String query = createEtlExportQuery("city's", "Reggio nell'Emilia");

    assertTrue(query.contains("x.o ->> 'fieldName' = 'city''s'"));
    assertTrue(query.contains("x.o ->> 'value' = 'Reggio nell''Emilia'"));
    assertFalse(query.contains("'city's'"));
    assertFalse(query.contains("'Reggio nell'Emilia'"));
  }

  /**
   * ETL export query: values without quotes are written unchanged.
   *
   * @throws Exception the exception
   */
  @Test
  public void createEtlExportQueryWithoutQuotesUnchangedTest() throws Exception {
    withFields("countryCode");

    String query = createEtlExportQuery("countryCode", "SE");

    assertTrue(query.contains("x.o ->> 'fieldName' = 'countryCode'"));
    assertTrue(query.contains("x.o ->> 'value' = 'SE'"));
  }

  /**
   * ETL export query: a quote in a field name of the schema is doubled.
   *
   * @throws Exception the exception
   */
  @Test
  public void createEtlExportQueryEscapesFieldNameTest() throws Exception {
    withFields("Operator's name");

    String query = createEtlExportQuery(null, null);

    assertTrue(query.contains("then 'Operator''s name'"));
    assertFalse(query.contains("then 'Operator's name'"));
  }

  /**
   * Total records query of the ETL export: a quote in a field name of the schema is doubled.
   *
   * @throws Exception the exception
   */
  @Test
  public void resultTotalRecordsQueryEscapesFieldNameTest() throws Exception {
    withFields("Operator's name");
    Method method = RecordRepositoryImpl.class.getDeclaredMethod("resultTotalRecordsQuery",
        Long.class, List.class, String.class, String.class, String.class);
    method.setAccessible(true);

    String query = (String) method.invoke(recordRepositoryImpl, DATASET_ID,
        Collections.singletonList(tableSchema), null, null, null);

    assertTrue(query.contains("then 'Operator''s name'"));
    assertFalse(query.contains("then 'Operator's name'"));
  }

  /**
   * Delete of temporary ETL export rows: the filter value is passed as a parameter, not in the
   * SQL text.
   */
  @Test
  public void deleteTempEtlExportByFilterValueUsesParameterTest() {
    ReflectionTestUtils.setField(recordRepositoryImpl, "connectionDriver", "org.postgresql.Driver");
    ReflectionTestUtils.setField(recordRepositoryImpl, "connectionUrl", "jdbc:postgresql://localhost/test");
    ReflectionTestUtils.setField(recordRepositoryImpl, "connectionUsername", "user");
    ReflectionTestUtils.setField(recordRepositoryImpl, "connectionPassword", "password");
    String filterValue = "tableId_city,O'Brien";

    try (MockedConstruction<JdbcTemplate> jdbcTemplates = Mockito.mockConstruction(JdbcTemplate.class)) {
      recordRepositoryImpl.deleteTempEtlExportByFilterValue(DATASET_ID, filterValue, 0);

      assertEquals(1, jdbcTemplates.constructed().size());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(jdbcTemplates.constructed().get(0)).update(sql.capture(), ArgumentMatchers.eq(filterValue));
      assertTrue(sql.getValue().contains("dataset_" + DATASET_ID + ".temp_etlexport where filter_value = ? LIMIT 100000"));
      assertFalse(sql.getValue().contains("O'Brien"));
    }
  }

  /**
   * Calls the private ETL export query builder with the temporary table option.
   *
   * @param columnName the column name
   * @param filterValue the filter value
   * @return the query
   * @throws Exception the exception
   */
  private String createEtlExportQuery(String columnName, String filterValue) throws Exception {
    Method method = RecordRepositoryImpl.class.getDeclaredMethod("createEtlExportQuery",
        boolean.class, Integer.class, Integer.class, Long.class, String.class, String.class,
        String.class, String.class, TableSchema.class, String.class);
    method.setAccessible(true);
    return method.invoke(null, true, null, null, DATASET_ID, null, filterValue, columnName, null,
        tableSchema, "filterChain").toString();
  }

  /**
   * Gives the table of the dataset schema the given field names.
   *
   * @param headerNames the header names
   */
  private void withFields(String... headerNames) {
    List<FieldSchema> fields = new ArrayList<>();
    for (String headerName : headerNames) {
      FieldSchema field = new FieldSchema();
      field.setIdFieldSchema(new ObjectId());
      field.setHeaderName(headerName);
      fields.add(field);
    }
    RecordSchema recordSchema = new RecordSchema();
    recordSchema.setFieldSchema(fields);
    tableSchema.setRecordSchema(recordSchema);
  }

  /**
   * Dataset metabase.
   *
   * @param datasetType the dataset type
   * @return the data set metabase VO
   */
  private DataSetMetabaseVO datasetMetabase(DatasetTypeEnum datasetType) {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(DATASET_ID);
    dataset.setDataflowId(DATAFLOW_ID);
    dataset.setDatasetTypeEnum(datasetType);
    return dataset;
  }
}
