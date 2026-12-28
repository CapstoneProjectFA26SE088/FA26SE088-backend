package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.service.ai.impl.ImageAnalysisResultParser.ParsedResult;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC40, BR-67: kiểm kết quả LLM vision trả về (lớp thuần). */
class ImageAnalysisResultParserTest {

  private static final Map<String, Long> STOCKS =
      Map.of(
          ImageAnalysisResultParser.normalizeName("Kodak Portra 400"), 1L,
          ImageAnalysisResultParser.normalizeName("Kodak Ektar 100"), 2L);

  @Test
  @DisplayName("Func109-UTCID01 parse valid JSON returns stock id, 3-digit confidence, tags, text")
  void parse_valid() {
    Optional<ParsedResult> result =
        ImageAnalysisResultParser.parse(
            "{\"filmStock\":\"Kodak Portra 400\",\"confidence\":0.8765,"
                + "\"styleTags\":[\"portrait\",\"warm-tone\"],\"description\":\"Chân dung nắng chiều.\"}",
            STOCKS);

    assertThat(result).isPresent();
    assertThat(result.get().filmStockId()).isEqualTo(1L);
    assertThat(result.get().confidence()).isEqualByComparingTo(new BigDecimal("0.877"));
    assertThat(result.get().styleTags()).containsExactly("portrait", "warm-tone");
    assertThat(result.get().description()).isEqualTo("Chân dung nắng chiều.");
  }

  @Test
  @DisplayName("Func109-UTCID02 parse unknown stock gives no stock; unknown tags are dropped")
  void parse_unknownStockAndTags() {
    ParsedResult result =
        ImageAnalysisResultParser.parse(
                "{\"filmStock\":\"Agfa Vista 9999\",\"confidence\":0.95,"
                    + "\"styleTags\":[\"selfie\",\"PORTRAIT\",\"portrait\",3,\"night\"]}",
                STOCKS)
            .orElseThrow();

    assertThat(result.filmStockId()).isNull();
    assertThat(result.confidence()).isNull();
    assertThat(result.styleTags()).containsExactly("portrait", "night");
    assertThat(result.description()).isNull();
  }

  @Test
  @DisplayName("Func109-UTCID03 parse matches stock ignoring case and clamps confidence to 0..1")
  void parse_caseInsensitiveAndClamp() {
    ParsedResult high =
        ImageAnalysisResultParser.parse(
                "{\"filmStock\":\"  kodak   ektar 100 \",\"confidence\":7}", STOCKS)
            .orElseThrow();
    ParsedResult low =
        ImageAnalysisResultParser.parse(
                "{\"filmStock\":\"Kodak Ektar 100\",\"confidence\":-2}", STOCKS)
            .orElseThrow();

    assertThat(high.filmStockId()).isEqualTo(2L);
    assertThat(high.confidence()).isEqualByComparingTo(BigDecimal.ONE);
    assertThat(low.confidence()).isEqualByComparingTo(BigDecimal.ZERO);
    assertThat(high.styleTags()).isEmpty();
  }

  @Test
  @DisplayName("Func109-UTCID04 parse null stock (not a film photo) still keeps style tags")
  void parse_notFilmPhoto() {
    ParsedResult result =
        ImageAnalysisResultParser.parse(
                "{\"filmStock\":null,\"confidence\":0,\"styleTags\":[\"street\"]}", STOCKS)
            .orElseThrow();

    assertThat(result.filmStockId()).isNull();
    assertThat(result.confidence()).isNull();
    assertThat(result.styleTags()).containsExactly("street");
  }

  @Test
  @DisplayName("Func109-UTCID05 parse keeps max 5 tags, cuts text to 200 chars, strips code fence")
  void parse_limits() {
    String longText = "ả".repeat(250);
    ParsedResult result =
        ImageAnalysisResultParser.parse(
                "```json\n{\"styleTags\":[\"portrait\",\"street\",\"landscape\",\"night\","
                    + "\"grainy\",\"pastel\",\"vintage\"],\"description\":\""
                    + longText
                    + "\"}\n```",
                STOCKS)
            .orElseThrow();

    assertThat(result.styleTags())
        .containsExactly("portrait", "street", "landscape", "night", "grainy");
    assertThat(result.description().codePointCount(0, result.description().length()))
        .isEqualTo(ImageAnalysisResultParser.DESCRIPTION_MAX);
  }

  @Test
  @DisplayName("Func109-UTCID06 parse broken JSON, array, blank or null returns empty")
  void parse_invalid() {
    assertThat(ImageAnalysisResultParser.parse("not json", STOCKS)).isEmpty();
    assertThat(ImageAnalysisResultParser.parse("[1,2]", STOCKS)).isEmpty();
    assertThat(ImageAnalysisResultParser.parse("  ", STOCKS)).isEmpty();
    assertThat(ImageAnalysisResultParser.parse(null, STOCKS)).isEmpty();
  }

  @Test
  @DisplayName("Func109-UTCID07 parse non-numeric confidence of a known stock gives 0.000")
  void parse_nonNumericConfidenceIsZero() {
    ParsedResult result =
        ImageAnalysisResultParser.parse(
                "{\"filmStock\":\"Kodak Portra 400\",\"confidence\":\"high\"}", STOCKS)
            .orElseThrow();

    assertThat(result.filmStockId()).isEqualTo(1L);
    assertThat(result.confidence()).isEqualByComparingTo(BigDecimal.ZERO);
    assertThat(result.confidence().scale()).isEqualTo(3);
  }

  @Test
  @DisplayName("Func109-UTCID08 parse keeps a description of exactly 200 chars unchanged")
  void parse_descriptionOfExactly200CharsIsKept() {
    String text = "ả".repeat(ImageAnalysisResultParser.DESCRIPTION_MAX);

    ParsedResult result =
        ImageAnalysisResultParser.parse("{\"description\":\"" + text + "\"}", STOCKS)
            .orElseThrow();

    assertThat(result.description()).isEqualTo(text);
  }

  @Test
  @DisplayName("Func109-UTCID09 parse blank description returns null description")
  void parse_blankDescriptionIsNull() {
    ParsedResult result =
        ImageAnalysisResultParser.parse("{\"description\":\"   \"}", STOCKS).orElseThrow();

    assertThat(result.description()).isNull();
  }

  @Test
  @DisplayName("Func109-UTCID10 parse empty object returns a result with no data")
  void parse_emptyObject() {
    ParsedResult result = ImageAnalysisResultParser.parse("{}", STOCKS).orElseThrow();

    assertThat(result.filmStockId()).isNull();
    assertThat(result.confidence()).isNull();
    assertThat(result.styleTags()).isEmpty();
    assertThat(result.description()).isNull();
  }

  @Test
  @DisplayName("Func109-UTCID11 parse duplicates do not use up the 5-tag limit")
  void parse_duplicateTagsAreCountedOnce() {
    ParsedResult result =
        ImageAnalysisResultParser.parse(
                "{\"styleTags\":[\"night\",\"Night\",\"street\",\"grainy\",\"street\","
                    + "\"pastel\",\"vintage\"]}",
                STOCKS)
            .orElseThrow();

    assertThat(result.styleTags())
        .containsExactly("night", "street", "grainy", "pastel", "vintage");
  }
}
