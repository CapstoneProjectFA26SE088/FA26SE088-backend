package com.fa26se088.filmlink.service.archive.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * UC26 → UC40: lab vừa thêm ảnh xem trước vào Digital Film Archive. Domain ai (tầng 4) nghe sau
 * khi transaction commit để phân tích ảnh <b>bất đồng bộ</b>; upload không chờ AI.
 *
 * @param scanFileIds id các {@code scan_files} vừa lưu, không rỗng
 */
public record PreviewScansAddedEvent(List<Long> scanFileIds) {

  public PreviewScansAddedEvent {
    Objects.requireNonNull(scanFileIds, "scanFileIds");
    scanFileIds = Collections.unmodifiableList(new ArrayList<>(scanFileIds));
  }
}
