package com.fa26se088.filmlink.client.storage;

import java.io.InputStream;
import java.net.URI;

/**
 * Lưu trữ file (ảnh, giấy tờ, scan). Bản dùng được chọn bằng property {@code
 * filmlink.storage.provider}:
 *
 * <ul>
 *   <li>{@code local}: {@link LocalStorageClient}, lưu trong thư mục trên máy dev.
 *   <li>{@code azure}: {@link AzureBlobStorageClient}, lưu trong Azure Blob Storage.
 * </ul>
 *
 * <p>DB chỉ lưu blobKey (cột {@code blob_key}, {@code avatar_blob_key}), không bao giờ lưu đường dẫn
 * tuyệt đối hay URL. blobKey do server sinh theo mẫu {@code <purpose>/<yyyy>/<MM>/<uuid>.<ext>}.
 *
 * <p>Lỗi trả về dạng {@code BusinessException}: {@code STORAGE_FILE_TYPE_NOT_ALLOWED}, {@code
 * STORAGE_FILE_TOO_LARGE}, {@code STORAGE_UNAVAILABLE} (UH-39: storage lỗi thì báo rõ, phần khác
 * vẫn chạy).
 */
public interface StorageClient {

  /**
   * Kiểm tra loại file (magic bytes) và dung lượng theo {@code purpose}, rồi lưu file.
   *
   * @param purpose mục đích, quyết định loại file và dung lượng cho phép
   * @param originalFilename tên file người dùng gửi; không dùng trong blobKey, không dùng để kiểm
   *     loại file
   * @param content nội dung file; người gọi tự đóng stream
   * @param size dung lượng khai báo (byte), ví dụ {@code MultipartFile.getSize()}
   * @return blobKey để lưu vào DB
   */
  String upload(StoragePurpose purpose, String originalFilename, InputStream content, long size);

  /** Xoá file. Không lỗi nếu file đã không còn. */
  void delete(String blobKey);

  /**
   * Đọc toàn bộ nội dung một file do server đã lưu (F-27: đọc lại ảnh trung tính để lưu bản đã cân
   * bằng màu). Chỉ dùng cho file nhỏ (vài MB); không dùng để phục vụ người dùng tải về (dùng {@link
   * #signedUrl}).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code RESOURCE_NOT_FOUND} nếu file
   *     không còn, {@code STORAGE_UNAVAILABLE} nếu storage lỗi
   */
  byte[] download(String blobKey);

  /** Link tải có chữ ký, hết hạn sau {@code filmlink.storage.signed-url-ttl} (NFR-PRI-02). */
  URI signedUrl(String blobKey);
}
