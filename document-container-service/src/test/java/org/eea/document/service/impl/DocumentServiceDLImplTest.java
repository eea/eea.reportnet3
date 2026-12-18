package org.eea.document.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;
import org.eea.datalake.service.S3Helper;
import org.eea.datalake.service.S3Service;
import org.eea.interfaces.controller.dataflow.DataFlowDocumentController.DataFlowDocumentControllerZuul;
import org.eea.interfaces.vo.document.DocumentVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The Class DocumentServiceDLImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class DocumentServiceDLImplTest {

  @Rule
  public TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Mock
  private DataFlowDocumentControllerZuul dataflowController;

  @Mock
  private S3Helper s3Helper;

  @Mock
  private S3Service s3Service;

  @Mock
  private KafkaSenderUtils kafkaSenderUtils;

  private DocumentServiceDLImpl documentServiceDL;

  private File importRoot;

  @Before
  public void init() throws IOException {
    when(s3Helper.getS3Service()).thenReturn(s3Service);
    when(dataflowController.insertDocument(any())).thenReturn(5L);
    importRoot = temporaryFolder.newFolder("sandbox", "import");
    documentServiceDL = new DocumentServiceDLImpl(dataflowController, s3Helper, kafkaSenderUtils);
    ReflectionTestUtils.setField(documentServiceDL, "importPath", importRoot.getPath());
  }

  /** CWE-22: a name with directory parts is stored under its own name, inside the dataflow's folder. */
  @Test
  public void uploadDocumentDLNameWithParentSegmentsStaysInDataflowFolderTest() throws Exception {
    assertStoredAs("../../evil.txt", "evil.txt");
  }

  @Test
  public void uploadDocumentDLNameWithWindowsSeparatorsStaysInDataflowFolderTest() throws Exception {
    assertStoredAs("..\\..\\evil.txt", "evil.txt");
  }

  @Test
  public void uploadDocumentDLPlainNameUnchangedTest() throws Exception {
    assertStoredAs("report.pdf", "report.pdf");
  }

  private void assertStoredAs(String uploadName, String storedName) throws Exception {
    File expected = new File(importRoot, "1/" + storedName);
    // The file only exists during the S3 upload, so its content is read at that moment
    AtomicReference<String> content = new AtomicReference<>();
    doAnswer(call -> {
      content.set(new String(Files.readAllBytes(Paths.get(call.<String>getArgument(1)))));
      return null;
    }).when(s3Helper).uploadFileToBucket(any(), any());
    MockMultipartFile file = new MockMultipartFile("file", uploadName, "text/plain", "content".getBytes());
    DocumentVO documentVO = new DocumentVO();
    documentVO.setDataflowId(1L);

    documentServiceDL.uploadDocumentDL(file.getInputStream(), file, uploadName, documentVO, 7L);

    verify(s3Helper).uploadFileToBucket(any(), eq(expected.getAbsolutePath()));
    assertEquals("content", content.get());
    assertFalse(expected.exists());
  }
}
