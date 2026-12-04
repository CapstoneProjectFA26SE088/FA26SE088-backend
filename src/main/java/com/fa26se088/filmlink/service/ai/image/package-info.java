/**
 * Pipeline ảnh dùng chung cho các tính năng AI xử lý ảnh: F-25 giả lập film (UC76, BR-70) và F-27
 * âm bản → dương bản. Các lớp thuần (không Spring), không trạng thái, tất định: cùng đầu vào trên
 * cùng JVM cho cùng byte.
 *
 * <ul>
 *   <li>{@link com.fa26se088.filmlink.service.ai.image.ImageCodec}: decode JPG/PNG (MSG08), resize
 *       bilinear, encode JPEG, SHA-256, truy cập mảng pixel.
 *   <li>{@link com.fa26se088.filmlink.service.ai.image.FormatPreset}: khung 35MM / 120_645 / 120_66
 *       / 120_67, crop giữa ảnh.
 *   <li>{@link com.fa26se088.filmlink.service.ai.image.ToneOps}: LUT, push/pull, ma trận màu, bão
 *       hoà, đen trắng.
 *   <li>{@link com.fa26se088.filmlink.service.ai.image.GrainOps}: hạt theo seed.
 *   <li>{@link com.fa26se088.filmlink.service.ai.image.Halation}: quầng đỏ vùng sáng.
 *   <li>{@link com.fa26se088.filmlink.service.ai.image.ImageLabel}: nhãn góc dưới trái.
 * </ul>
 */
package com.fa26se088.filmlink.service.ai.image;
