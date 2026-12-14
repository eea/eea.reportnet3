package org.eea.validation.util;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.when;

import org.eea.interfaces.controller.dataflow.RepresentativeController.RepresentativeControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.vo.dataflow.DataProviderVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

/**
 * CWE-89 #15: the provider code is put into the SQL after the rule checks, so it must stay a plain
 * text value.
 */
@RunWith(MockitoJUnitRunner.class)
public class SQLCountryCompanyOrganizationCodeUtilsTest {

  private static final String SQL =
      "SELECT * FROM table1 WHERE country = '{%R3_COUNTRY_CODE%}'";

  @InjectMocks
  private SQLCountryCompanyOrganizationCodeUtils utils;

  @Mock
  private DataSetMetabaseControllerZuul datasetMetabaseController;

  @Mock
  private RepresentativeControllerZuul representativeControllerZuul;

  /**
   * A provider code with a quote, given as runSQLAsProvider, stays inside the quoted text.
   */
  @Test
  public void replaceCodesIfNeededEscapesQuoteInProviderCodeTest() {
    when(datasetMetabaseController.findDatasetMetabaseById(1L)).thenReturn(new DataSetMetabaseVO());

    String sql = utils.replaceCodesIfNeeded(1L, SQL, "X' OR '1'='1");

    assertEquals("SELECT * FROM table1 WHERE country = 'X'' OR ''1''=''1'", sql);
  }

  /**
   * An ordinary provider code, given as runSQLAsProvider, is put into the SQL as before.
   */
  @Test
  public void replaceCodesIfNeededPlainProviderCodeUnchangedTest() {
    when(datasetMetabaseController.findDatasetMetabaseById(1L)).thenReturn(new DataSetMetabaseVO());

    String sql = utils.replaceCodesIfNeeded(1L, SQL, "AT");

    assertEquals("SELECT * FROM table1 WHERE country = 'AT'", sql);
  }

  /**
   * Without runSQLAsProvider, the dataset's own provider code is used as before.
   */
  @Test
  public void replaceCodesIfNeededUsesDatasetProviderCodeTest() {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setDataProviderId(5L);
    when(datasetMetabaseController.findDatasetMetabaseById(1L)).thenReturn(dataset);
    DataProviderVO provider = new DataProviderVO();
    provider.setCode("DE");
    when(representativeControllerZuul.findDataProviderById(5L)).thenReturn(provider);

    String sql = utils.replaceCodesIfNeeded(1L, SQL);

    assertEquals("SELECT * FROM table1 WHERE country = 'DE'", sql);
  }
}
