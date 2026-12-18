package org.eea.dataset.service.file;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.eea.dataset.exception.ZipLimitExceededException;

/**
 * A {@link ZipInputStream} that stops reading an uploaded ZIP file when it has too many entries or
 * unzips to too many bytes (ZIP bomb protection).
 *
 * <p>
 * The bytes are counted as they are unzipped, because the sizes declared in the ZIP file itself are
 * set by the uploader and are often missing. Entries that the caller skips are counted too, because
 * {@link #closeEntry()} unzips them to reach the next entry. Once a limit is hit, every later read
 * throws the same exception.
 * </p>
 */
public class BoundedZipInputStream extends ZipInputStream {

  /** The bytes in one megabyte, for the messages. */
  private static final long MB = 1024L * 1024L;

  /** The max number of entries. */
  private final int maxEntries;

  /** The max unzipped bytes of one entry. */
  private final long maxEntryBytes;

  /** The max unzipped bytes of all entries. */
  private final long maxTotalBytes;

  /** The entries read so far. */
  private int entries;

  /** The unzipped bytes of the current entry. */
  private long entryBytes;

  /** The unzipped bytes of all entries so far. */
  private long totalBytes;

  /** The limit error, kept so that every later read fails the same way. */
  private ZipLimitExceededException limitExceeded;

  /**
   * Instantiates a new bounded zip input stream.
   *
   * @param in the zipped input
   * @param maxEntries the max number of entries
   * @param maxEntryBytes the max unzipped bytes of one entry
   * @param maxTotalBytes the max unzipped bytes of all entries
   */
  public BoundedZipInputStream(InputStream in, int maxEntries, long maxEntryBytes,
      long maxTotalBytes) {
    super(in);
    if (maxEntries <= 0 || maxEntryBytes <= 0 || maxTotalBytes <= 0) {
      throw new IllegalArgumentException("ZIP limits must be positive");
    }
    this.maxEntries = maxEntries;
    this.maxEntryBytes = maxEntryBytes;
    this.maxTotalBytes = maxTotalBytes;
  }

  /**
   * Gets the next entry. Unzipping the rest of the previous entry counts towards the limits.
   *
   * @return the next entry, or null at the end of the ZIP file
   * @throws IOException if a limit is exceeded or the ZIP file cannot be read
   */
  @Override
  public ZipEntry getNextEntry() throws IOException {
    checkNotExceeded();
    ZipEntry entry = super.getNextEntry();
    if (entry != null) {
      entries++;
      if (entries > maxEntries) {
        fail("The ZIP file has more than " + maxEntries + " files");
      }
      entryBytes = 0;
    }
    return entry;
  }

  /**
   * Reads unzipped bytes of the current entry and counts them.
   *
   * @param b the buffer
   * @param off the offset
   * @param len the max bytes to read
   * @return the bytes read, or -1 at the end of the entry
   * @throws IOException if a limit is exceeded or the ZIP file cannot be read
   */
  @Override
  public int read(byte[] b, int off, int len) throws IOException {
    checkNotExceeded();
    int read = super.read(b, off, len);
    if (read > 0) {
      entryBytes += read;
      totalBytes += read;
      if (entryBytes > maxEntryBytes) {
        fail("A file in the ZIP file is larger than " + toSize(maxEntryBytes) + " once unzipped");
      }
      if (totalBytes > maxTotalBytes) {
        fail("The ZIP file is larger than " + toSize(maxTotalBytes) + " once unzipped");
      }
    }
    return read;
  }

  /**
   * Throws the limit error again if a limit was already exceeded.
   *
   * @throws ZipLimitExceededException the zip limit exceeded exception
   */
  private void checkNotExceeded() throws ZipLimitExceededException {
    if (limitExceeded != null) {
      throw limitExceeded;
    }
  }

  /**
   * Records and throws the limit error.
   *
   * @param message the message
   * @throws ZipLimitExceededException always
   */
  private void fail(String message) throws ZipLimitExceededException {
    limitExceeded = new ZipLimitExceededException(message);
    throw limitExceeded;
  }

  /**
   * A limit as text for the messages: whole megabytes, or bytes below one megabyte.
   *
   * @param bytes the bytes
   * @return the size as text
   */
  private static String toSize(long bytes) {
    return bytes >= MB ? bytes / MB + " MB" : bytes + " bytes";
  }
}
