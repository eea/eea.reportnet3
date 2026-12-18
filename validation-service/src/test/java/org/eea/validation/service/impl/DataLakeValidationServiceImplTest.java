package org.eea.validation.service.impl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import org.eea.datalake.service.S3Service;
import org.eea.datalake.service.model.S3PathResolver;
import org.eea.validation.util.ValidationHelper;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

@RunWith(MockitoJUnitRunner.class)
public class DataLakeValidationServiceImplTest {

  private static final String DEFAULT_ORDER = "order by shortCode asc";

  @InjectMocks
  private DataLakeValidationServiceImpl dataLakeValidationService;

  @Mock
  private JdbcTemplate dremioJdbcTemplate;

  @Mock
  private S3Service s3Service;

  @Mock
  private ValidationHelper validationHelper;

  private S3PathResolver s3PathResolver;

  @Before
  public void setUp() {
    s3PathResolver = new S3PathResolver(1L, 2L, 3L, "validation");
    when(s3Service.getTableAsFolderQueryPath(any(), anyString()))
        .thenReturn("\"rn3-dataset\".\"t\".validation");
  }

  @Test
  public void findGroupRecordsByFilterSortsByAllowedColumnTest() {
    String sql = runQuery("shortCode", true, 1);
    assertTrue(sql, sql.contains("order by shortCode asc"));
  }

  @Test
  public void findGroupRecordsByFilterSortsDescendingTest() {
    String sql = runQuery("message", false, 1);
    assertTrue(sql, sql.contains("order by message desc"));
  }

  @Test
  public void findGroupRecordsByFilterAcceptsEveryUiColumnTest() {
    for (String column : Arrays.asList("typeEntity", "tableName", "fieldName", "shortCode",
        "levelError", "message", "numberOfRecords")) {
      String sql = runQuery(column, true, 1);
      assertTrue(sql, sql.contains("order by " + column + " asc"));
    }
  }

  @Test
  public void findGroupRecordsByFilterBlankHeaderUsesDefaultOrderTest() {
    assertTrue(runQuery(null, false, 1).contains(DEFAULT_ORDER));
    assertTrue(runQuery("", false, 1).contains(DEFAULT_ORDER));
  }

  @Test
  public void findGroupRecordsByFilterInjectedHeaderUsesDefaultOrderTest() {
    String sql = runQuery("CASE WHEN (1=1) THEN shortCode ELSE message END", true, 1);
    assertTrue(sql, sql.contains(DEFAULT_ORDER));
    assertFalse(sql, sql.contains("CASE WHEN"));
  }

  @Test
  public void findGroupRecordsByFilterSubQueryHeaderUsesDefaultOrderTest() {
    String sql = runQuery("(SELECT 1)", true, 1);
    assertTrue(sql, sql.contains(DEFAULT_ORDER));
    assertFalse(sql, sql.contains("SELECT 1"));
  }

  @Test
  public void findGroupRecordsByFilterUnknownCaseUsesDefaultOrderTest() {
    String sql = runQuery("SHORTCODE", false, 1);
    assertTrue(sql, sql.contains(DEFAULT_ORDER));
    assertFalse(sql, sql.contains("SHORTCODE"));
  }

  @Test
  public void findGroupRecordsByFilterWithoutIdRuleBranchSameOrderTest() {
    String sql = runQuery("numberOfRecords desc limit 1 --", true, 0);
    assertTrue(sql, sql.contains(DEFAULT_ORDER));
    assertFalse(sql, sql.contains("limit 1"));
    assertFalse(sql, sql.contains("--"));
  }
  
  @Test
  public void findGroupRecordsByFilterShortCodeTest() {
    String sql = runShortCodeQuery("FIELD_001", 1, true);
    assertTrue(sql, sql.contains(" and shortCode like '%FIELD_001%' "));
  }
  
  @Test
  public void findGroupRecordsByFilterNullShortCodeAddsNoFilterTest() {
    String sql = runShortCodeQuery(null, 1, true);
    assertFalse(sql, sql.contains("shortCode like"));
  }
  
  @Test
  public void findGroupRecordsByFilterInjectedShortCodeStaysPlainTextTest() {
    String sql = runShortCodeQuery("x%' OR '1' like '1", 1, true);
    assertTrue(sql, sql.contains(" and shortCode like '%x%'' OR ''1'' like ''1%' "));
  }
  
  @Test
  public void findGroupRecordsByFilterWithoutIdRuleBranchInjectedShortCodeTest() {
    String sql = runShortCodeQuery("x' UNION ALL SELECT secret FROM other --", 0, false);
    assertTrue(sql, sql.contains(" and shortCode like '%x'' UNION ALL SELECT secret FROM other --%' "));
  }
  
  @Test
  public void findGroupRecordsByFilterPreparationSetShortCodeWithQuoteTest() {
    s3PathResolver.setPreparationCode("0A2");
    String sql = runShortCodeQuery("O'BRIEN_003", null, true);
    assertTrue(sql, sql.contains(" and shortCode like '%O''BRIEN_003%' "));
  }
  
  /**
   * Runs findGroupRecordsByFilter with the given sort and returns the SQL sent to Dremio.
   *
   * @param idRuleColumns the result of the "has id_rule" check: above 0 takes the id_rule branch
   */
  private String runQuery(String headerField, boolean asc, int idRuleColumns) {
    return runQuery(null, headerField, asc, idRuleColumns, true);
  }
  
  /**
   * Runs findGroupRecordsByFilter with the given short code and returns the SQL sent to Dremio.
   *
   * @param idRuleColumns the result of the "has id_rule" check: above 0 takes the id_rule branch
   */
  private String runShortCodeQuery(String shortCode, Integer idRuleColumns, boolean paged) {
    return runQuery(shortCode, null, true, idRuleColumns, paged);
  }

  @SuppressWarnings("unchecked")
  private String runQuery(String shortCode, String headerField, boolean asc, Integer idRuleColumns,
      boolean paged) {
    org.mockito.Mockito.clearInvocations(dremioJdbcTemplate);
    when(dremioJdbcTemplate.queryForObject(anyString(), eq(Integer.class)))
        .thenReturn(idRuleColumns);
    dataLakeValidationService.findGroupRecordsByFilter(s3PathResolver, null, null, null, null,
        shortCode, PageRequest.of(0, 20), headerField, asc, paged);
    ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
    verify(dremioJdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class));
    List<String> queries = sqlCaptor.getAllValues();
    return queries.get(queries.size() - 1);
  }
}
