package org.eea.dataset.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.lenient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.eea.dataset.persistence.schemas.repository.SchemasRepository;
import org.eea.datalake.service.SpatialDataHandling;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DataType;
import org.eea.interfaces.vo.dataset.enums.ErrorTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.FieldSchemaVO;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.jdbc.core.JdbcTemplate;

@RunWith(MockitoJUnitRunner.class)
public class DataLakeDataRetrieverUtilsTest {

  private static final String INJECTION = "x' OR '1'='1";
  private static final String INJECTION_ESCAPED = "x'' OR ''1''=''1";
  private static final String VALIDATION_TABLE = "VALIDATION_TABLE";

  @Mock
  private SchemasRepository schemasRepository;

  @Mock
  private JdbcTemplate dremioJdbcTemplate;

  @Mock
  private SpatialDataHandling spatialDataHandling;

  private Map<String, FieldSchemaVO> fieldIdMap;

  @Before
  public void setUp() {
    // The constructor sets the static dependencies used by the static methods
    new DataLakeDataRetrieverUtils(schemasRepository, dremioJdbcTemplate, spatialDataHandling);
    lenient().when(spatialDataHandling.getGeoJsonEnums()).thenReturn(List.of(DataType.POINT));
    fieldIdMap = new LinkedHashMap<>();
    fieldIdMap.put("idName", field("name", DataType.TEXT));
    fieldIdMap.put("idCode", field("code", DataType.TEXT));
    fieldIdMap.put("idGeom", field("geom", DataType.POINT));
  }

  @Test
  public void buildFieldValueFilterQueryBuildsLikeConditionTest() {
    assertEquals(" where (\"name\" like '%abc%' OR \"code\" like '%abc%')", allFieldsQuery("abc"));
  }

  @Test
  public void buildFieldValueFilterQueryInjectionStaysLiteralTest() {
    // The injected condition stays text inside the like literal of every column
    assertEquals(" where (\"name\" like '%x%'' OR 1=1 OR ''a'' like ''b%'"
        + " OR \"code\" like '%x%'' OR 1=1 OR ''a'' like ''b%')",
        allFieldsQuery("x%' OR 1=1 OR 'a' like 'b"));
  }

  @Test
  public void buildFieldValueFilterQuerySpecificFieldEscapesQuoteTest() {
    StringBuilder query = new StringBuilder();
    DataLakeDataRetrieverUtils.buildFieldValueFilterQuery("idName", INJECTION, fieldIdMap, query);
    assertEquals(" where (\"name\" = '" + INJECTION_ESCAPED + "')", query.toString());
  }
  
  @Test
  public void buildFieldValueFilterQueryDoublesQuoteTest() {
    assertEquals(" where (\"name\" like '%O''Brien%' OR \"code\" like '%O''Brien%')",
            allFieldsQuery("O'Brien"));
  }
  
  @Test
  public void buildFieldValueFilterQueryUnknownFieldSearchesAllFieldsTest() {
    StringBuilder query = new StringBuilder();
    DataLakeDataRetrieverUtils.buildFieldValueFilterQuery("idUnknown", "abc", fieldIdMap, query);
    assertEquals(allFieldsQuery("abc"), query.toString());
  }
  
  @Test
  public void buildFieldValueFilterQueryFieldWithoutNameSearchesAllFieldsTest() {
    fieldIdMap.put("idNoName", field(null, DataType.POINT));
    StringBuilder query = new StringBuilder();
    DataLakeDataRetrieverUtils.buildFieldValueFilterQuery("idNoName", "abc", fieldIdMap, query);
    assertEquals(allFieldsQuery("abc"), query.toString());
  }

  @Test
  public void buildFieldValueFilterQuerySkipsSpatialFieldsTest() {
    assertFalse(allFieldsQuery("abc").contains("geom"));
  }

  @Test
  public void buildFilteredQueryExportEscapesValueTest() {
    // Same call shape as the filtered export (FileTreatmentHelper.createDataQuery)
    String sql = DataLakeDataRetrieverUtils
        .buildFilteredQuery(dataset(), null, null, "a'b", fieldIdMap, null, null, null, false)
        .toString();
    assertTrue(sql, sql.contains("'%a''b%'"));
    assertFalse(sql, sql.contains("'%a'b%'"));
  }

