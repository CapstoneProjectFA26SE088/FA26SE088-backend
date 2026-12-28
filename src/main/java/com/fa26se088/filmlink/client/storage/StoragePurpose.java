package com.fa26se088.filmlink.client.storage;

import java.util.Set;

/**
 * Mục đích của file upload: quyết định loại file cho phép, dung lượng tối đa và tiền tố blobKey.
 *
 * <p>Chỉ gồm các mục SRS đã ghi rõ giới hạn. Mục đích khác (preview scan, bằng chứng bàn giao…) do
 * task của domain tương ứng thêm vào.
 */
public enum StoragePurpose {
  /** Ảnh đại diện tài khoản: JPG/PNG, tối đa 5 MB (SCR-05). */
  AVATAR("avatar", 5 * StoragePurpose.MB, Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /** Giấy tờ pháp lý trong hồ sơ đăng ký lab: PDF/JPG/PNG, tối đa 10 MB mỗi file (UC07). */
  LAB_DOCUMENT(
      "lab-document",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.PDF, StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh mẫu của Film Lab: JPG/PNG, tối đa 10 MB. */
  LAB_IMAGE("lab-image", 10 * StoragePurpose.MB, Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh bằng chứng bàn giao phim (BR-25; UC23 1–10 ảnh): JPG/PNG, tối đa 10 MB mỗi file. */
  HANDOVER_PHOTO(
      "handover-photo", 10 * StoragePurpose.MB, Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /**
   * Ảnh xem trước (Preview Scan) của một cuộn (UC26, BR-08): chỉ JPG, tối đa 5 MB ({@code
   * ck_scan_files_size}); cạnh dài ≤ 2048 px do domain archive kiểm.
   */
  PREVIEW_SCAN("preview-scan", 5 * StoragePurpose.MB, Set.of(StorageFileType.JPEG)),

  /** Biên lai Admin chuyển khoản chi trả cho lab (UC35, BR-31): PDF/JPG/PNG, tối đa 10 MB. */
  PAYOUT_RECEIPT(
      "payout-receipt",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.PDF, StorageFileType.JPEG, StorageFileType.PNG)),

  /** Biên lai nộp nợ hoa hồng của Film Lab (UC33): PDF/JPG/PNG, tối đa 10 MB. */
  DEBT_RECEIPT(
      "debt-receipt",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.PDF, StorageFileType.JPEG, StorageFileType.PNG)),

  /** Biên lai Admin hoàn tiền thủ công cho khách (UH-24, SCR-58): PDF/JPG/PNG, tối đa 10 MB. */
  REFUND_RECEIPT(
      "refund-receipt",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.PDF, StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh bằng chứng cuộn phim hỏng (UC24, BR-26): JPG/PNG, tối đa 10 MB mỗi file. */
  DAMAGE_PHOTO(
      "damage-photo", 10 * StoragePurpose.MB, Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh kiểm định và bàn giao thiết bị ký gửi (UC46, UC63): JPG/PNG, tối đa 10 MB mỗi file. */
  CONSIGNMENT_PHOTO(
      "consignment-photo",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh kèm đánh giá lab (UC37, 0–5 ảnh): JPG/PNG, tối đa 10 MB mỗi file. */
  LAB_REVIEW_PHOTO(
      "lab-review-photo",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh bài Photo Feed (UC39, 1–10 ảnh): JPG/PNG, tối đa 10 MB mỗi file. */
  FEED_PHOTO(
      "feed-photo", 10 * StoragePurpose.MB, Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /**
   * Ảnh giả lập kết quả film (UC76, BR-70): chỉ JPEG do server sinh, tối đa 10 MB; xoá sau 24 giờ
   * bởi {@code FilmSimulationCleanupJob}.
   */
  AI_SIMULATION("ai-simulation", 10 * StoragePurpose.MB, Set.of(StorageFileType.JPEG)),

  /**
   * Ảnh âm bản → dương bản (UC78, BR-72): ảnh trung tính, ảnh đã áp gợi ý màu và bản đã lưu (có
   * watermark, BR-69). Chỉ JPEG do server sinh, tối đa 20 MB (bằng giới hạn ảnh gốc UC78). Ảnh tạm
   * xoá sau 24 giờ bởi {@code FilmSimulationCleanupJob}; bản đã lưu được giữ.
   */
  AI_NEGATIVE_CONVERSION(
      "ai-negative-conversion", 20 * StoragePurpose.MB, Set.of(StorageFileType.JPEG)),

  /** Bằng chứng khiếu nại đơn hàng / ký gửi (UC51): PDF/JPG/PNG, tối đa 10 MB mỗi file. */
  COMPLAINT_EVIDENCE(
      "complaint-evidence",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.PDF, StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh bằng chứng yêu cầu trả hàng ký gửi (UC66): JPG/PNG, tối đa 10 MB mỗi file. */
  CONSIGNMENT_RETURN_PHOTO(
      "consignment-return-photo",
      10 * StoragePurpose.MB,
      Set.of(StorageFileType.JPEG, StorageFileType.PNG)),

  /** Ảnh bìa trang cá nhân (N-08): JPG/PNG, tối đa 10 MB. */
  COVER_IMAGE("cover-image", 10 * StoragePurpose.MB, Set.of(StorageFileType.JPEG, StorageFileType.PNG));

  private static final long MB = 1024L * 1024L;

  private final String keyPrefix;
  private final long maxSizeBytes;
  private final Set<StorageFileType> allowedTypes;

  StoragePurpose(String keyPrefix, long maxSizeBytes, Set<StorageFileType> allowedTypes) {
    this.keyPrefix = keyPrefix;
    this.maxSizeBytes = maxSizeBytes;
    this.allowedTypes = allowedTypes;
  }

  /** Đoạn đầu của blobKey, ví dụ {@code lab-document}. */
  public String keyPrefix() {
    return keyPrefix;
  }

  /** {@code true} nếu blobKey đúng mẫu do server sinh và thuộc mục đích này. */
  public boolean matches(String blobKey) {
    return StorageBlobKey.isValid(blobKey) && blobKey.startsWith(keyPrefix + "/");
  }

  public long maxSizeBytes() {
    return maxSizeBytes;
  }

  public Set<StorageFileType> allowedTypes() {
    return allowedTypes;
  }
}
