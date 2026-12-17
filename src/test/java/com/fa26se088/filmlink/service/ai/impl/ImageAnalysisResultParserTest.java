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
  @DisplayName("B1-11 parser: JSON hợp lệ → id dòng phim, confidence 3 chữ số, tag, mô tả")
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
  @DisplayName("B1-11 parser: tên dòng phim lạ → không gợi ý dòng phim; tag ngoài bộ bị loại")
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
  @DisplayName("B1-11 parser: khớp tên không phân biệt hoa thường; confidence kẹp 0..1")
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
  @DisplayName("B1-11 parser: null dòng phim (ảnh không phải ảnh phim) vẫn giữ style tag")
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
  @DisplayName("B1-11 parser: tối đa 5 tag, mô tả cắt còn 200 ký tự, bỏ khối ```json")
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
  @DisplayName("B1-11 parser: JSON hỏng / không phải object / rỗng → empty")
  void parse_invalid() {
    assertThat(ImageAnalysisResultParser.parse("not json", STOCKS)).isEmpty();
    assertThat(ImageAnalysisResultParser.parse("[1,2]", STOCKS)).isEmpty();
    assertThat(ImageAnalysisResultParser.parse("  ", STOCKS)).isEmpty();
    assertThat(ImageAnalysisResultParser.parse(null, STOCKS)).isEmpty();
  }
}
