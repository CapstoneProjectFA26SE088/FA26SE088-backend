package com.fa26se088.filmlink.dto.machine;

import java.time.Instant;
import java.time.LocalDate;

/**
 * BR-61, UH-54: lab còn suất Express cho một giỏ cuộn hay không, chỉ đọc, không giữ chỗ.
 *
 * @param available mọi cuộn đều xếp được vào phần công suất Express trong khoảng ngày cam kết
 * @param commitmentAt hạn cam kết Express = thời điểm hỏi + số ngày làm việc cam kết của lab; {@code
 *     null} khi engine không xếp được lịch
 * @param availableFrom khi hết suất: ngày xử lý cuối dự kiến của giỏ nếu vẫn đặt bây giờ; {@code
 *     null} khi còn suất, hoặc khi engine không tìm được ngày nào
 */
public record ExpressAvailability(
    boolean available, Instant commitmentAt, LocalDate availableFrom) {}
