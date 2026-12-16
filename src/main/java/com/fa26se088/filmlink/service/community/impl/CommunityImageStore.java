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

  private final StorageClient storageClient;

  /**
   * Upload lần lượt, trả blobKey theo đúng thứ tự gửi. Một ảnh sai thì không ảnh nào được giữ.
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
    List<String> blobKeys = new ArrayList<>(files.size());
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
              deleteQuietly(blobKeys);
            }
          }
        });
    for (MultipartFile file : files) {
      blobKeys.add(upload(purpose, field, file));
    }
    return blobKeys;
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
    try {
      content = ImageMetadataUtils.strip(file.getBytes(), purpose.maxSizeBytes());
    } catch (IOException ex) {
      throw CommunityErrors.invalidImage(
          field,
          "Ảnh phải là JPG hoặc PNG, không bị hỏng và tối đa "
              + ImageMetadataUtils.MAX_PIXELS / 1_000_000
              + " triệu điểm ảnh.");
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
