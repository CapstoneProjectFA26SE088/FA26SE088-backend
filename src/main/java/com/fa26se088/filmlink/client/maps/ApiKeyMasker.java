package com.fa26se088.filmlink.client.maps;

import java.util.regex.Pattern;

/** Che API key trong URL / thông điệp lỗi trước khi ghi log (NFR-PRI-04). */
final class ApiKeyMasker {

  /** {@code api_key=...} của Goong và {@code key=...} của Google. */
  private static final Pattern KEY_PARAM = Pattern.compile("(?i)\\b((?:api_)?key=)[^&\\s\"'<>]+");

  private ApiKeyMasker() {}

  static String mask(String text) {
    return text == null ? null : KEY_PARAM.matcher(text).replaceAll("$1***");
  }
}
