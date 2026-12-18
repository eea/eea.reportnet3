package org.eea.validation.controller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.lang.reflect.Method;
import org.eea.interfaces.controller.validation.ValidationController;
import org.junit.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Guards that internal endpoints, called only by other Reportnet services, stay under /private/ so
 * the gateway does not route them, and that the shared interface used by the callers keeps the same
 * path as the controller. Also guards that the admin route returning the same list stays behind the
 * ADMIN role.
 */
public class PrivateEndpointsTest {

  private static final String IN_PROGRESS_VALIDATION_TASKS =
      "/private/listInProgressValidationTasks/{timeInMinutes}";

  private static final String ADMIN_IN_PROGRESS_VALIDATION_TASKS =
      "/listInProgressValidationTasks/{timeInMinutes}";

  @Test
  public void inProgressValidationTasksListIsPrivate() throws NoSuchMethodException {
    assertGetMapping(ValidationController.class, IN_PROGRESS_VALIDATION_TASKS);
    assertGetMapping(ValidationControllerImpl.class, IN_PROGRESS_VALIDATION_TASKS);
  }

  @Test
  public void adminInProgressValidationTasksListNeedsAdmin() throws NoSuchMethodException {
    Method method = ValidationControllerImpl.class
        .getMethod("listInProgressValidationTasksForAdmin", long.class);
    GetMapping mapping = method.getAnnotation(GetMapping.class);
    assertNotNull("admin route has no @GetMapping", mapping);
    assertArrayEquals(new String[] {ADMIN_IN_PROGRESS_VALIDATION_TASKS}, mapping.value());
    PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
    assertNotNull("admin route has no @PreAuthorize", preAuthorize);
    assertEquals("hasAnyRole('ADMIN')", preAuthorize.value());
  }

  private static void assertGetMapping(Class<?> type, String expectedPath)
      throws NoSuchMethodException {
    Method method = type.getMethod("listInProgressValidationTasksThatExceedTime", long.class);
    GetMapping mapping = method.getAnnotation(GetMapping.class);
    assertNotNull(type.getSimpleName() + " has no @GetMapping", mapping);
    assertArrayEquals(type.getSimpleName(), new String[] {expectedPath}, mapping.value());
  }
}
