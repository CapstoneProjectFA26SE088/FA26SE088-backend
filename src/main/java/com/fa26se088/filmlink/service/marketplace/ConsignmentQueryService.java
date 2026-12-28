package com.fa26se088.filmlink.service.marketplace;

import com.fa26se088.filmlink.dto.marketplace.response.BuyerSaleResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemOverviewResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentPriceAgreementResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.dto.marketplace.response.LabBookingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.LabSaleSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.SellerBookingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.SellerSaleSummaryResponse;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Các API đọc danh sách / chi tiết cho người bán, lab và người mua ký gửi (SCR-35, SCR-36, SCR-37,
 * SCR-64). Chỉ trả dữ liệu của chính người gọi; id của người khác trả 404. Mọi danh sách sắp mới
 * nhất trước, bỏ qua sort do client gửi.
 */
public interface ConsignmentQueryService {

  Page<SellerBookingSummaryResponse> listSellerBookings(
      AuthenticatedAccount seller, ConsignmentBookingStatus status, Pageable pageable);

  Page<ConsignmentItemOverviewResponse> listSellerItems(
      AuthenticatedAccount seller, ConsignmentItemStatus status, Pageable pageable);

  ConsignmentItemDetailResponse getSellerItem(AuthenticatedAccount seller, Long itemId);

  Page<SellerSaleSummaryResponse> listSellerSales(AuthenticatedAccount seller, Pageable pageable);

  /** Lịch hẹn của lab trong một ngày theo giờ Việt Nam, sắp theo giờ bắt đầu. */
  List<LabBookingSummaryResponse> listLabBookings(
      AuthenticatedAccount owner, LocalDate date, ConsignmentBookingStatus status);

  Page<ConsignmentItemOverviewResponse> listLabItems(
      AuthenticatedAccount owner, ConsignmentItemStatus status, Pageable pageable);

  ConsignmentItemDetailResponse getLabItem(AuthenticatedAccount owner, Long itemId);

  /**
   * Lịch sử các phiên bản chốt giá ký gửi bất biến của một thiết bị thuộc Film Lab theo thứ tự
   * {@code versionNumber} tăng dần (UC47, UC48, BR-52).
   */
  List<ConsignmentPriceAgreementResponse> listLabItemPriceAgreements(
      AuthenticatedAccount owner, Long itemId);

  Page<LabSaleSummaryResponse> listLabSales(
      AuthenticatedAccount owner, ConsignmentSaleStatus status, Pageable pageable);

  BuyerSaleResponse getBuyerSale(AuthenticatedAccount buyer, Long saleId);

  Page<BuyerSaleResponse> listBuyerSales(AuthenticatedAccount buyer, Pageable pageable);

  /** Admin xem chi tiết giao dịch ký gửi kèm phân chia phí/hoa hồng và bằng chứng bàn giao. */
  ConsignmentSaleResponse getAdminSaleDetail(Long saleId);
}
