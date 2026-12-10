package com.fa26se088.filmlink.mapper.ai;

import com.fa26se088.filmlink.dto.ai.response.ColorBalanceResponse;
import com.fa26se088.filmlink.dto.ai.response.NegativeConversionResponse;
import com.fa26se088.filmlink.entity.ai.NegativeConversion;
import com.fa26se088.filmlink.entity.ai.enums.ColorBalanceSource;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Chuyển {@link NegativeConversion} sang DTO (UC78). Viết tay, không MapStruct. */
@Component
public class NegativeConversionMapper {

  /** Key của jsonb {@code suggested_balance} / {@code saved_balance}. */
  public static final String TEMPERATURE = "temperature";

  public static final String TINT = "tint";
  public static final String EXPLANATION = "explanation";

  /** MSG29: gợi ý AI không khả dụng, đã dùng cân bằng trắng tự động. */
  public static final String MSG29 = "MSG29";

  /**
   * @param neutralUrl link ký của ảnh trung tính, {@code null} nếu không còn / đã hết hạn
   * @param suggestedUrl link ký của ảnh đã áp gợi ý, {@code null} như trên
   * @param savedUrl link ký của bản đã lưu, {@code null} nếu chưa lưu
   */
  public NegativeConversionResponse toResponse(
      NegativeConversion conversion, String neutralUrl, String suggestedUrl, String savedUrl) {
    return new NegativeConversionResponse(
        conversion.getId(),
        conversion.getFilmType().name(),
        conversion.getFrameDetected(),
        conversion.getWidth().intValue(),
        conversion.getHeight().intValue(),
        neutralUrl,
        suggestedUrl,
        conversion.getInvertedSha256(),
        toBalance(conversion.getSuggestedBalance()),
        conversion.getBalanceSource().name(),
        conversion.getBalanceSource() == ColorBalanceSource.AUTO_WHITE_BALANCE ? MSG29 : null,
        conversion.getExpiresAt(),
        conversion.getSavedAt(),
        savedUrl,
        conversion.getSavedSha256(),
        toBalance(conversion.getSavedBalance()));
  }

  private static ColorBalanceResponse toBalance(Map<String, Object> json) {
    if (json == null) {
      return null;
    }
    Object explanation = json.get(EXPLANATION);
    return new ColorBalanceResponse(
        intOrZero(json.get(TEMPERATURE)),
        intOrZero(json.get(TINT)),
        explanation instanceof String text ? text : null);
  }

  private static Integer intOrZero(Object value) {
    return value instanceof Number number ? number.intValue() : 0;
  }
}
