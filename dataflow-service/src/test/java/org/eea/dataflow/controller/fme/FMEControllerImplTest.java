package org.eea.dataflow.controller.fme;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.times;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.eea.dataflow.integration.executor.fme.service.FMECommunicationService;
import org.eea.dataflow.integration.utils.StreamingUtil;
import org.eea.dataflow.persistence.domain.FMEJob;
import org.eea.dataflow.service.IntegrationService;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.exception.EEAForbiddenException;
import org.eea.exception.EEAUnauthorizedException;
import org.eea.interfaces.vo.integration.fme.FMEOperationInfoVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.lock.service.LockService;
import org.eea.utils.LiteralConstants;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RunWith(MockitoJUnitRunner.class)
public class FMEControllerImplTest {

  @InjectMocks
  private FMEControllerImpl fmeControllerImpl;

  @Mock
  private FMECommunicationService fmeCommunicationService;

  @Mock
  private IntegrationService integrationService;

  @Mock
  private LockService lockService;

  @Mock
  private StreamingUtil streamingUtil;

  private SecurityContext securityContext;

  private Authentication authentication;



  @Before
  public void initMocks() {
    authentication = Mockito.mock(Authentication.class);
    securityContext = Mockito.mock(SecurityContext.class);
    securityContext.setAuthentication(authentication);
    SecurityContextHolder.setContext(securityContext);
    MockitoAnnotations.openMocks(this);
  }

  @Test
  public void findRepositoriesTest() {
    Mockito.when(fmeCommunicationService.findRepository(Mockito.anyLong())).thenReturn(null);
    fmeControllerImpl.findRepositories(1L);
    Mockito.verify(fmeCommunicationService, times(1)).findRepository(Mockito.anyLong());
  }

  @Test
  public void findItemsTest() {
    Mockito.when(fmeCommunicationService.findItems(Mockito.anyString(), Mockito.anyLong()))
        .thenReturn(null);
    fmeControllerImpl.findItems(1L, "repository");
    Mockito.verify(fmeCommunicationService, times(1)).findItems(Mockito.anyString(),
        Mockito.anyLong());
  }

  @Test
  public void operationFinishedTest() throws EEAException {
    FMEOperationInfoVO fmeOperationInfoVO = new FMEOperationInfoVO();
    fmeOperationInfoVO.setApiKey("sampleApiKey");
    fmeOperationInfoVO.setRn3JobId(1L);
    fmeOperationInfoVO.setStatusNumber(1L);
    fmeOperationInfoVO.setDatasetId(1L);
    Mockito.when(
        fmeCommunicationService.authenticateAndAuthorize(Mockito.anyString(), Mockito.anyLong()))
        .thenReturn(jobOfDataset(1L));
    Mockito.doNothing().when(fmeCommunicationService).releaseNotifications(Mockito.any(),
        Mockito.anyLong(), Mockito.anyBoolean());
    Mockito.doNothing().when(fmeCommunicationService).updateJobStatus(Mockito.any(),
        Mockito.anyLong());
    fmeControllerImpl.operationFinished(fmeOperationInfoVO);
    Mockito.verify(fmeCommunicationService, times(1)).updateJobStatus(Mockito.any(),
        Mockito.anyLong());
    Mockito.verify(lockService, times(1)).removeLockByCriteria(integrationLockOfDataset(1L));
    Mockito.verify(integrationService, times(1)).releaseLocks(1L);
  }

  @Test(expected = ResponseStatusException.class)
  public void operationFinishedForbiddenTest() throws EEAException {
    FMEOperationInfoVO fmeOperationInfoVO = new FMEOperationInfoVO();
    fmeOperationInfoVO.setApiKey("sampleApiKey");
    fmeOperationInfoVO.setRn3JobId(1L);
    fmeOperationInfoVO.setDatasetId(1L);
    Mockito.when(
        fmeCommunicationService.authenticateAndAuthorize(Mockito.anyString(), Mockito.anyLong()))
        .thenThrow(new EEAForbiddenException(EEAErrorMessage.FORBIDDEN));
    try {
      fmeControllerImpl.operationFinished(fmeOperationInfoVO);
    } catch (ResponseStatusException e) {
      Assert.assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
      verifyNoLockReleased();
      throw e;
    }
  }

