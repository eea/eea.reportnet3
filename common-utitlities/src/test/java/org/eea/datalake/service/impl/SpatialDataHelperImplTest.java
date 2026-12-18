package org.eea.datalake.service.impl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests of the org.json based parsing in {@link SpatialDataHelperImpl}.
 */
public class SpatialDataHelperImplTest {

  private static final int NESTING_DEPTH = 15;

  private SpatialDataHelperImpl spatialDataHelper;

  @Before
  public void setUp() {
    spatialDataHelper = new SpatialDataHelperImpl();
  }

  @Test
  public void coordinatesAreNotEmptyPointReturnsTrueTest() {
    assertTrue(spatialDataHelper.coordinatesAreNotEmpty(
        "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[10.5,50.25]}}"));
  }

  @Test
  public void coordinatesAreNotEmptyEmptyCoordinatesReturnsFalseTest() {
    assertFalse(spatialDataHelper.coordinatesAreNotEmpty(
        "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[]}}"));
  }

  /**
   * CVE-2023-5072: an array used as an object key is parsed as a value and turned into a string, so
   * each nesting level doubles the key and a few hundred characters exhaust the heap. The value must
   * be refused with a JSONException, even when the rest of it is a valid GeoJSON.
   */
  @Test(expected = JSONException.class)
  public void coordinatesAreNotEmptyArrayAsObjectKeyThrowsJsonExceptionTest() {
    spatialDataHelper.coordinatesAreNotEmpty(
        "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[10.5,50.25]},["
            + nestedArrayKeys(NESTING_DEPTH) + "]:2}");
  }

  /**
   * Builds {a:1,[{a:1,[ ... ]:2}]:2}: small enough that the vulnerable parser survives it (the key
   * grows to about 200 000 characters), so the test fails cleanly before the fix.
   */
  private static String nestedArrayKeys(int depth) {
    return depth == 0 ? "{a:1}" : "{a:1,[" + nestedArrayKeys(depth - 1) + "]:2}";
  }
}
