package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.utils.ImageMetadataUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/**
 * Upload ảnh đánh giá và ảnh feed trong transaction của service gọi: rollback thì xoá file đã
 * upload; file của ảnh bị bỏ chỉ xoá sau khi commit.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class CommunityImageStore {

  /** Số ảnh của một request được xử lý và upload cùng lúc. */
  static final int MAX_PARALLEL = 4;

  /** Ảnh 25 triệu điểm chiếm khoảng 75 MB khi giải mã, nên cả server chỉ giải mã 2 ảnh cùng lúc. */
  private static final int MAX_DECODING = 2;

  private final StorageClient storageClient;
  private final Semaphore decoding = new Semaphore(MAX_DECODING, true);

  /**
   * Upload song song (tối đa {@link #MAX_PARALLEL} ảnh), trả blobKey theo đúng thứ tự gửi. Một ảnh
   * sai thì không ảnh nào được giữ, ảnh chưa bắt đầu thì bỏ qua.
   *
   * @param field tên part, dùng trong lỗi 400 (MSG08)
   */
  List<String> uploadAll(StoragePurpose purpose, String field, List<MultipartFile> files) {
    for (MultipartFile file : files) {
      if (file.getSize() > purpose.maxSizeBytes()) {
        throw CommunityErrors.invalidImage(
            field, "Mỗi ảnh tối đa " + purpose.maxSizeBytes() / (1024 * 1024) + " MB.");
      }
    }
    List<String> uploaded = new CopyOnWriteArrayList<>();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
              deleteQuietly(uploaded);
            }
          }
        });
    AtomicBoolean failed = new AtomicBoolean();
    List<Future<String>> uploads = new ArrayList<>(files.size());
    // Ra khỏi khối try là mọi ảnh đã dừng hẳn, nên rollback xoá được đủ file đã upload.
    try (ExecutorService executor =
        Executors.newFixedThreadPool(
            MAX_PARALLEL, Thread.ofPlatform().name("community-image-", 0).factory())) {
      for (MultipartFile file : files) {
        uploads.add(
            executor.submit(
                () -> {
                  if (failed.get()) {
                    return null;
                  }
                  try {
                    String blobKey = upload(purpose, field, file);
                    uploaded.add(blobKey);
                    return blobKey;
                  } catch (RuntimeException | Error ex) {
                    failed.set(true);
                    throw ex;
                  }
                }));
      }
    }
    return uploads.stream().map(CommunityImageStore::resultOf).toList();
  }

  /** Ném lại đúng lỗi của ảnh, để client nhận cùng mã lỗi như khi upload từng ảnh. */
  private static String resultOf(Future<String> upload) {
    try {
      return upload.get();
    } catch (ExecutionException ex) {
      if (ex.getCause() instanceof RuntimeException cause) {
        throw cause;
      }
      throw new IllegalStateException("Community image upload failed", ex.getCause());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Community image upload interrupted", ex);
    }
  }

  void deleteAfterCommit(List<String> blobKeys) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            deleteQuietly(blobKeys);
          }
        });
  }

  /** NFR-PRI-04: ảnh công khai, nên xoá metadata (EXIF, GPS) và xoay đúng hướng trước khi lưu. */
  private String upload(StoragePurpose purpose, String field, MultipartFile file) {
    byte[] content;
    decoding.acquireUninterruptibly();
    try {
      content = ImageMetadataUtils.strip(file.getBytes(), purpose.maxSizeBytes());
    } catch (IOException ex) {
      throw CommunityErrors.invalidImage(
          field,
          "Ảnh phải là JPG hoặc PNG, không bị hỏng và tối đa "
              + ImageMetadataUtils.MAX_PIXELS / 1_000_000
              + " triệu điểm ảnh.");
    } finally {
      decoding.release();
    }
    try {
      return storageClient.upload(
          purpose, file.getOriginalFilename(), new ByteArrayInputStream(content), content.length);
    } catch (BusinessException ex) {
      if (ex.getErrorCode() == ErrorCode.STORAGE_FILE_TYPE_NOT_ALLOWED
          || ex.getErrorCode() == ErrorCode.STORAGE_FILE_TOO_LARGE) {
        throw CommunityErrors.invalidImage(field, ex.getMessage());
      }
      throw ex;
    }
  }

  private void deleteQuietly(List<String> blobKeys) {
    for (String blobKey : blobKeys) {
      try {
        storageClient.delete(blobKey);
      } catch (RuntimeException ex) {
        log.warn("Could not delete community image blob {}", blobKey, ex);
      }
    }
  }
}
