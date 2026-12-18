package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.util.Arrays;

/**
 * BR-07, UC24: điều kiện Admin lùi công đoạn. Hàm thuần, dùng chung cho {@code
 * AdminServiceOrderServiceImpl#revertStage} và hành động {@code REVERT_STAGE} của cây tiến trình
 * (N-11) để nút bấm và API không lệch nhau.
 */
final class StageRevertPolicy {

  private StageRevertPolicy() {}

  /** Chỉ lùi công đoạn của đơn đang xử lý. */
  static boolean isOrderRevertible(ServiceOrderStatus status) {
    return status == ServiceOrderStatus.IN_PROCESSING;
  }

  /** Chỉ lùi về công đoạn đứng trước công đoạn hiện tại. */
  static boolean isTargetAllowed(ProcessingStage target, ProcessingStage current) {
    return target.compareTo(current) < 0;
  }

  /** Đơn lùi được và còn ít nhất một công đoạn đích hợp lệ. */
  static boolean canRevert(ServiceOrderStatus status, ProcessingStage current) {
    return isOrderRevertible(status)
        && Arrays.stream(ProcessingStage.values())
            .anyMatch(target -> isTargetAllowed(target, current));
  }
}
