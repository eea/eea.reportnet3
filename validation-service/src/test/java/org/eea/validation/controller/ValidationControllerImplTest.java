package org.eea.validation.controller;

import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.communication.NotificationController.NotificationControllerZuul;
import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetController.DataSetControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobProcessController.JobProcessControllerZuul;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobTypeEnum;
import org.eea.interfaces.vo.dataset.schemas.DatasetEditingStatusVO;
import org.eea.interfaces.controller.recordstore.ProcessController.ProcessControllerZuul;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.FailedValidationsDatasetVO;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.kafka.io.KafkaSender;
import org.eea.lock.service.impl.LockServiceImpl;
import org.eea.validation.service.ValidationService;
import org.eea.validation.service.impl.LoadValidationsHelper;
import org.eea.validation.util.ValidationHelper;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.*;


/**
 * The Class ValidationControllerImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class ValidationControllerImplTest {

  /** The validation controller. */
  @InjectMocks
  private ValidationControllerImpl validationController;

  /** The validation helper. */
  @Mock
  private ValidationHelper validationHelper;

  /** The validation service. */
  @Mock
  private ValidationService validationService;

  /** The kafka sender. */
  @Mock
  private KafkaSender kafkaSender;

  /** The lock service impl. */
  @Mock
  private LockServiceImpl lockServiceImpl;

  /** The load validations helper. */
  @Mock
  private LoadValidationsHelper loadValidationsHelper;

  /** The notification controller zuul. */
  @Mock
  private NotificationControllerZuul notificationControllerZuul;

  /** The failed validations dataset VO. */
  private FailedValidationsDatasetVO failedValidationsDatasetVO;

  /** The process controller zuul. */
  @Mock
  private ProcessControllerZuul processControllerZuul;

  @Mock
  private DataSetMetabaseControllerZuul datasetMetabaseControllerZuul;

  @Mock
  private DataFlowControllerZuul dataFlowControllerZuul;

  @Mock
  private DataSetControllerZuul dataSetControllerZuul;

  @Mock
  private JobControllerZuul jobControllerZuul;

  @Mock
  private JobProcessControllerZuul jobProcessControllerZuul;

  /** The security context. */
  SecurityContext securityContext;

  /** The authentication. */
  Authentication authentication;

  /**
   * Inits the mocks.
   */
  @Before
  public void initMocks() {
    authentication = Mockito.mock(Authentication.class);
    securityContext = Mockito.mock(SecurityContext.class);
    securityContext.setAuthentication(authentication);
    SecurityContextHolder.setContext(securityContext);
    failedValidationsDatasetVO = new FailedValidationsDatasetVO();
    MockitoAnnotations.openMocks(this);
  }

  /**
   * Validate data set data test 1.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateDataSetDataTest1() throws EEAException {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    try {
      validationController.validateDataSetData(null, false, null, null);
    } catch (ResponseStatusException e) {
      Assert.assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      Assert.assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getReason());
    }
  }

  /**
   * Validate data set data test 2.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateDataSetDataTest2() throws EEAException {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any()))
        .thenReturn(new DataSetMetabaseVO());
    Mockito.when(validationHelper.getPriority(Mockito.any())).thenReturn(60);
    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.any())).thenReturn(dataFlowVO);
    DatasetEditingStatusVO status = new DatasetEditingStatusVO();
    status.setIsEditing(false);
    Mockito.when(dataSetControllerZuul.getEditingStatus(Mockito.anyLong(), Mockito.isNull()))
            .thenReturn(status);
    validationController.validateDataSetData(1L, false, null, null);
    Mockito.verify(validationHelper, times(1)).executeValidation(Mockito.any(), Mockito.any(),
        Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any());
  }

  /**
   * Validate data set data test 3.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void validateDataSetDataTest3() throws EEAException {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any()))
        .thenReturn(new DataSetMetabaseVO());
    Mockito.when(validationHelper.getPriority(Mockito.any())).thenReturn(60);
    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.any())).thenReturn(dataFlowVO);
    DatasetEditingStatusVO status = new DatasetEditingStatusVO();
    status.setIsEditing(false);
    Mockito.when(dataSetControllerZuul.getEditingStatus(Mockito.anyLong(), Mockito.isNull()))
            .thenReturn(status);
    try {
      validationController.validateDataSetData(1L, false, null, null);
    } catch (ResponseStatusException e) {
      Assert.assertEquals(HttpStatus.LOCKED, e.getStatus());
      Assert.assertEquals(EEAErrorMessage.METHOD_LOCKED, e.getReason());
    }
  }

  @Test
  public void validateDataSetDataTestEEAException() throws EEAException {
    Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
    Mockito.when(authentication.getName()).thenReturn("user");
    Mockito.when(validationHelper.getPriority(Mockito.any())).thenReturn(60);
    Mockito.when(datasetMetabaseControllerZuul.findDatasetMetabaseById(Mockito.any()))
        .thenReturn(new DataSetMetabaseVO());
    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
    Mockito.when(dataFlowControllerZuul.getMetabaseById(Mockito.any())).thenReturn(dataFlowVO);
    DatasetEditingStatusVO status = new DatasetEditingStatusVO();
    status.setIsEditing(false);
    Mockito.when(dataSetControllerZuul.getEditingStatus(Mockito.anyLong(), Mockito.isNull()))
            .thenReturn(status);
    doThrow(new EEAException("e")).when(validationHelper).executeValidation(Mockito.anyLong(),
        Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any());
    validationController.validateDataSetData(1L, false, null, null);

    Mockito.verify(validationHelper, times(1)).deleteLockToReleaseProcess(Mockito.any(), Mockito.isNull());
  }

  @Test
  public void validateDataSetDataStartsQueuedJobOfTheDataset() throws EEAException {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.QUEUED, false, 1L, 3L, 2L));
    when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L)).thenReturn(dataset(3L, 2L));
    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
    when(dataFlowControllerZuul.getMetabaseById(3L)).thenReturn(dataFlowVO);
    DatasetEditingStatusVO status = new DatasetEditingStatusVO();
    status.setIsEditing(false);
    when(dataSetControllerZuul.getEditingStatus(1L, null)).thenReturn(status);

    validationController.validateDataSetData(1L, false, 5L, null);

    verify(jobControllerZuul).updateJobStatus(5L, JobStatusEnum.IN_PROGRESS);
    verify(validationHelper).executeValidation(eq(1L), any(), eq(false), eq(true), isNull());
  }

  @Test
  public void validateDataSetDataRefusesFinishedJob() {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.FINISHED, false, 1L, 3L, 2L));

    assertRefused(1L, false);
  }

  @Test
  public void validateDataSetDataRefusesJobOfAnotherDataset() {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.QUEUED, false, 26L, 3L, 2L));

    assertRefused(1L, false);
  }

  @Test
  public void validateDataSetDataRefusesReleaseJobForNormalValidation() {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.IN_PROGRESS, true, null, 3L, 2L));

    assertRefused(1L, false);
  }

  @Test
  public void validateDataSetDataRefusesJobOfAnotherType() {
    JobVO importJob = job(JobStatusEnum.QUEUED, false, 1L, 3L, 2L);
    importJob.setJobType(JobTypeEnum.IMPORT);
    when(jobControllerZuul.findJobById(5L)).thenReturn(importJob);

    assertRefused(1L, false);
  }

  @Test
  public void validateDataSetDataReleasesWithReleaseJobOfTheProvider() throws EEAException {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.IN_PROGRESS, true, null, 3L, 2L));
    when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L)).thenReturn(dataset(3L, 2L));
    when(datasetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(3L, 2L))
        .thenReturn(new ArrayList<>(Arrays.asList(1L, 7L)));
    DataFlowVO dataFlowVO = new DataFlowVO();
    dataFlowVO.setBigData(false);
    when(dataFlowControllerZuul.getMetabaseById(3L)).thenReturn(dataFlowVO);
    DatasetEditingStatusVO status = new DatasetEditingStatusVO();
    status.setIsEditing(false);
    when(dataSetControllerZuul.getEditingStatus(1L, null)).thenReturn(status);

    validationController.validateDataSetData(1L, true, 5L, null);

    verify(jobControllerZuul, never()).updateJobStatus(any(), any());
    verify(jobProcessControllerZuul, times(2)).save(any());
    verify(validationHelper).executeValidation(eq(1L), any(), eq(true), eq(true), isNull());
  }

  @Test
  public void validateDataSetDataRefusesReleaseJobOfAnotherProvider() {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.IN_PROGRESS, true, null, 3L, 9L));
    when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L)).thenReturn(dataset(3L, 2L));

    assertRefused(1L, true);
  }

  @Test
  public void validateDataSetDataRefusesFinishedReleaseJob() {
    when(jobControllerZuul.findJobById(5L))
        .thenReturn(job(JobStatusEnum.FINISHED, true, null, 3L, 2L));
    when(datasetMetabaseControllerZuul.findDatasetMetabaseById(1L)).thenReturn(dataset(3L, 2L));

    assertRefused(1L, true);
  }

  /**
   * Calls the validation with job 5 and checks it is refused with 409 before any change, and that
   * only the lock this call took is removed.
   */
  private void assertRefused(Long datasetId, boolean released) {
    try {
      validationController.validateDataSetData(datasetId, released, 5L, null);
      Assert.fail("The job should have been refused");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.CONFLICT, e.getStatus());
    }
    Map<String, Object> lockCriteria = new HashMap<>();
    lockCriteria.put("signature", LockSignature.FORCE_EXECUTE_VALIDATION.getValue());
    lockCriteria.put("datasetId", datasetId);
    lockCriteria.put("preparationCode", null);
    verify(lockServiceImpl).removeLockByCriteria(lockCriteria);
    verify(jobControllerZuul, never()).updateJobStatus(any(), any());
    verifyNoInteractions(processControllerZuul, jobProcessControllerZuul);
    verify(validationHelper, never()).deleteLockToReleaseProcess(any(), any());
  }

  private JobVO job(JobStatusEnum status, boolean release, Long datasetId, Long dataflowId,
      Long providerId) {
    JobVO job = new JobVO();
    job.setId(5L);
    job.setJobType(JobTypeEnum.VALIDATION);
    job.setJobStatus(status);
    job.setRelease(release);
    job.setDatasetId(datasetId);
    job.setDataflowId(dataflowId);
    job.setProviderId(providerId);
    job.setCreatorUsername("creator");
    job.setParameters(new HashMap<>());
    return job;
  }

  private DataSetMetabaseVO dataset(Long dataflowId, Long providerId) {
    DataSetMetabaseVO dataset = new DataSetMetabaseVO();
    dataset.setId(1L);
    dataset.setDataflowId(dataflowId);
    dataset.setDataProviderId(providerId);
    return dataset;
  }

  /**
   * Gets the failed validations by id dataset success empty fields test.
   *
   * @return the failed validations by id dataset success empty fields test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getFailedValidationsByIdDatasetSuccessEmptyFieldsTest() throws EEAException {
    when(loadValidationsHelper.getListValidations(Mockito.any(), Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
            .thenReturn(failedValidationsDatasetVO);
    assertEquals("result not equals to expected", failedValidationsDatasetVO, validationController
        .getFailedValidationsByIdDataset(1L, 1, 10, null, false, null, null, "", ""));
  }

  /**
   * Gets the failed validations by id dataset success fields filled test.
   *
   * @return the failed validations by id dataset success fields filled test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getFailedValidationsByIdDatasetSuccessFieldsFilledTest() throws EEAException {
    when(loadValidationsHelper.getListValidations(Mockito.any(), Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
            .thenReturn(failedValidationsDatasetVO);
    assertEquals("result not equals to expected", failedValidationsDatasetVO, validationController
        .getFailedValidationsByIdDataset(1L, 1, 10, "id", true, null, null, "", ""));
  }

  /**
   * Gets the failed validations by id dataset success fields filled desc test.
   *
   * @return the failed validations by id dataset success fields filled desc test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getFailedValidationsByIdDatasetSuccessFieldsFilledDescTest() throws EEAException {
    when(loadValidationsHelper.getListValidations(Mockito.any(), Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
            .thenReturn(failedValidationsDatasetVO);
    assertEquals("result not equals to expected", failedValidationsDatasetVO, validationController
        .getFailedValidationsByIdDataset(1L, 1, 10, "id", false, null, null, "", ""));
  }

  /**
   * Gets the failed validations by id dataset exception test.
   *
   * @return the failed validations by id dataset exception test
   * @throws EEAException the EEA exception
   */
  @Test(expected = ResponseStatusException.class)
  public void getFailedValidationsByIdDatasetExceptionTest() throws EEAException {
    validationController.getFailedValidationsByIdDataset(null, 1, 10, null, false, null, null, "",
        "");
  }

  /**
   * Gets the failed validations by id dataset EEA exception test.
   *
   * @return the failed validations by id dataset EEA exception test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getFailedValidationsByIdDatasetEEAExceptionTest() throws EEAException {
    doThrow(new EEAException()).when(loadValidationsHelper).getListValidations(Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
        Mockito.any());
    assertNull("result is not null", validationController.getFailedValidationsByIdDataset(1L, 1, 10,
        null, false, null, null, "", ""));
  }

  /**
   * Gets the group failed validations test.
   *
   * @return the group failed validations test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getGroupFailedValidationsTest() throws EEAException {
    when(loadValidationsHelper.getListGroupValidations(Mockito.any(), Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
            .thenReturn(failedValidationsDatasetVO);
    assertEquals("result not equals to expected", failedValidationsDatasetVO, validationController
        .getGroupFailedValidationsByIdDataset(1L, null, null, 1, 10, null, "id", false, null, null, "", ""));
  }

  /**
   * Gets the group failed validations by id dataset exception test.
   *
   * @return the group failed validations by id dataset exception test
   * @throws EEAException the EEA exception
   */
  @Test(expected = ResponseStatusException.class)
  public void getGroupFailedValidationsByIdDatasetExceptionTest() throws EEAException {
    try {
      validationController.getGroupFailedValidationsByIdDataset(null, null, null,1, 10, null, null, false, null,
          null, "", "");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
      assertEquals(EEAErrorMessage.DATASET_INCORRECT_ID, e.getReason());
      throw e;
    }
  }

  /**
   * Gets the group failed validations by id dataset EEA exception test.
   *
   * @return the group failed validations by id dataset EEA exception test
   * @throws EEAException the EEA exception
   */
  @Test
  public void getGroupFailedValidationsByIdDatasetEEAExceptionTest() throws EEAException {
    doThrow(new EEAException()).when(loadValidationsHelper).getListGroupValidations(Mockito.any(),
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
        Mockito.any(), Mockito.any());
    assertNull("result is not null", validationController.getGroupFailedValidationsByIdDataset(1L, null, null,
        1, 10, null, null, false, null, null, "", ""));
  }

  @Test
  public void restartTaskTest() {
    doNothing().when(validationHelper).updateTaskStatus(anyLong(), any(ProcessStatusEnum.class));
    validationController.restartTask(Long.valueOf(1));
    verify(validationHelper).updateTaskStatus(anyLong(), any(ProcessStatusEnum.class));
  }

  @Test
  public void listInProgressValidationTasksForAdminTest() {
    List<BigInteger> tasks = Arrays.asList(BigInteger.valueOf(15L), BigInteger.valueOf(16L));
    when(validationHelper.getInProgressValidationTasksThatExceedTime(180L)).thenReturn(tasks);
    assertEquals(tasks, validationController.listInProgressValidationTasksForAdmin(180L));
  }

}
