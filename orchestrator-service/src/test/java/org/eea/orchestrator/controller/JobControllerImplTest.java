package org.eea.orchestrator.controller;

import org.eea.interfaces.controller.dataflow.DataFlowController.DataFlowControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.recordstore.ProcessController.ProcessControllerZuul;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.security.jwt.utils.EntityAccessService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.dataset.enums.DatasetTypeEnum;
import org.eea.interfaces.vo.orchestrator.JobCanceledValidationTaskVO;
import org.eea.interfaces.vo.orchestrator.JobHistoryVO;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.orchestrator.enums.JobTypeEnum;
import org.eea.interfaces.vo.orchestrator.JobCanceledValidationTasksVO;
import org.eea.orchestrator.service.JobHistoryService;
import org.eea.orchestrator.service.JobService;
import org.eea.orchestrator.service.impl.JobProcessServiceImpl;
import org.eea.orchestrator.utils.JobUtils;
import org.eea.security.jwt.utils.EeaUserDetails;
import org.eea.thread.ThreadPropertiesManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class JobControllerImplTest {

    @InjectMocks
    private JobControllerImpl jobController;

    @Mock
    private JobService jobService;

    @Mock
    private JobHistoryService jobHistoryService;

    @Mock
    private JobProcessServiceImpl jobProcessServiceImpl;

    @Mock
    private ProcessControllerZuul processControllerZuul;

    @Mock
    private DataSetMetabaseControllerZuul dataSetMetabaseControllerZuul;

    @Mock
    private DataFlowControllerZuul dataFlowControllerZuul;

    @Mock
    private SecurityContext securityContext;

    @Mock
    private Authentication authentication;

    @Mock
    private JobUtils jobUtils;

    @Mock
    private UserManagementControllerZull userManagementControllerZull;

    @Mock
    private EntityAccessService entityAccessService;

    private static final Long JOB_ID = 1L;

    @Before
    public void setUp() {
        ThreadPropertiesManager.setVariable("user", "user");

        Set<String> roles = new HashSet<>();
        UserDetails userDetails = EeaUserDetails.create("user", roles);

        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());

        Map<String, String> details = new HashMap<>();
        details.put("userId", "user");
        auth.setDetails(details);

        SecurityContextHolder.getContext().setAuthentication(auth);
    }


    @Test
    public void testAddValidationPreparationJob_jobCreated() {

        final Long datasetId = 12345L;
        final Long dataflowId = 1414L;
        final Long providerId = 57L;
        final boolean released = false;
        final boolean createParquetWithSQL = false;
        final String validateAsProviderCode = "57";
        final String preparationCode = "EPEIRUS";
        final String dataflowName = "SNR3";
        final String datasetName = "TEST";
        final Long jobId = 1234L;
        final Map<String, String> authenticationDetails = new HashMap<>();
        authenticationDetails.put("user", "testUser");

        final DataSetMetabaseVO dataSetMetabaseVOMock = new DataSetMetabaseVO();
        dataSetMetabaseVOMock.setId(datasetId);
        dataSetMetabaseVOMock.setDataflowId(dataflowId);
        dataSetMetabaseVOMock.setDataProviderId(providerId);
        dataSetMetabaseVOMock.setDatasetTypeEnum(DatasetTypeEnum.PREPARATION);
        dataSetMetabaseVOMock.setDataSetName(datasetName);


        when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId)).thenReturn(dataSetMetabaseVOMock);
        when(dataFlowControllerZuul.findDataflowNameById(dataSetMetabaseVOMock.getDataflowId())).thenReturn(dataflowName);
        when(jobService.checkEligibilityOfPreparationJob(JobTypeEnum.VALIDATION.toString(), datasetId, preparationCode)).thenReturn(JobStatusEnum.IN_PROGRESS);
        when(jobService.addJob(
                Mockito.eq(dataflowId),
                Mockito.eq(providerId),
                Mockito.eq(datasetId),
                Mockito.any(),
                Mockito.eq(JobTypeEnum.VALIDATION),
                Mockito.eq(JobStatusEnum.IN_PROGRESS),
                Mockito.eq(released),
                Mockito.eq(null),
                Mockito.eq(dataflowName),
                Mockito.eq(datasetName),
                Mockito.eq(preparationCode)))
                .thenReturn(jobId);

        final Long actualResult = jobController.addValidationJob(datasetId, dataflowId, providerId, released, createParquetWithSQL, validateAsProviderCode, preparationCode);

        verify(dataSetMetabaseControllerZuul).findDatasetMetabaseById(datasetId);
        verify(dataFlowControllerZuul).findDataflowNameById(dataflowId);
        verify(jobService).checkEligibilityOfPreparationJob(JobTypeEnum.VALIDATION.toString(), datasetId, preparationCode);
        verify(jobService).addJob(
                Mockito.eq(dataflowId),
                Mockito.eq(providerId),
                Mockito.eq(datasetId),
                Mockito.any(),
                Mockito.eq(JobTypeEnum.VALIDATION),
                Mockito.eq(JobStatusEnum.IN_PROGRESS),
                Mockito.eq(released),
                Mockito.eq(null),
                Mockito.eq(dataflowName),
                Mockito.eq(datasetName),
                Mockito.eq(preparationCode));
        verifyNoMoreInteractions(jobService);

        assertNotNull(actualResult);
        assertEquals(jobId, actualResult);
    }


    @Test(expected = ResponseStatusException.class)
    public void testAddValidationPreparationJob_JobRefused() {

        Long datasetId = 12345L;
        Long dataflowId = 1414L;
        Long providerId = 57L;
        boolean released = false;
        boolean createParquetWithSQL = false;
        String validateAsProviderCode = "57";
        String preparationCode = "EPEIRUS";
        String dataflowName = "SNR3";
        String datasetName = "TEST";
        Long jobId = 1234L;

        DataSetMetabaseVO dataset = new DataSetMetabaseVO();
        dataset.setId(datasetId);
        dataset.setDataflowId(dataflowId);
        dataset.setDataProviderId(providerId);
        dataset.setDatasetTypeEnum(DatasetTypeEnum.PREPARATION);
        dataset.setDataSetName(datasetName);

        when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(datasetId))
                .thenReturn(dataset);

        when(dataFlowControllerZuul.findDataflowNameById(dataflowId))
                .thenReturn(dataflowName);

        when(jobService.checkEligibilityOfPreparationJob(
                JobTypeEnum.VALIDATION.toString(), datasetId, preparationCode))
                .thenReturn(JobStatusEnum.REFUSED);

        when(jobService.addJob(
                eq(dataflowId),
                eq(providerId),
                eq(datasetId),
                any(),
                eq(JobTypeEnum.VALIDATION),
                eq(JobStatusEnum.REFUSED),
                eq(released),
                eq(null),
                eq(dataflowName),
                eq(datasetName),
                eq(preparationCode)))
                .thenReturn(jobId);

        jobController.addValidationJob(
                datasetId, dataflowId, providerId,
                released, createParquetWithSQL,
                validateAsProviderCode, preparationCode
        );

        verify(jobService).releaseValidationRefusedNotification(jobId, "user", datasetId);
    }

    @Test
    public void testFindCanceledValidationTasksFromJob() {
        JobVO job = new JobVO();
        job.setId(JOB_ID);
        job.setJobType(JobTypeEnum.VALIDATION);
        when(jobService.findById(JOB_ID)).thenReturn(job);

        when(jobProcessServiceImpl.findProcessesByJobId(JOB_ID)).thenReturn(List.of("process1"));

        List<JobCanceledValidationTaskVO> mutableList = new ArrayList<>();
        mutableList.add(new JobCanceledValidationTaskVO());

        JobCanceledValidationTasksVO canceledResponse = new JobCanceledValidationTasksVO();
        canceledResponse.setTasksList(mutableList);
        canceledResponse.setTotalRecords(1L);
        canceledResponse.setFilteredRecords((long) mutableList.size());
        canceledResponse.setRemainingTasks(0L);

        when(processControllerZuul.findTasksByProcessIdsAndStatus(List.of("process1"), 0, 10))
                .thenReturn(canceledResponse);

        JobCanceledValidationTasksVO result = jobController.findCanceledValidationTasksByJobId(
                JOB_ID, 0, 10, true, "ruleCode"
        );

        assertNotNull(result);
        assertEquals(1, result.getTasksList().size());
        assertEquals(Long.valueOf(1), result.getTotalRecords());
    }

    @Test
    public void testFindCanceledValidationTasksFromHistory() {
        when(jobService.findById(JOB_ID)).thenReturn(null);

        JobHistoryVO history = new JobHistoryVO();
        history.setJobType(JobTypeEnum.VALIDATION);
        when(jobHistoryService.getJobHistory(JOB_ID)).thenReturn(List.of(history));

        when(jobProcessServiceImpl.findProcessesByJobId(JOB_ID)).thenReturn(List.of("p1"));

        JobCanceledValidationTasksVO canceledResponse = new JobCanceledValidationTasksVO(
                Collections.emptyList(), 0L, 0L, 0L
        );
        when(processControllerZuul.findTasksByProcessIdsAndStatus(List.of("p1"), 0, 10))
                .thenReturn(canceledResponse);

        JobCanceledValidationTasksVO result = jobController.findCanceledValidationTasksByJobId(
                JOB_ID, 0, 10, true, "ruleCode"
        );

        assertNotNull(result);
        assertTrue(result.getTasksList().isEmpty());
        assertEquals(Long.valueOf(0), result.getTotalRecords());
    }

    @Test
    public void testJobNotFound() {
        when(jobService.findById(JOB_ID)).thenReturn(null);
        when(jobHistoryService.getJobHistory(JOB_ID)).thenReturn(Collections.emptyList());

        JobCanceledValidationTasksVO result = jobController.findCanceledValidationTasksByJobId(
                JOB_ID, 0, 10, true, "ruleCode"
        );

        assertNotNull(result);
        assertTrue(result.getTasksList().isEmpty());
        assertEquals(Long.valueOf(0), result.getTotalRecords());
    }

    @Test
    public void testInvalidJobType() {
        JobVO job = new JobVO();
        job.setId(JOB_ID);
        job.setJobType(JobTypeEnum.IMPORT);
        when(jobService.findById(JOB_ID)).thenReturn(job);

        JobCanceledValidationTasksVO result = jobController.findCanceledValidationTasksByJobId(
                JOB_ID, 0, 10, true, "ruleCode"
        );

        assertNotNull(result);
        assertTrue(result.getTasksList().isEmpty());
        assertEquals(Long.valueOf(0), result.getTotalRecords());
    }

    @Test
    public void testReleaseJobWithMissingValidationId() {
        JobVO job = new JobVO();
        job.setId(JOB_ID);
        job.setJobType(JobTypeEnum.RELEASE);
        job.setParameters(new HashMap<>()); // no validationJobId
        when(jobService.findById(JOB_ID)).thenReturn(job);

        JobCanceledValidationTasksVO result = jobController.findCanceledValidationTasksByJobId(
                JOB_ID, 0, 10, true, "ruleCode"
        );

        assertNotNull(result);
        assertTrue(result.getTasksList().isEmpty());
        assertEquals(Long.valueOf(0), result.getTotalRecords());
    }

    @Test
    public void testReleaseJobWithValidationId() {
        JobVO job = new JobVO();
        job.setId(JOB_ID);
        job.setJobType(JobTypeEnum.RELEASE);

        Map<String, Object> params = new HashMap<>();
        params.put("validationJobId", 5L);
        job.setParameters(params);

        when(jobService.findById(JOB_ID)).thenReturn(job);
        when(jobProcessServiceImpl.findProcessesByJobId(5L)).thenReturn(List.of("p123"));

        List<JobCanceledValidationTaskVO> mutableList = new ArrayList<>();
        mutableList.add(new JobCanceledValidationTaskVO());

        JobCanceledValidationTasksVO canceledResponse = new JobCanceledValidationTasksVO();
        canceledResponse.setTasksList(mutableList);
        canceledResponse.setTotalRecords(1L);
        canceledResponse.setFilteredRecords((long) mutableList.size());
        canceledResponse.setRemainingTasks(0L);

        when(processControllerZuul.findTasksByProcessIdsAndStatus(List.of("p123"), 0, 10))
                .thenReturn(canceledResponse);

        JobCanceledValidationTasksVO result = jobController.findCanceledValidationTasksByJobId(
                JOB_ID, 0, 10, true, "ruleCode"
        );

        assertNotNull(result);
        assertEquals(1, result.getTasksList().size());
        assertEquals(Long.valueOf(1), result.getTotalRecords());
    }

    private JobVO cancelTestJob(Long dataflowId, Long providerId, Long datasetId) {
        JobVO job = new JobVO();
        job.setId(1L);
        job.setDataflowId(dataflowId);
        job.setProviderId(providerId);
        job.setDatasetId(datasetId);
        return job;
    }

    private DataSetMetabaseVO cancelTestDataset(Long dataflowId, Long providerId) {
        DataSetMetabaseVO dataset = new DataSetMetabaseVO();
        dataset.setDataflowId(dataflowId);
        dataset.setDataProviderId(providerId);
        return dataset;
    }

    @Test
    public void cancelJobOfDatasetTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(cancelTestJob(10L, 5L, 100L));
        jobController.cancelJob(1L, 10L, 100L, null, null);
        verify(jobService).cancelJob(1L, null, null);
    }

    @Test
    public void cancelJobOfDataflowWithoutDatasetTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(cancelTestJob(10L, 5L, null));
        jobController.cancelJob(1L, 10L, null, null, null);
        verify(jobService).cancelJob(1L, null, null);
    }

    @Test
    public void cancelReleaseJobWithDatasetOfSameProviderTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(cancelTestJob(10L, 5L, null));
        when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(100L)).thenReturn(cancelTestDataset(10L, 5L));
        jobController.cancelJob(1L, 10L, 100L, null, true);
        verify(jobService).cancelJob(1L, null, true);
    }

    @Test
    public void cancelReleaseJobWithDatasetOfOtherProviderTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(cancelTestJob(10L, 5L, null));
        when(dataSetMetabaseControllerZuul.findDatasetMetabaseById(100L)).thenReturn(cancelTestDataset(10L, 6L));
        try {
            jobController.cancelJob(1L, 10L, 100L, null, null);
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(403, e.getStatus().value());
        }
        verify(jobService, never()).cancelJob(any(), any(), any());
    }

    @Test
    public void cancelJobOfOtherDataflowTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(cancelTestJob(20L, 5L, 100L));
        try {
            jobController.cancelJob(1L, 10L, null, null, null);
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(403, e.getStatus().value());
        }
        verify(jobService, never()).cancelJob(any(), any(), any());
    }

    @Test
    public void cancelJobOfOtherDatasetTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(cancelTestJob(10L, 5L, 200L));
        try {
            jobController.cancelJob(1L, 10L, 100L, null, null);
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(403, e.getStatus().value());
        }
        verify(jobService, never()).cancelJob(any(), any(), any());
    }

    @Test
    public void cancelJobNotFoundTest() throws Exception {
        when(jobService.findById(1L)).thenReturn(null);
        try {
            jobController.cancelJob(1L, 10L, null, null, null);
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(404, e.getStatus().value());
        }
        verify(jobService, never()).cancelJob(any(), any(), any());
    }

    private void authenticateReleaseUser(String... authorities) {
        List<SimpleGrantedAuthority> granted = new ArrayList<>();
        for (String authority : authorities) {
            granted.add(new SimpleGrantedAuthority(authority));
        }
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken("user", "token", granted);
        Map<String, String> details = new HashMap<>();
        details.put("userId", "user");
        auth.setDetails(details);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    public void addReleaseJobLeadReporterOfProviderTest() {
        authenticateReleaseUser("ROLE_DATASET-101-LEAD_REPORTER");
        when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(10L, 5L)).thenReturn(Arrays.asList(100L, 101L));
        when(jobService.checkEligibilityOfJob(any(), any(), any(), any(), anyBoolean(), any())).thenReturn(JobStatusEnum.QUEUED);
        jobController.addReleaseJob(10L, 5L, false, true, false, false);
        verify(jobService).addJob(eq(10L), eq(5L), isNull(), anyMap(), eq(JobTypeEnum.VALIDATION), eq(JobStatusEnum.QUEUED), eq(true), isNull(), any(), isNull(), isNull());
    }

    @Test
    public void addReleaseJobAdminTest() {
        authenticateReleaseUser("ROLE_ADMIN");
        when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(10L, 5L)).thenReturn(Arrays.asList(100L));
        when(jobService.checkEligibilityOfJob(any(), any(), any(), any(), anyBoolean(), any())).thenReturn(JobStatusEnum.QUEUED);
        jobController.addReleaseJob(10L, 5L, false, true, false, false);
        verify(jobService).addJob(eq(10L), eq(5L), isNull(), anyMap(), eq(JobTypeEnum.VALIDATION), eq(JobStatusEnum.QUEUED), eq(true), isNull(), any(), isNull(), isNull());
    }

    @Test
    public void addReleaseJobLeadReporterOfOtherProviderTest() {
        authenticateReleaseUser("ROLE_DATAFLOW-10-LEAD_REPORTER", "ROLE_DATASET-200-LEAD_REPORTER");
        when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(10L, 5L)).thenReturn(Arrays.asList(100L, 101L));
        when(userManagementControllerZull.getResourcesByUser()).thenReturn(new ArrayList<>());
        try {
            jobController.addReleaseJob(10L, 5L, false, true, false, false);
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(403, e.getStatus().value());
        }
        verify(jobService, never()).checkEligibilityOfJob(any(), any(), any(), any(), anyBoolean(), any());
        verify(jobService, never()).addJob(any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any(), any());
        verify(jobService, never()).releaseReleaseRefusedNotification(any(), any(), any(), any(), any());
    }

    @Test
    public void addReleaseJobNoDatasetsTest() {
        authenticateReleaseUser("ROLE_DATAFLOW-10-LEAD_REPORTER");
        when(dataSetMetabaseControllerZuul.getDatasetIdsByDataflowIdAndDataProviderId(10L, 5L)).thenReturn(new ArrayList<>());
        try {
            jobController.addReleaseJob(10L, 5L, false, true, false, false);
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(403, e.getStatus().value());
        }
        verify(jobService, never()).addJob(any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any(), any());
    }

    private JobVO stuckImportJob(String creator) {
        JobVO job = new JobVO();
        job.setId(1L);
        job.setJobType(JobTypeEnum.IMPORT);
        job.setJobStatus(JobStatusEnum.QUEUED);
        job.setCreatorUsername(creator);
        return job;
    }

    @Test
    public void handleStuckImportJobByCreatorTest() throws Exception {
        authenticateReleaseUser();
        when(jobService.findById(1L)).thenReturn(stuckImportJob("user"));
        jobController.handleStuckImportJob(1L, "error");
        verify(jobService).updateJobStatus(1L, JobStatusEnum.FAILED);
    }

    @Test
    public void handleStuckImportJobByAdminTest() throws Exception {
        authenticateReleaseUser("ROLE_ADMIN");
        when(jobService.findById(1L)).thenReturn(stuckImportJob("other"));
        jobController.handleStuckImportJob(1L, "error");
        verify(jobService).updateJobStatus(1L, JobStatusEnum.FAILED);
    }

    @Test
    public void handleStuckImportJobOfOtherUserTest() throws Exception {
        authenticateReleaseUser("ROLE_DATAFLOW-10-DATA_CUSTODIAN");
        when(jobService.findById(1L)).thenReturn(stuckImportJob("other"));
        try {
            jobController.handleStuckImportJob(1L, "error");
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(403, e.getStatus().value());
        }
        verify(jobService, never()).updateJobStatus(any(), any());
        verify(jobService, never()).updateJobInfo(any(), any(), any(), any());
    }

    @Test
    public void handleStuckImportJobNotFoundTest() throws Exception {
        authenticateReleaseUser();
        when(jobService.findById(1L)).thenReturn(null);
        try {
            jobController.handleStuckImportJob(1L, "error");
            fail();
        } catch (ResponseStatusException e) {
            assertEquals(404, e.getStatus().value());
        }
        verify(jobService, never()).updateJobStatus(any(), any());
    }
}
