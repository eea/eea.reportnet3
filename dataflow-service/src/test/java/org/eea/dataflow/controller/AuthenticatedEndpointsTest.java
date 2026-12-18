package org.eea.dataflow.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * Guards that endpoints which used to be public stay restricted to authenticated callers.
 */
public class AuthenticatedEndpointsTest {

  private static final String IS_AUTHENTICATED = "isAuthenticated()";

  @Test
  public void dataflowDocumentEndpointsRequireAuthentication() {
    assertAuthenticated(DataflowDocumentControllerImpl.class, "insertDocument", "updateDocument",
        "deleteDocument");
  }

  @Test
  public void schemaInformationAndPrivateDataflowEndpointsRequireDataflowRole() {
    for (String name : new String[] {"exportSchemaInformation", "downloadSchemaInformation",
        "getPrivateDataflowById"}) {
      List<Method> methods = Arrays.stream(DataflowControllerImpl.class.getDeclaredMethods())
          .filter(m -> m.getName().equals(name)).collect(Collectors.toList());
      assertFalse(name + " not found", methods.isEmpty());
      for (Method method : methods) {
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertNotNull(name + " has no @PreAuthorize", preAuthorize);
        assertTrue(name + " must check the dataflow role",
            preAuthorize.value().startsWith("secondLevelAuthorize(#dataflowId,"));
      }
    }
  }

  private static void assertAuthenticated(Class<?> controller, String... methodNames) {
    for (String name : methodNames) {
      List<Method> methods = Arrays.stream(controller.getDeclaredMethods())
          .filter(m -> m.getName().equals(name)).collect(Collectors.toList());
      assertFalse(controller.getSimpleName() + "#" + name + " not found", methods.isEmpty());
      for (Method method : methods) {
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertNotNull(controller.getSimpleName() + "#" + name + " has no @PreAuthorize",
            preAuthorize);
        assertEquals(controller.getSimpleName() + "#" + name, IS_AUTHENTICATED,
            preAuthorize.value());
      }
    }
  }
}
