package org.eea.dataset.exception;

import java.io.IOException;

/**
 * Thrown when an uploaded ZIP file has more entries, or unzips to more bytes, than allowed.
 */
public class ZipLimitExceededException extends IOException {

  /** The Constant serialVersionUID. */
  private static final long serialVersionUID = 4791436228130511872L;

  /**
   * Instantiates a new zip limit exceeded exception.
   *
   * @param message the message
   */
  public ZipLimitExceededException(String message) {
    super(message);
  }
}
