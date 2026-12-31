package com.fa26se088.filmlink.service.ai.impl;

import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.checkerboard;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import com.fa26se088.filmlink.entity.ai.enums.AiInteractionStatus;
import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.repository.ai.AiInteractionRepository;
import com.fa26se088.filmlink.repository.ai.ScanQualityAssessmentRepository;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier.Verification;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityLlmVerdictParser.LlmVerdict;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityResult;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

/** UC57, BR-30, UH-08: Func166 verify. LLM luôn là mock. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScanQualityLlmVerifierTest {

  /** 01:00 ngày 31/12 giờ Việt Nam: ngày Việt Nam khác ngày UTC. */
  private static final Instant NOW = Instant.parse("2026-12-30T18:00:00Z");

  private static final Instant VIETNAM_DAY_START = Instant.parse("2026-12-30T17:00:00Z");
  private static final long SCAN_ID = 987_654L;
  private static final int LIMIT = 300;
  private static final BufferedImage IMAGE = checkerboard(1600, 1000, 50, 0, 60);
  private static final ScanQualityResult FLAGGED = flagged(true, ExposureAssessment.UNDEREXPOSED);

  @Mock private ScanQualityAssessmentRepository assessmentRepository;
  @Mock private AiInteractionRepository aiInteractionRepository;
  @Mock private SystemParameterService systemParameterService;
  @Mock private LlmClient llmClient;
  @Mock private PlatformTransactionManager transactionManager;

  private ScanQualityLlmVerifier verifier;

  @BeforeEach
  void setUp() {
    when(llmClient.isAvailable()).thenReturn(true);
    when(systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_LLM_DAILY_LIMIT))
        .thenReturn(LIMIT);
    verifier = verifier(Duration.ofSeconds(10));
  }

  @AfterEach
  void tearDown() {
    verifier.shutdown();
  }

  @Test
  @DisplayName("Func166-UTCID01 verify returns CONFIRMED with reason, model and time")
  void verify_confirmed() {
    llmReturns("{\"verdict\":\"CONFIRMED\",\"reason\":\"Ảnh bị mờ.\"}");

    assertThat(verifyImage()).isEqualTo(verification(ScanQualityLlmVerdict.CONFIRMED, "Ảnh bị mờ."));

    AiInteraction interaction = onlyInteraction(AiInteractionStatus.SUCCEEDED, "CONFIRMED");
    assertThat(interaction.getFeature()).isEqualTo(AiFeature.SCAN_QUALITY_ASSESSMENT);
    assertThat(interaction.getUserAccountId()).isNull();
    assertThat(interaction.getModelName()).isEqualTo("gpt-test");
    assertThat(interaction.getPromptTokens()).isEqualTo(500);
    assertThat(interaction.getCompletionTokens()).isEqualTo(40);
    assertThat(interaction.getLatencyMs()).isNotNegative();
    assertThat(interaction.getErrorMessage()).isNull();
  }

  @Test
  @DisplayName("Func166-UTCID02 verify returns DISMISSED when the LLM sees no defect")
  void verify_dismissed() {
    llmReturns("{\"verdict\":\"DISMISSED\",\"reason\":\"Cảnh đêm.\"}");

    assertThat(verifyImage()).isEqualTo(verification(ScanQualityLlmVerdict.DISMISSED, "Cảnh đêm."));

    onlyInteraction(AiInteractionStatus.SUCCEEDED, "DISMISSED");
  }

  @Test
  @DisplayName("Func166-UTCID03 verify returns UNVERIFIED when the LLM times out")
  void verify_timeout() {
    verifier.shutdown();
    verifier = verifier(Duration.ofMillis(50));
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenAnswer(
            inv -> {
              Thread.sleep(10_000);
              return null;
            });

    assertUnverified(verifyImage(), ScanQualityLlmVerifier.REASON_TIMEOUT, null, NOW);

    assertThat(onlyInteraction(AiInteractionStatus.FAILED, "UNVERIFIED").getErrorMessage())
        .contains("timed out");
  }

  @Test
  @DisplayName("Func166-UTCID04 verify returns UNVERIFIED when the LLM call throws")
  void verify_callFails() {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenThrow(new LlmClientException("HTTP 500"));

    assertUnverified(verifyImage(), ScanQualityLlmVerifier.REASON_CALL_FAILED, null, NOW);

    assertThat(onlyInteraction(AiInteractionStatus.FAILED, "UNVERIFIED").getErrorMessage())
        .isEqualTo("LLM call failed: LlmClientException");
  }

  @Test
  @DisplayName("Func166-UTCID05 verify returns UNVERIFIED when the LLM answer is not valid JSON")
  void verify_brokenJson() {
    llmReturns("{\"verdict\":\"CONF");

    assertUnverified(verifyImage(), ScanQualityLlmVerifier.REASON_INVALID, "gpt-test", NOW);

    assertThat(onlyInteraction(AiInteractionStatus.FAILED, "UNVERIFIED").getPromptTokens())
        .isEqualTo(500);
  }

  @Test
  @DisplayName("Func166-UTCID06 verify does not call an LLM that is not configured")
  void verify_unavailable() {
    when(llmClient.isAvailable()).thenReturn(false);

    assertUnverified(verifyImage(), ScanQualityLlmVerifier.REASON_UNAVAILABLE, null, null);

    assertNotCalled();
  }

  @Test
  @DisplayName("Func166-UTCID07 verify does not call the LLM when the daily limit is reached")
  void verify_atDailyLimit() {
    usedToday(LIMIT);

    assertUnverified(verifyImage(), ScanQualityLlmVerifier.REASON_QUOTA, null, null);

    assertNotCalled();
  }

  @Test
  @DisplayName("Func166-UTCID08 verify still calls the LLM one below the daily limit")
  void verify_belowDailyLimit() {
    usedToday(LIMIT - 1);
    llmReturns("{\"verdict\":\"CONFIRMED\",\"reason\":\"Ảnh bị mờ.\"}");

    assertThat(verifyImage().verdict()).isEqualTo(ScanQualityLlmVerdict.CONFIRMED);

    onlyInteraction(AiInteractionStatus.SUCCEEDED, "CONFIRMED");
  }

  @Test
  @DisplayName("Func166-UTCID09 verify keeps the flag when a DISMISSED answer contradicts itself")
  void verify_contradictoryDismissal() {
    llmReturns(
        """
        {"scene":"A dark room.","subjectDetailVisible":false,"lookIntentional":true,
         "verdict":"DISMISSED","reason":"Ảnh cố tình chụp tối."}""");

    Verification verification = verifyImage();

    assertThat(verification.verdict()).isEqualTo(ScanQualityLlmVerdict.CONFIRMED);
    assertThat(verification.reason()).isEqualTo("Ảnh cố tình chụp tối.");
    assertThat(verification.answer().verdict()).isEqualTo(ScanQualityLlmVerdict.DISMISSED);
    assertThat(savedInteraction().getResponsePayload())
        .isEqualTo(
            Map.of(
                "verdict", "CONFIRMED",
                "llmVerdict", "DISMISSED",
                "scene", "A dark room.",
                "subjectDetailVisible", false,
                "lookIntentional", true));
  }

  @Test
  @DisplayName("Func166-UTCID10 verify dismisses when the subject is visible and the look intentional")
  void verify_consistentDismissal() {
    llmReturns(
        """
        {"scene":"A lit face at night.","subjectDetailVisible":true,"lookIntentional":true,
         "verdict":"DISMISSED","reason":"Cảnh đêm."}""");

    assertThat(verifyImage().verdict()).isEqualTo(ScanQualityLlmVerdict.DISMISSED);

    assertThat(savedInteraction().getResponsePayload())
        .isEqualTo(
            Map.of(
                "verdict", "DISMISSED",
                "scene", "A lit face at night.",
                "subjectDetailVisible", true,
                "lookIntentional", true));
  }

  @Test
  @DisplayName(
      "Func166-UTCID11 verify sends only the flag types, with the UC57 model, detail and image size")
  void verify_sendsNoMeasurementsOrIdentifiers() {
    llmReturns("{\"verdict\":\"CONFIRMED\",\"reason\":\"Ảnh bị mờ.\"}");

    verifyImage();

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ChatMessage>> messages = ArgumentCaptor.forClass(List.class);
    ArgumentCaptor<byte[]> jpeg = ArgumentCaptor.forClass(byte[].class);
    ArgumentCaptor<ChatOptions> options = ArgumentCaptor.forClass(ChatOptions.class);
    verify(llmClient).chatWithImage(messages.capture(), jpeg.capture(), options.capture());
    assertThat(options.getValue()).isEqualTo(new ChatOptions(true, 0.0, 400, "uc57-model", "auto"));
    assertThat(ImageCodec.decode(jpeg.getValue()).getWidth()).isEqualTo(900);
    assertThat(messages.getValue()).hasSize(2);
    assertThat(messages.getValue().get(1).content())
        .isEqualTo("Automatic check flagged: BLUR and EXPOSURE (looks too dark).");
    assertThat(messages.getValue().get(0).content())
        .contains("subjectDetailVisible", "lookIntentional")
        .doesNotContain("sharpnessScore", "darkPct", "brightPct", "meanLuma", "lumaStdDev")
        .doesNotContainIgnoringCase("in doubt");
  }

  @Test
  @DisplayName("UC57: user message đúng cho từng loại cờ")
  void userPrompt_singleFlag() {
    assertThat(ScanQualityLlmVerifier.userPrompt(flagged(true, ExposureAssessment.CORRECT)))
        .isEqualTo("Automatic check flagged: BLUR.");
    assertThat(ScanQualityLlmVerifier.userPrompt(flagged(false, ExposureAssessment.OVEREXPOSED)))
        .isEqualTo("Automatic check flagged: EXPOSURE (looks too bright).");
  }

  @Test
  @DisplayName("UC57: thiếu cấu hình → 20 giây, gpt-6-luna, high, 1024 px")
  void properties_defaults() {
    assertThat(new ScanQualityProperties(null, " ", null, 0))
        .isEqualTo(new ScanQualityProperties(Duration.ofSeconds(20), "gpt-6-luna", "high", 1024));
  }

  @Test
  @DisplayName("UC57: không ghi được ai_interactions thì vẫn giữ kết quả LLM")
  void verify_interactionLogFails() {
    llmReturns("{\"verdict\":\"DISMISSED\",\"reason\":\"Cảnh đêm.\"}");
    doThrow(new IllegalStateException("db down")).when(aiInteractionRepository).save(any());

    assertThat(verifyImage().verdict()).isEqualTo(ScanQualityLlmVerdict.DISMISSED);
  }

  // --- helpers ---

  private ScanQualityLlmVerifier verifier(Duration timeout) {
    return new ScanQualityLlmVerifier(
        assessmentRepository,
        aiInteractionRepository,
        systemParameterService,
        llmClient,
        new ScanQualityProperties(timeout, "uc57-model", "auto", 900),
        Clock.fixed(NOW, ZoneOffset.UTC),
        transactionManager);
  }

  private Verification verifyImage() {
    return verifier.verify(SCAN_ID, IMAGE, FLAGGED);
  }

  private void llmReturns(String content) {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenReturn(new ChatResult(content, "gpt-test", 500, 40));
  }

  private void usedToday(long count) {
    when(assessmentRepository.countByLlmVerifiedAtGreaterThanEqual(VIETNAM_DAY_START))
        .thenReturn(count);
  }

  private static Verification verification(ScanQualityLlmVerdict verdict, String reason) {
    return new Verification(
        verdict, reason, "gpt-test", NOW, new LlmVerdict(verdict, reason, null, null, null));
  }

  private static void assertUnverified(
      Verification actual, String reason, String model, Instant verifiedAt) {
    assertThat(actual)
        .isEqualTo(
            new Verification(ScanQualityLlmVerdict.UNVERIFIED, reason, model, verifiedAt, null));
  }

  private void assertNotCalled() {
    verify(llmClient, never()).chatWithImage(anyList(), any(), any());
    verifyNoInteractions(aiInteractionRepository);
  }

  private static ScanQualityResult flagged(boolean blurry, ExposureAssessment exposure) {
    return new ScanQualityResult(
        new BigDecimal("42.50"),
        blurry,
        exposure,
        true,
        true,
        31.24,
        0,
        30,
        new BigDecimal("15.60"),
        false);
  }

  private AiInteraction savedInteraction() {
    ArgumentCaptor<AiInteraction> captor = ArgumentCaptor.forClass(AiInteraction.class);
    verify(aiInteractionRepository).save(captor.capture());
    return captor.getValue();
  }

  /** Đúng một dòng cho mỗi lần gọi, không chứa ảnh. */
  private AiInteraction onlyInteraction(AiInteractionStatus status, String verdict) {
    AiInteraction interaction = savedInteraction();
    assertThat(interaction.getStatus()).isEqualTo(status);
    assertThat(interaction.getRequestPayload())
        .isEqualTo(
            Map.of(
                "scanFileId",
                SCAN_ID,
                "flags",
                List.of("BLURRY", "UNDEREXPOSED"),
                "measurements",
                Map.of(
                    "sharpnessScore", new BigDecimal("42.50"),
                    "darkPct", 31.24,
                    "brightPct", 0.0,
                    "meanLuma", 30.0,
                    "lumaStdDev", new BigDecimal("15.60"))));
    assertThat(interaction.getResponsePayload()).isEqualTo(Map.of("verdict", verdict));
    return interaction;
  }
}
