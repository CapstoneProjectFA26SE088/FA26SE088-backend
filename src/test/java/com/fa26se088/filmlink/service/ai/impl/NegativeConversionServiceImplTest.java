package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.ai.request.CreateNegativeConversionRequest;
import com.fa26se088.filmlink.dto.ai.response.NegativeConversionResponse;
import com.fa26se088.filmlink.entity.ai.NegativeConversion;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.NegativeConversionMapper;
import com.fa26se088.filmlink.repository.ai.NegativeConversionRepository;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.ai.negative.NegativeTestImages;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;

/** B1-10 (UC78, BR-72): các nhánh dự phòng của service; repository, storage, LLM được mock. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NegativeConversionServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

  @Mock private NegativeConversionRepository repository;
  @Mock private StorageClient storageClient;
  @Mock private ArchiveService archiveService;
  @Mock private UserAccountService userAccountService;
  @Mock private LlmClient llmClient;

  private NegativeConversionServiceImpl service;
  private final AtomicInteger uploads = new AtomicInteger();

  @BeforeEach
  void setUp() {
    service =
        new NegativeConversionServiceImpl(
            repository,
            storageClient,
            archiveService,
            userAccountService,
            llmClient,
            new NegativeConversionMapper(),
            new NegativeConversionProperties(Duration.ofMillis(300)),
            Clock.fixed(NOW, ZoneOffset.UTC));
    when(storageClient.upload(any(), anyString(), any(), anyLong()))
        .thenAnswer(invocation -> "ai-negative-conversion/2026/12/k" + uploads.incrementAndGet() + ".jpg");
    when(storageClient.signedUrl(anyString()))
        .thenAnswer(invocation -> URI.create("http://localhost/files?key=" + invocation.getArgument(0)));
    when(repository.save(any(NegativeConversion.class)))
        .thenAnswer(
            invocation -> {
              NegativeConversion row = invocation.getArgument(0);
              row.setId(1L);
              return row;
            });
  }

  @AfterEach
  void shutdown() {
    service.shutdown();
  }

  @Test
  @DisplayName("B1-10 LLM quá thời gian chờ → AUTO_WHITE_BALANCE + MSG29, không chờ hết lời gọi")
  void llmTimeout_fallsBackToGreyWorld() {
    when(llmClient.isAvailable()).thenReturn(true);
    when(llmClient.chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class)))
        .thenAnswer(
            invocation -> {
              Thread.sleep(5_000);
              return null;
            });

    long start = System.nanoTime();
    NegativeConversionResponse response = service.create(1L, c41(), negativeFile());
    long elapsed = Duration.ofNanos(System.nanoTime() - start).toMillis();

    assertThat(response.balanceSource()).isEqualTo("AUTO_WHITE_BALANCE");
    assertThat(response.messageCode()).isEqualTo("MSG29");
    assertThat(response.suggestedBalance().explanation())
        .isEqualTo(NegativeConversionServiceImpl.GREY_WORLD_EXPLANATION);
    assertThat(elapsed).isLessThan(4_000);
    verify(storageClient, times(2))
        .upload(any(StoragePurpose.class), anyString(), any(), anyLong());
  }

  @Test
  @DisplayName("B1-10 ghi DB lỗi sau khi upload → xoá cả hai file vừa upload")
  void saveFailure_deletesUploadedFiles() {
    when(llmClient.isAvailable()).thenReturn(false);
    when(repository.save(any(NegativeConversion.class))).thenThrow(new IllegalStateException("db"));

    assertThatThrownBy(() -> service.create(1L, c41(), negativeFile()))
        .isInstanceOf(IllegalStateException.class);

    verify(storageClient).delete("ai-negative-conversion/2026/12/k1.jpg");
    verify(storageClient).delete("ai-negative-conversion/2026/12/k2.jpg");
  }

  @Test
  @DisplayName("B1-10 dương bản → 422 MSG43, không upload, không gọi LLM")
  void positive_rejectedBeforeUpload() {
    byte[] positive = NegativeTestImages.jpeg(NegativeTestImages.positive(600, 400));

    assertThatThrownBy(
            () ->
                service.create(
                    1L, c41(), new MockMultipartFile("file", "p.jpg", "image/jpeg", positive)))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException business = (BusinessException) ex;
              assertThat(business.getErrorCode()).isEqualTo(ErrorCode.AI_NOT_A_NEGATIVE);
              assertThat(business.getErrorCode().getMessageCode()).isEqualTo("MSG43");
            });
    verify(storageClient, never()).upload(any(), anyString(), any(), anyLong());
    verify(llmClient, never()).chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class));
  }

  private static CreateNegativeConversionRequest c41() {
    return new CreateNegativeConversionRequest("C41");
  }

  private static MockMultipartFile negativeFile() {
    byte[] content =
        NegativeTestImages.jpeg(NegativeTestImages.negC41(NegativeTestImages.positive(600, 400)));
    return new MockMultipartFile("file", "neg.jpg", "image/jpeg", content);
  }
}