  @Test(expected = ResponseStatusException.class)
  public void operationFinishedUnauthorizedTest() throws EEAException {
    FMEOperationInfoVO fmeOperationInfoVO = new FMEOperationInfoVO();
    fmeOperationInfoVO.setApiKey("sampleApiKey");
    fmeOperationInfoVO.setRn3JobId(1L);
    fmeOperationInfoVO.setDatasetId(1L);
    Mockito
        .when(fmeCommunicationService.authenticateAndAuthorize(Mockito.anyString(),
            Mockito.anyLong()))
        .thenThrow(new EEAUnauthorizedException(EEAErrorMessage.UNAUTHORIZED));
    try {
      fmeControllerImpl.operationFinished(fmeOperationInfoVO);
    } catch (ResponseStatusException e) {
      Assert.assertEquals(HttpStatus.UNAUTHORIZED, e.getStatus());
      verifyNoLockReleased();
      throw e;
    }
  }
  
  /**
   * Download export file test: a plain export file name is downloaded from the ExportFiles folder
   * of the requested dataset, under that name.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadExportFileTest() throws IOException {
    InputStream file = new ByteArrayInputStream(new byte[]{1});
    Mockito.when(fmeCommunicationService.receiveFile(1L, 2L, "20261211103015.xlsx"))
            .thenReturn(file);
    
    ResponseEntity<StreamingResponseBody> response =
            fmeControllerImpl.downloadExportFile(1L, 2L, "20261211103015.xlsx");
    StreamingResponseBody body = response.getBody();
    Assert.assertNotNull(body);
    body.writeTo(new ByteArrayOutputStream());
    
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals("attachment; filename=20261211103015.xlsx",
            response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
    Mockito.verify(streamingUtil).copy(Mockito.eq(file), Mockito.any());
  }
  
  /**
   * Download export file copy error test: an error while streaming the file is passed on and the
   * file from FME is still closed.
   *
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Test
  public void downloadExportFileCopyErrorTest() throws IOException {
    InputStream file = Mockito.mock(InputStream.class);
    Mockito.when(fmeCommunicationService.receiveFile(1L, 2L, "20261211103015.xlsx"))
            .thenReturn(file);
    Mockito.doThrow(new IOException("broken pipe")).when(streamingUtil).copy(Mockito.eq(file),
            Mockito.any());
    
    ResponseEntity<StreamingResponseBody> response =
            fmeControllerImpl.downloadExportFile(1L, 2L, "20261211103015.xlsx");
    StreamingResponseBody body = response.getBody();
    Assert.assertNotNull(body);
    try {
      body.writeTo(new ByteArrayOutputStream());
      Assert.fail("IOException expected");
    } catch (IOException e) {
      assertEquals("broken pipe", e.getMessage());
    }
    Mockito.verify(file).close();
  }
  
  /**
   * Download export file of a design dataset test: without provider the name is passed on as is.
   */
  @Test
  public void downloadExportFileDesignTest() {
    assertEquals(HttpStatus.OK,
            fmeControllerImpl.downloadExportFile(1L, null, "20261211103015.csv").getStatusCode());
  }
  
  /**
   * Download export file traversal test (VG-041): a name that is not a plain file name (parent
   * folders, sub folders, absolute paths, "." or "..", blank) is refused with 400 before anything is
   * asked from FME, so the path cannot leave the ExportFiles folder of the authorized dataset.
   */
  @Test
  public void downloadExportFileTraversalTest() {
    String[] refused = {"../../../57/13/ExportFiles/20261211103015.xlsx",
            "..\\..\\..\\57\\13\\ExportFiles\\20261211103015.xlsx", "../20261211103015.xlsx",
            "sub/20261211103015.xlsx", "/57/13/ExportFiles/20261211103015.xlsx",
            "20261211103015.xlsx/..", "..", ".", "", " "};
    for (String fileName : refused) {
      try {
        fmeControllerImpl.downloadExportFile(1L, 2L, fileName);
        Assert.fail("File name not refused: " + fileName);
      } catch (ResponseStatusException e) {
        assertEquals(fileName, HttpStatus.BAD_REQUEST, e.getStatus());
        assertEquals(fileName, "Invalid file name", e.getReason());
      }
    }
    Mockito.verifyNoInteractions(fmeCommunicationService);
  }
  
