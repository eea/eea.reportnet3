package org.eea.dataset.service.file;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.commons.io.IOUtils;
import org.eea.dataset.exception.ZipLimitExceededException;
import org.junit.Test;

/**
 * Tests of {@link BoundedZipInputStream} (VG-049, VG-050).
 */
public class BoundedZipInputStreamTest {

  @Test
  public void readsZipWithinLimitsTest() throws IOException {
    byte[] zipFile = zip("a.csv", bytes(500), "b.csv", bytes(500));

    try (ZipInputStream zip = bounded(zipFile, 2, 500, 1000)) {
      assertEquals("a.csv", zip.getNextEntry().getName());
      assertArrayEquals(bytes(500), IOUtils.toByteArray(zip));
      assertEquals("b.csv", zip.getNextEntry().getName());
      assertArrayEquals(bytes(500), IOUtils.toByteArray(zip));
      assertNull(zip.getNextEntry());
    }
  }

  @Test(expected = ZipLimitExceededException.class)
  public void entryOverLimitThrowsTest() throws IOException {
    try (ZipInputStream zip = bounded(zip("a.csv", bytes(501)), 10, 500, 10000)) {
      zip.getNextEntry();
      IOUtils.toByteArray(zip);
    }
  }

  @Test(expected = ZipLimitExceededException.class)
  public void totalOverLimitThrowsTest() throws IOException {
    try (ZipInputStream zip = bounded(zip("a.csv", bytes(600), "b.csv", bytes(600)), 10, 1000, 1000)) {
      zip.getNextEntry();
      IOUtils.toByteArray(zip);
      zip.getNextEntry();
      IOUtils.toByteArray(zip);
    }
  }

  @Test(expected = ZipLimitExceededException.class)
  public void tooManyEntriesThrowsTest() throws IOException {
    try (ZipInputStream zip = bounded(zip("a.csv", bytes(1), "b.csv", bytes(1)), 1, 1000, 1000)) {
      zip.getNextEntry();
      zip.getNextEntry();
    }
  }

  /** Entries the caller skips are unzipped by getNextEntry() and count towards the total. */
  @Test(expected = ZipLimitExceededException.class)
  public void skippedEntryCountsTowardsTotalTest() throws IOException {
    try (ZipInputStream zip = bounded(zip("a.pdf", bytes(2000), "b.csv", bytes(1)), 10, 10000, 1000)) {
      zip.getNextEntry();
      zip.getNextEntry();
    }
  }

  /** A caller that catches and logs the limit error still cannot read on. */
  @Test
  public void keepsFailingAfterLimitTest() throws IOException {
    try (ZipInputStream zip = bounded(zip("a.csv", bytes(2000), "b.csv", bytes(1)), 10, 1000, 10000)) {
      zip.getNextEntry();
      ZipLimitExceededException first = null;
      try {
        IOUtils.toByteArray(zip);
        fail("limit not applied");
      } catch (ZipLimitExceededException e) {
        first = e;
      }
      try {
        zip.getNextEntry();
        fail("limit not applied on the next entry");
      } catch (ZipLimitExceededException e) {
        assertSame(first, e);
      }
    }
  }

  @Test(expected = IllegalArgumentException.class)
  public void zeroLimitIsRefusedTest() {
    new BoundedZipInputStream(new ByteArrayInputStream(new byte[0]), 0, 1, 1);
  }

  private static ZipInputStream bounded(byte[] zipFile, int maxEntries, long maxEntryBytes,
      long maxTotalBytes) {
    return new BoundedZipInputStream(new ByteArrayInputStream(zipFile), maxEntries, maxEntryBytes,
        maxTotalBytes);
  }

  /** Builds a ZIP file from pairs of entry name and content. */
  static byte[] zip(Object... namesAndContents) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      for (int i = 0; i < namesAndContents.length; i += 2) {
        zip.putNextEntry(new ZipEntry((String) namesAndContents[i]));
        zip.write((byte[]) namesAndContents[i + 1]);
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  /** Highly compressible content of the given size, like a ZIP bomb. */
  static byte[] bytes(int size) {
    byte[] content = new byte[size];
    Arrays.fill(content, (byte) 'A');
    return content;
  }
}
