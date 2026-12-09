package com.fa26se088.filmlink.service.lab.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.request.PrintPriceTierRequest;
import com.fa26se088.filmlink.dto.lab.request.PrintSizePriceRequest;
import com.fa26se088.filmlink.dto.lab.request.SavePrintPriceListRequest;
import com.fa26se088.filmlink.dto.lab.response.PrintPriceListResponse;
import com.fa26se088.filmlink.dto.lab.response.PrintSizePriceResponse;
import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.lab.PrintPriceTier;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import com.fa26se088.filmlink.mapper.lab.PrintPriceMapper;
import com.fa26se088.filmlink.repository.lab.PrintPriceTierRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.lab.PrintPriceService;
import com.fa26se088.filmlink.service.masterdata.PrintSizeService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PrintPriceServiceImpl implements PrintPriceService {

  private static final String ERRORS = "errors";
  private static final String SIZES = "sizes";
  private static final short BASE_TIER_QUANTITY = 1;

  private final PrintPriceTierRepository printPriceTierRepository;
  private final LabAccessService labAccessService;
  private final PrintSizeService printSizeService;
  private final AuditLogService auditLogService;
  private final PrintPriceMapper printPriceMapper;

  @Override
  @Transactional(readOnly = true)
  public PrintPriceListResponse getMyPrintPrices(Long ownerAccountId) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    return new PrintPriceListResponse(allSizePrices(lab.getId()));
  }

  /**
   * UC13, BR-63: thay toàn bộ bảng giá in của lab.
   *
   * <ul>
   *   <li>Mỗi khổ một lần; {@code minQuantity} không trùng trong cùng khổ → nếu sai 400.
   *   <li>BR-16: khổ phải ACTIVE → nếu không 422 {@code LAB_PRINT_SIZE_NOT_ACTIVE}.
   *   <li>BR-63: mỗi khổ phải có bậc {@code minQuantity = 1} → nếu thiếu 422 {@code
   *       LAB_PRINT_PRICE_BASE_TIER_MISSING}. Không bắt buộc bậc sau rẻ hơn bậc trước.
   *   <li>{@code sizes} rỗng = lab không nhận in (xoá hết). Đơn đã tạo giữ giá đã chụp ({@code
   *       order_print_lines}), không bị ảnh hưởng.
   *   <li>BR-32: audit {@code LAB_PRINT_PRICES_UPDATED}, before/after là số khổ và số bậc.
   * </ul>
   */
  @Override
  @Transactional
  public PrintPriceListResponse replaceMyPrintPrices(
      Long ownerAccountId, SavePrintPriceListRequest request) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    List<PrintSizePriceRequest> sizes = request.sizes();
    validateNoDuplicates(sizes);

    Set<Long> activeSizeIds =
        printSizeService
            .getActivePrintSizes(sizes.stream().map(PrintSizePriceRequest::printSizeId).toList())
            .stream()
            .map(PrintSizeResponse::id)
            .collect(Collectors.toSet());
    for (int i = 0; i < sizes.size(); i++) {
      PrintSizePriceRequest size = sizes.get(i);
      if (!activeSizeIds.contains(size.printSizeId())) {
        throw fieldError(
            ErrorCode.LAB_PRINT_SIZE_NOT_ACTIVE,
            SIZES + "[" + i + "].printSizeId",
            "Khổ in không tồn tại hoặc đã ngừng sử dụng.");
      }
      boolean hasBaseTier =
          size.tiers().stream().anyMatch(tier -> tier.minQuantity() == BASE_TIER_QUANTITY);
      if (!hasBaseTier) {
        throw fieldError(
            ErrorCode.LAB_PRINT_PRICE_BASE_TIER_MISSING,
            SIZES + "[" + i + "].tiers",
            "Mỗi khổ in phải có giá cho số lượng từ 1 tấm.");
      }
    }

    List<PrintPriceTier> existing =
        printPriceTierRepository.findByFilmLabIdOrderByPrintSizeIdAscMinQuantityAsc(lab.getId());
    final Map<String, Object> before =
        counts(
            existing.stream().map(PrintPriceTier::getPrintSizeId).distinct().count(),
            existing.size());

    printPriceTierRepository.deleteByFilmLabIdInBulk(lab.getId());
    List<PrintPriceTier> tiers = new ArrayList<>();
    for (PrintSizePriceRequest size : sizes) {
      for (PrintPriceTierRequest tierRequest : size.tiers()) {
        PrintPriceTier tier = new PrintPriceTier();
        tier.setFilmLabId(lab.getId());
        tier.setPrintSizeId(size.printSizeId());
        tier.setMinQuantity(tierRequest.minQuantity());
        tier.setUnitPriceVnd(tierRequest.unitPriceVnd());
        tiers.add(tier);
      }
    }
    printPriceTierRepository.saveAllAndFlush(tiers);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LAB_PRINT_PRICES_UPDATED,
            AuditTargetType.FILM_LAB,
            lab.getId(),
            null,
            before,
            counts(sizes.size(), tiers.size())));
    return new PrintPriceListResponse(allSizePrices(lab.getId()));
  }

  @Override
  @Transactional(readOnly = true)
  public List<PrintSizePriceResponse> getPublicPrintPrices(Long filmLabId) {
    List<PrintPriceTier> tiers =
        printPriceTierRepository.findByFilmLabIdOrderByPrintSizeIdAscMinQuantityAsc(filmLabId);
    if (tiers.isEmpty()) {
      return List.of();
    }
    return printPriceMapper.toSizePriceResponses(
        tiers, printSizeService.getActivePrintSizes(sizeIds(tiers)));
  }

  /** Mọi khổ trong bảng giá của lab, kể cả khổ đã DISCONTINUED. */
  private List<PrintSizePriceResponse> allSizePrices(Long filmLabId) {
    List<PrintPriceTier> tiers =
        printPriceTierRepository.findByFilmLabIdOrderByPrintSizeIdAscMinQuantityAsc(filmLabId);
    if (tiers.isEmpty()) {
      return List.of();
    }
    return printPriceMapper.toSizePriceResponses(
        tiers, printSizeService.getPrintSizes(sizeIds(tiers)));
  }

  /** Khổ trùng trong {@code sizes}, {@code minQuantity} trùng trong một khổ → 400, gom mọi lỗi. */
  private static void validateNoDuplicates(List<PrintSizePriceRequest> sizes) {
    List<FieldViolation> violations = new ArrayList<>();
    Set<Long> seenSizes = new HashSet<>();
    for (int i = 0; i < sizes.size(); i++) {
      PrintSizePriceRequest size = sizes.get(i);
      if (!seenSizes.add(size.printSizeId())) {
        violations.add(
            new FieldViolation(
                SIZES + "[" + i + "].printSizeId", "Khổ in bị khai báo trùng trong bảng giá."));
      }
      Set<Short> seenQuantities = new HashSet<>();
      for (int j = 0; j < size.tiers().size(); j++) {
        if (!seenQuantities.add(size.tiers().get(j).minQuantity())) {
          violations.add(
              new FieldViolation(
                  SIZES + "[" + i + "].tiers[" + j + "].minQuantity",
                  "Số lượng tối thiểu bị trùng trong cùng khổ in."));
        }
      }
    }
    if (!violations.isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Bảng giá in chưa hợp lệ.", Map.of(ERRORS, violations));
    }
  }

  private static List<Long> sizeIds(List<PrintPriceTier> tiers) {
    return tiers.stream().map(PrintPriceTier::getPrintSizeId).distinct().toList();
  }

  private static Map<String, Object> counts(long sizeCount, long tierCount) {
    Map<String, Object> counts = new LinkedHashMap<>();
    counts.put("sizeCount", sizeCount);
    counts.put("tierCount", tierCount);
    return counts;
  }

  private static BusinessException fieldError(ErrorCode errorCode, String field, String message) {
    return new BusinessException(
        errorCode, message, Map.of(ERRORS, List.of(new FieldViolation(field, message))));
  }
}
