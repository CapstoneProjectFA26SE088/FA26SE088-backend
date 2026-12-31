package com.fa26se088.filmlink.service.ai.quality;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.llm.OpenAiLlmClient;
import com.fa26se088.filmlink.client.llm.OpenAiProperties;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.repository.ai.AiInteractionRepository;
import com.fa26se088.filmlink.repository.ai.ScanQualityAssessmentRepository;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityProperties;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityEvaluation.Llm;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * UC57: đo độ chính xác trên bộ ảnh của leader. Bỏ qua khi không có {@code -DscanQuality.evalDir}.
 *
 * <pre>
 * .\\mvnw.cmd test "-Dtest=ScanQualityEvaluationTest" "-DscanQuality.evalDir=D:\\...\\scan-quality-eval"
 * </pre>
 *
 * <p>{@code -DscanQuality.evalLlm=true} gọi OpenAI thật cho ảnh bị gắn cờ (<b>tốn tiền</b>), đọc key từ
 * biến môi trường {@code OPENAI_API_KEY}. {@code -DscanQuality.llmModel}, {@code
 * -DscanQuality.reasoningEffort} và {@code -DscanQuality.imageDetail} đè model, mức reasoning và độ chi
 * tiết ảnh (mặc định như production: {@code gpt-6-luna}, {@code none}, {@code high}). Kết quả ở {@code
 * target/scan-quality-eval/}.
 */
@EnabledIfSystemProperty(named = "scanQuality.evalDir", matches = ".+")
class ScanQualityEvaluationTest {

  private static final Path OUTPUT_DIR = Path.of("target", "scan-quality-eval");

  @Test
  @DisplayName("UC57: đo độ chính xác của thuật toán và LLM trên bộ ảnh có nhãn")
  void evaluate() throws Exception {
    Path inputDir = Path.of(System.getProperty("scanQuality.evalDir"));
    ScanQualityThresholds thresholds =
        new ScanQualityThresholds(
            512,
            new BigDecimal(System.getProperty("scanQuality.minSharpness", "75.00")),
            Double.parseDouble(System.getProperty("scanQuality.clippedMaxPercent", "15")),
            Integer.getInteger("scanQuality.meanLumaMin", 60),
            Integer.getInteger("scanQuality.meanLumaMax", 205),
            1200,
            new BigDecimal(System.getProperty("scanQuality.lowDetailStdDev", "12.00")));
    Llm llm = Boolean.getBoolean("scanQuality.evalLlm") ? openAi() : null;

    assertThat(ScanQualityEvaluation.run(inputDir, OUTPUT_DIR, thresholds, llm)).isNotEmpty();

    assertThat(OUTPUT_DIR.resolve("results.csv")).isNotEmptyFile();
    assertThat(OUTPUT_DIR.resolve("summary.md")).isNotEmptyFile();
  }

  private static Llm openAi() {
    String apiKey = System.getenv("OPENAI_API_KEY");
    // Không đưa giá trị key vào assertion: thông báo lỗi sẽ in ra.
    assertThat(apiKey != null && !apiKey.isBlank())
        .as("Cần biến môi trường OPENAI_API_KEY khi scanQuality.evalLlm=true")
        .isTrue();
    ScanQualityProperties properties =
        new ScanQualityProperties(
            null,
            System.getProperty("scanQuality.llmModel"),
            System.getProperty("scanQuality.imageDetail"),
            null);
    OpenAiProperties openAiProperties =
        new OpenAiProperties(
            apiKey,
            properties.llmModel(),
            System.getProperty("scanQuality.reasoningEffort"),
            "https://api.openai.com/v1",
            properties.llmTimeout());
    SystemParameterService parameters = mock(SystemParameterService.class);
    when(parameters.getInteger(SystemParameterKey.SCAN_QUALITY_LLM_DAILY_LIMIT))
        .thenReturn(Integer.MAX_VALUE);
    ScanQualityLlmVerifier verifier =
        new ScanQualityLlmVerifier(
            mock(ScanQualityAssessmentRepository.class),
            mock(AiInteractionRepository.class),
            parameters,
            new OpenAiLlmClient(openAiProperties),
            properties,
            Clock.systemUTC(),
            mock(PlatformTransactionManager.class));
    return new Llm(verifier, properties, openAiProperties.reasoningEffort());
  }
}