  @Test
  public void buildFilteredQueryEmptyValueNoWhereTest() {
    String sql = DataLakeDataRetrieverUtils
        .buildFilteredQuery(dataset(), null, null, "", fieldIdMap, null, null, null, false)
        .toString();
    assertFalse(sql, sql.contains("where ("));
  }

  @Test
  public void buildFieldValueFilterQueryTableSearchSameEscapingTest() {
    // Table view search with a column selected (DatasetDataRetrieverDL): escaped exactly once
    String sql = DataLakeDataRetrieverUtils
        .buildFilteredQuery(dataset(), null, "idCode", "a'b", fieldIdMap, null, null, null, true)
        .toString();
    assertTrue(sql, sql.contains("\"code\" = 'a''b'"));
    assertFalse(sql, sql.contains("''''"));
  }
  
  @Test
  public void buildQcCodeFilterQueryBuildsInConditionTest() {
    assertEquals(" WHERE (EXISTS (SELECT DISTINCT v.RECORD_ID FROM VALIDATION_TABLE v WHERE "
                    + "t.RECORD_ID=v.RECORD_ID AND QC_CODE IN ('FIELD_001', 'FIELD_002')))",
            qcCodesQuery("", null, "FIELD_001", "FIELD_002"));
  }
  
  @Test
  public void buildQcCodeFilterQueryJoinsFieldValueWithAndTest() {
    assertEquals(" where (\"name\" like '%abc%' OR \"code\" like '%abc%') AND (EXISTS (SELECT DISTINCT "
            + "v.RECORD_ID FROM VALIDATION_TABLE v WHERE t.RECORD_ID=v.RECORD_ID AND QC_CODE IN "
            + "('FIELD_001')))", qcCodesQuery("abc", null, "FIELD_001"));
  }
  
  @Test
  public void buildQcCodeFilterQueryJoinsLevelErrorWithAndTest() {
    assertEquals(" WHERE (EXISTS (SELECT DISTINCT v.RECORD_ID FROM VALIDATION_TABLE v WHERE "
            + "t.RECORD_ID=v.RECORD_ID AND VALIDATION_LEVEL IN ('ERROR'))) AND (EXISTS (SELECT DISTINCT "
            + "v.RECORD_ID FROM VALIDATION_TABLE v WHERE t.RECORD_ID=v.RECORD_ID AND QC_CODE IN "
            + "('FIELD_001')))", qcCodesQuery("", new ErrorTypeEnum[]{ErrorTypeEnum.ERROR}, "FIELD_001"));
  }
  
  @Test
  public void buildQcCodeFilterQueryInjectionStaysLiteralTest() {
    // The injected condition stays text inside the literal of its own qc code
    assertEquals(" WHERE (EXISTS (SELECT DISTINCT v.RECORD_ID FROM VALIDATION_TABLE v WHERE "
                    + "t.RECORD_ID=v.RECORD_ID AND QC_CODE IN ('FIELD_001', 'X''))) OR (1=1) OR (((''a''=''b')))",
            qcCodesQuery("", null, "FIELD_001", "X'))) OR (1=1) OR ((('a'='b"));
  }
  
  private String qcCodesQuery(String fieldValue, ErrorTypeEnum[] levelError, String... qcCodes) {
    return DataLakeDataRetrieverUtils.buildFilteredQuery(dataset(), null, null, fieldValue,
            fieldIdMap, levelError, qcCodes, VALIDATION_TABLE, false).toString();
  }

  private String allFieldsQuery(String value) {
    StringBuilder query = new StringBuilder();
    DataLakeDataRetrieverUtils.buildFieldValueFilterQuery(null, value, fieldIdMap, query);
    return query.toString();
  }

  private static FieldSchemaVO field(String name, DataType type) {
    FieldSchemaVO field = new FieldSchemaVO();
    field.setName(name);
    field.setType(type);
    return field;
  }

  private static DataSetMetabaseVO dataset() {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(19L);
    return dataset;
  }
}
