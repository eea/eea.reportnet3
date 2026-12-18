package org.eea.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Collection;

import static org.junit.Assert.*;

@RunWith(Parameterized.class)
public class UtilityClassTest {

  private final String input;
  private final String expected;

  public UtilityClassTest(String input, String expected) {
    this.input = input;
    this.expected = expected;
  }

  @Parameterized.Parameters(name = "{index}: addQuotesToFieldNames({0}) => {1}")
  public static Collection<Object[]> data() {
    return Arrays.asList(new Object[][]{
        {"field", "\"field\""},
        {"field1, field2 ,field3", "\"field1\",\"field2\",\"field3\""},
        {"\"field1\",field2", "\"field2\""},
        {"", ""},
        {null, null},
        {" , , ", ""}
    });
  }

  @Test
  public void testAddQuotesToFieldNamesParameterized() {
    assertEquals(expected, UtilityClass.addQuotesToFieldNames(input));
  }

  @Test
  public void testPrivateConstructor() throws Exception {
    java.lang.reflect.Constructor<UtilityClass> constructor = UtilityClass.class.getDeclaredConstructor();
    constructor.setAccessible(true);
    try {
      constructor.newInstance();
      fail("Expected UnsupportedOperationException to be thrown");
    } catch (Exception e) {
      assertEquals(UnsupportedOperationException.class, e.getCause().getClass());
      assertEquals("This is a utility class and cannot be instantiated", e.getCause().getMessage());
    }
  }

  @Test
  public void neutraliseCsvFormulaTest() {
    assertEquals("'=SUM(A1:A2)", UtilityClass.neutraliseCsvFormula("=SUM(A1:A2)"));
    assertEquals("'+HYPERLINK(\"http://x\",\"y\")", UtilityClass.neutraliseCsvFormula("+HYPERLINK(\"http://x\",\"y\")"));
    assertEquals("'-2+3+cmd|' /C calc'!A0", UtilityClass.neutraliseCsvFormula("-2+3+cmd|' /C calc'!A0"));
    assertEquals("'@SUM(1,1)", UtilityClass.neutraliseCsvFormula("@SUM(1,1)"));
    assertEquals("'\t=1", UtilityClass.neutraliseCsvFormula("\t=1"));
    assertEquals("'-E1", UtilityClass.neutraliseCsvFormula("-E1"));
    // unchanged
    assertEquals("-12.5", UtilityClass.neutraliseCsvFormula("-12.5"));
    assertEquals("-1.5E+10", UtilityClass.neutraliseCsvFormula("-1.5E+10"));
    assertEquals("+30 210 1234567", UtilityClass.neutraliseCsvFormula("+30 210 1234567"));
    assertEquals("+(30) 210-123", UtilityClass.neutraliseCsvFormula("+(30) 210-123"));
    assertEquals("-", UtilityClass.neutraliseCsvFormula("-"));
    assertEquals("text", UtilityClass.neutraliseCsvFormula("text"));
    assertEquals("", UtilityClass.neutraliseCsvFormula(""));
    assertNull(UtilityClass.neutraliseCsvFormula(null));
  }
}
