package org.eea.indexsearch.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * The Class IndexSearchControllerImplTest.
 */
public class IndexSearchControllerImplTest {

  private static final String ADMIN = "hasAnyRole('ADMIN')";

  @Test
  public void findAllRequiresAdmin() {
    assertAdmin("findAll");
  }

  @Test
  public void deleteProfileDocumentRequiresAdmin() {
    assertAdmin("deleteProfileDocument");
  }

  @Test
  public void executeMacrosRequiresAdmin() {
    assertAdmin("executeMacros");
  }

  private static void assertAdmin(String name) {
    List<Method> methods = Arrays.stream(IndexSearchControllerImpl.class.getDeclaredMethods())
        .filter(m -> m.getName().equals(name)).collect(Collectors.toList());
    assertFalse(name + " not found", methods.isEmpty());
    for (Method method : methods) {
      PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
      assertNotNull(name + " has no @PreAuthorize", preAuthorize);
      assertEquals(name, ADMIN, preAuthorize.value());
    }
  }
}
