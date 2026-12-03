package com.fa26se088.filmlink.repository.order;

import com.fa26se088.filmlink.entity.order.OrderPrintLine;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderPrintLineRepository extends JpaRepository<OrderPrintLine, Long> {

  /** BR-63: các dòng in của một đơn theo thứ tự tạo ({@code ix_order_print_lines_order}). */
  List<OrderPrintLine> findByServiceOrderIdOrderByIdAsc(Long serviceOrderId);
}
