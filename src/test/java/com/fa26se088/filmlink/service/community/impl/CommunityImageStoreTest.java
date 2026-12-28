package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.utils.TestImages;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/** Upload ảnh song song: giữ thứ tự, giới hạn số ảnh cùng lúc, lỗi thì không sót file nào. */
@ExtendWith(MockitoExtension.class)
class CommunityImageStoreTest {

  private static final String FIELD = "images";

  @Mock private StorageClient storageClient;

  private CommunityImageStore store;
  private final List<String> stored = new CopyOnWriteArrayList<>();
  private final List<String> deleted = new CopyOnWriteArrayList<>();

  /** Việc storage giả làm với ảnh có tên cho trước, trước khi trả blobKey {@code feed/<tên>}. */
  private UploadStep step = name -> {};

  @BeforeEach
  void setUp() {
    store = new CommunityImageStore(storageClient);
    TransactionSynchronizationManager.initSynchronization();
    lenient()
        .when(storageClient.upload(eq(StoragePurpose.FEED_PHOTO), anyString(), any(), anyLong()))
        .thenAnswer(
            call -> {
              String name = call.getArgument(1);
              step.run(name);
              String blobKey = "feed/" + name;
              stored.add(blobKey);
              return blobKey;
            });
    lenient()
        .doAnswer(call -> deleted.add(call.getArgument(0)))
        .when(storageClient)
        .delete(anyString());
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  @Test
  @DisplayName("UC39 ảnh sau lên xong trước → blobKey vẫn theo thứ tự gửi")
  void keepsTheOrderSent() throws IOException {
    CountDownLatch lastDone = new CountDownLatch(1);
    step =
        name -> {
          if (name.equals("0.png")) {
            await(lastDone);
          } else if (name.equals("9.png")) {
            lastDone.countDown();
          }
        };

    List<String> blobKeys = upload(photos(10));

    assertThat(blobKeys)
        .containsExactlyElementsOf(
            IntStream.range(0, 10).mapToObj(i -> "feed/" + i + ".png").toList());
    assertThat(stored.getLast()).isEqualTo("feed/0.png");
  }

  @Test
  @DisplayName("UC39 10 ảnh → upload đúng 4 ảnh cùng lúc, không hơn")
  void uploadsFourAtATime() throws IOException {
    CountDownLatch fourRunning = new CountDownLatch(CommunityImageStore.MAX_PARALLEL);
    AtomicInteger running = new AtomicInteger();
    AtomicInteger peak = new AtomicInteger();
    step =
        name -> {
          peak.accumulateAndGet(running.incrementAndGet(), Math::max);
          fourRunning.countDown();
          await(fourRunning);
          running.decrementAndGet();
        };

    assertThat(upload(photos(10))).hasSize(10);

    assertThat(peak).hasValue(CommunityImageStore.MAX_PARALLEL);
  }

  @Test
  @DisplayName("UC39 storage lỗi ở một ảnh → chờ ảnh đang lên dừng hẳn, rollback xoá hết file")
  void storageFailure_waitsThenDeletesEverything() throws IOException {
    CountDownLatch othersRunning = new CountDownLatch(CommunityImageStore.MAX_PARALLEL - 1);
    CountDownLatch firstFailed = new CountDownLatch(1);
    step =
        name -> {
          if (name.equals("0.png")) {
            await(othersRunning);
            firstFailed.countDown();
            throw new BusinessException(ErrorCode.STORAGE_UNAVAILABLE, "Storage lỗi");
          }
          othersRunning.countDown();
          await(firstFailed);
          Thread.sleep(200);
        };

    List<MultipartFile> photos = photos(10);
    assertThatThrownBy(() -> upload(photos))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STORAGE_UNAVAILABLE));

    // Ba ảnh đang lên vẫn lên xong; sáu ảnh còn lại không bắt đầu nữa.
    assertThat(stored).containsExactlyInAnyOrder("feed/1.png", "feed/2.png", "feed/3.png");
    complete(TransactionSynchronization.STATUS_ROLLED_BACK);
    assertThat(deleted).containsExactlyInAnyOrderElementsOf(stored);
  }

  @Test
  @DisplayName("UC39, MSG08 một ảnh hỏng trong nhiều ảnh → 400 đúng trường, rollback xoá ảnh đã lên")
  void corruptedPhoto_isInvalidAndNothingIsKept() throws IOException {
    List<MultipartFile> photos =
        List.of(photo("0.png"), file("1.png", new byte[] {1, 2, 3}), photo("2.png"));

    assertThatThrownBy(() -> upload(photos))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
              assertThat(ex.getMessage()).startsWith("Ảnh phải là JPG hoặc PNG");
              assertThat(ex.getProperties()).containsEntry("messageCode", "MSG08");
            });

    complete(TransactionSynchronization.STATUS_ROLLED_BACK);
    assertThat(deleted).containsExactlyInAnyOrderElementsOf(stored);
  }

  @Test
  @DisplayName("UC39 storage chê loại file hoặc dung lượng → 400 MSG08, không phải lỗi storage")
  void storageRejection_isInvalidImage() throws IOException {
    step =
        name -> {
          throw new BusinessException(ErrorCode.STORAGE_FILE_TOO_LARGE, "File quá lớn");
        };

    List<MultipartFile> photos = photos(2);
    assertThatThrownBy(() -> upload(photos))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("UC39 đăng thành công → không xoá file nào")
  void commit_keepsEveryFile() throws IOException {
    upload(photos(3));

    complete(TransactionSynchronization.STATUS_COMMITTED);

    assertThat(stored).hasSize(3);
    assertThat(deleted).isEmpty();
  }

  @Test
  @DisplayName("UC39, MSG08 một ảnh quá 10 MB → 400 trước khi upload ảnh nào")
  void tooLarge_isRefusedBeforeAnyUpload() throws IOException {
    List<MultipartFile> photos =
        List.of(
            photo("0.png"),
            file("1.png", new byte[(int) StoragePurpose.FEED_PHOTO.maxSizeBytes() + 1]));

    assertThatThrownBy(() -> upload(photos)).hasMessage("Mỗi ảnh tối đa 10 MB.");

    verifyNoInteractions(storageClient);
  }

  // --- helpers ---

  private List<String> upload(List<MultipartFile> photos) {
    return store.uploadAll(StoragePurpose.FEED_PHOTO, FIELD, photos);
  }

  private static void complete(int status) {
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(synchronization -> synchronization.afterCompletion(status));
  }

  private static void await(CountDownLatch latch) throws InterruptedException {
    assertThat(latch.await(5, TimeUnit.SECONDS)).as("ảnh khác phải chạy cùng lúc").isTrue();
  }

  private static List<MultipartFile> photos(int count) throws IOException {
    byte[] png = TestImages.encode(TestImages.corners(), "png");
    return IntStream.range(0, count).mapToObj(i -> file(i + ".png", png)).toList();
  }

  private static MultipartFile photo(String name) throws IOException {
    return file(name, TestImages.encode(TestImages.corners(), "png"));
  }

  private static MultipartFile file(String name, byte[] content) {
    return new MockMultipartFile(FIELD, name, "image/png", content);
  }

  @FunctionalInterface
  private interface UploadStep {
    void run(String name) throws Exception;
  }
}