  /**
   * Download export file name with dots test: dots inside a plain file name are allowed.
   */
  @Test
  public void downloadExportFileNameWithDotsTest() {
    assertEquals(HttpStatus.OK,
            fmeControllerImpl.downloadExportFile(1L, 2L, "export..v2.xlsx").getStatusCode());
  }

  @Test
  public void updateJobStatusByIdTest() {
    fmeControllerImpl.updateJobStatusById(0L, 0L);
    Mockito.verify(fmeCommunicationService, times(1)).updateJobStatusById(Mockito.any(),
        Mockito.any());
  }

  /**
   * Callback with a valid key but the dataset of another job is refused and releases nothing.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void operationFinishedOtherDatasetForbiddenTest() throws EEAException {
    FMEOperationInfoVO fmeOperationInfoVO = new FMEOperationInfoVO();
    fmeOperationInfoVO.setApiKey("sampleApiKey");
    fmeOperationInfoVO.setRn3JobId(1L);
    fmeOperationInfoVO.setStatusNumber(0L);
    fmeOperationInfoVO.setDatasetId(2L);
    Mockito.when(
        fmeCommunicationService.authenticateAndAuthorize(Mockito.anyString(), Mockito.anyLong()))
        .thenReturn(jobOfDataset(1L));
    try {
      fmeControllerImpl.operationFinished(fmeOperationInfoVO);
      Assert.fail("Expected 403");
    } catch (ResponseStatusException e) {
      Assert.assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }
    Mockito.verify(fmeCommunicationService, Mockito.never()).updateJobStatus(Mockito.any(),
        Mockito.anyLong());
    Mockito.verify(fmeCommunicationService, Mockito.never()).releaseNotifications(Mockito.any(),
        Mockito.anyLong(), Mockito.anyBoolean());
    verifyNoLockReleased();
  }

  /**
   * Callback for a job without a dataset is refused and releases nothing.
   *
   * @throws EEAException the EEA exception
   */
  @Test
  public void operationFinishedJobWithoutDatasetForbiddenTest() throws EEAException {
    FMEOperationInfoVO fmeOperationInfoVO = new FMEOperationInfoVO();
    fmeOperationInfoVO.setApiKey("sampleApiKey");
    fmeOperationInfoVO.setRn3JobId(1L);
    fmeOperationInfoVO.setDatasetId(1L);
    Mockito.when(
        fmeCommunicationService.authenticateAndAuthorize(Mockito.anyString(), Mockito.anyLong()))
        .thenReturn(new FMEJob());
    try {
      fmeControllerImpl.operationFinished(fmeOperationInfoVO);
      Assert.fail("Expected 403");
    } catch (ResponseStatusException e) {
      Assert.assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }
    verifyNoLockReleased();
  }

  /**
   * FME job of the given dataset.
   *
   * @param datasetId the dataset id
   * @return the FME job
   */
  private FMEJob jobOfDataset(Long datasetId) {
    FMEJob fmeJob = new FMEJob();
    fmeJob.setDatasetId(datasetId);
    return fmeJob;
  }

  /**
   * Criteria of the external integration lock of a dataset.
   *
   * @param datasetId the dataset id
   * @return the lock criteria
   */
  private Map<String, Object> integrationLockOfDataset(Long datasetId) {
    Map<String, Object> criteria = new HashMap<>();
    criteria.put(LiteralConstants.SIGNATURE,
        LockSignature.EXECUTE_EXTERNAL_INTEGRATION.getValue());
    criteria.put(LiteralConstants.DATASETID, datasetId);
    return criteria;
  }

  /**
   * Verifies that no dataset lock was released.
   */
  private void verifyNoLockReleased() {
    Mockito.verify(lockService, Mockito.never()).removeLockByCriteria(Mockito.any());
    Mockito.verify(integrationService, Mockito.never()).releaseLocks(Mockito.any());
  }
}
