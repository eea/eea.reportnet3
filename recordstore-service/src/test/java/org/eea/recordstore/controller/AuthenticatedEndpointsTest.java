package org.eea.recordstore.controller;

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
  private static final String ADMIN_OR_INTERNAL_CALL = "hasAnyRole('ADMIN','FEIGN')";

  @Test
  public void snapshotAndReleaseRecoveryEndpointsRequireAuthentication() {
    assertRule(IS_AUTHENTICATED, RecordStoreControllerImpl.class, "deleteSnapshotData",
        "deleteDataset", "recoverCheck");
  }

  /** CWE-862: a task can hold the token of the user who started it, so not every user can read it. */
  @Test
  public void findReleaseTaskByTaskIdRequiresAdminOrInternalCall() {
    assertRule(ADMIN_OR_INTERNAL_CALL, RecordStoreControllerImpl.class, "findReleaseTaskByTaskId");
  }

  /** CWE-862: restoring snapshot files is a recovery action, not open to every user. */
  @Test
  public void snapshotFileRestoreEndpointsRequireAdminOrInternalCall() {
    assertRule(ADMIN_OR_INTERNAL_CALL, RecordStoreControllerImpl.class,
        "restoreSpecificFileSnapshotData", "restoreSpecificFileSnapshotDataNoProcess");
  }

  /** CWE-862: only those who manage the dataset, or an admin, can rebuild its views. */
  @Test
  public void createUpdateViewRequiresManagingRoleOnDatasetOrAdmin() throws Exception {
    String rule = RecordStoreControllerImpl.class
        .getMethod("createUpdateView", Long.class, boolean.class)
        .getAnnotation(PreAuthorize.class).value();

    assertTrue(rule, rule.startsWith("secondLevelAuthorize(#datasetId,"));
    assertTrue(rule, rule.endsWith(" OR hasAnyRole('ADMIN')"));
    assertFalse(rule, rule.contains("REPORTER"));
  }

  private static void assertRule(String expectedRule, Class<?> controller, String... methodNames) {
    for (String name : methodNames) {
      List<Method> methods = Arrays.stream(controller.getDeclaredMethods())
          .filter(m -> m.getName().equals(name)).collect(Collectors.toList());
      assertFalse(controller.getSimpleName() + "#" + name + " not found", methods.isEmpty());
      for (Method method : methods) {
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertNotNull(controller.getSimpleName() + "#" + name + " has no @PreAuthorize",
            preAuthorize);
        assertEquals(controller.getSimpleName() + "#" + name, expectedRule,
            preAuthorize.value());
      }
    }
  }
}
