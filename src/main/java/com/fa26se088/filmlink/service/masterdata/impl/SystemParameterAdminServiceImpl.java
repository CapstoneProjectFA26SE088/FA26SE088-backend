package com.fa26se088.filmlink.service.masterdata.impl;

import com.fa26se088.filmlink.config.CacheConfig;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.masterdata.request.UpdateSystemParameterRequest;
import com.fa26se088.filmlink.dto.masterdata.response.SystemParameterResponse;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.SystemParameter;
import com.fa26se088.filmlink.entity.masterdata.enums.ParameterValueType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.masterdata.MasterdataMapper;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.masterdata.SystemParameterRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterAdminService;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SystemParameterAdminServiceImpl implements SystemParameterAdminService {

  private final SystemParameterRepository systemParameterRepository;
  private final UserAccountRepository userAccountRepository;
  private final AuditLogService auditLogService;
  private final MasterdataMapper masterdataMapper;

  @Override
  @Transactional(readOnly = true)
  public List<SystemParameterResponse> getAllParameters() {
    return systemParameterRepository.findAllByOrderByKeyAsc().stream()
        .map(masterdataMapper::toResponse)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public SystemParameterResponse getParameter(SystemParameterKey key) {
    SystemParameter entity = findEntity(key);
    return masterdataMapper.toResponse(entity);
  }

  @Override
  @Transactional
  @CacheEvict(cacheNames = CacheConfig.CACHE_SYSTEM_PARAMETERS, allEntries = true)
  public SystemParameterResponse updateParameter(
      SystemParameterKey key, UpdateSystemParameterRequest request, Long adminAccountId) {
    SystemParameter entity = findEntity(key);

    // 0. EMBEDDING_MODEL không sửa qua UI: đổi model mà không re-embed thì chatbot không tìm được
    //    chunk nào (chunk lưu theo model) và query/index chỉ khớp 1536 chiều.
    if (key == SystemParameterKey.EMBEDDING_MODEL) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_READ_ONLY,
          "Không được sửa EMBEDDING_MODEL trên màn hình tham số. Đổi model embedding phải re-embed"
              + " toàn bộ Knowledge Base theo quy trình \"Embedding storage\" ở header cụm 5"
              + " (thêm dòng chunk và index mới cho model mới, có migration).");
    }

    // 1. Kiểm tra Optimistic Locking
    if (!entity.getVersion().equals(request.version())) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_CONFLICT,
          "Tham số hệ thống đã được cập nhật bởi một Admin khác. Vui lòng tải lại trang và thử lại.",
          Map.of(
              "currentVersion", entity.getVersion(),
              "submittedVersion", request.version()));
    }

    String newValue = request.value().trim();

    // 2. Kiểm tra miền giá trị và các ràng buộc nghiệp vụ (BR-38)
    validateParameterValue(key, entity.getValueType(), newValue);

    // 3. Snapshot dữ liệu trước thay đổi
    Map<String, Object> before = toSnapshot(entity);

    // 4. Cập nhật dữ liệu
    entity.setValue(newValue);
    if (adminAccountId != null) {
      UserAccount admin = userAccountRepository.findById(adminAccountId).orElse(null);
      entity.setUpdatedBy(admin);
    }
    systemParameterRepository.saveAndFlush(entity);

    // 5. Snapshot dữ liệu sau thay đổi
    Map<String, Object> after = toSnapshot(entity);

    // 6. Ghi Audit Log thành công
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.SYSTEM_PARAMETER_UPDATED,
            AuditTargetType.SYSTEM_PARAMETER,
            entity.getId(),
            null,
            before,
            after));

    return masterdataMapper.toResponse(entity);
  }

  private void validateParameterValue(
      SystemParameterKey key, ParameterValueType valueType, String value) {
    switch (valueType) {
      case INTEGER -> validateIntegerParameter(key, value);
      case PERCENT -> validatePercentParameter(key, value);
      case DECIMAL -> validateDecimalParameter(key, value);
      case STRING -> validateStringParameter(key, value);
    }
  }

  private void validateIntegerParameter(SystemParameterKey key, String value) {
    int intVal;
    try {
      intVal = Integer.parseInt(value);
    } catch (NumberFormatException ex) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          "Giá trị tham số " + key.name() + " phải là số nguyên hợp lệ.");
    }

    if (key == SystemParameterKey.BILLING_DUE_DAY_OF_MONTH) {
      if (intVal < 1 || intVal > 28) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Ngày đến hạn thanh toán công nợ phải nằm trong khoảng từ ngày 1 đến ngày 28 (BR-20).");
      }
    } else if (key == SystemParameterKey.SANCTION_LEVEL_1_DAYS
        || key == SystemParameterKey.SANCTION_LEVEL_2_DAYS
        || key == SystemParameterKey.SANCTION_LEVEL_3_DAYS) {
      if (intVal <= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Số ngày áp dụng chế tài phải là số nguyên dương (> 0).");
      }
      validateSanctionLevelsOrder(key, intVal);
    } else if (key == SystemParameterKey.CHATBOT_MAX_CITATIONS) {
      if (intVal < 1 || intVal > 3) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Số trích dẫn tối đa của Chatbot phải từ 1 đến 3: CHECK ck_chatbot_messages_citations của"
                + " bảng chatbot_messages chỉ cho phép tối đa 3 trích dẫn mỗi câu trả lời (UC19).");
      }
    } else if (key == SystemParameterKey.FREE_STORAGE_QUOTA_GB
        || key == SystemParameterKey.CHATBOT_DAILY_QUESTION_QUOTA
        || key == SystemParameterKey.RPE_OPTICAL_CLA_OFFSET_VND) {
      if (intVal < 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Giá trị tham số " + key.name() + " không được là số âm.");
      }
    } else if (key == SystemParameterKey.SCAN_QUALITY_ENABLED
        || key == SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED) {
      if (intVal != 0 && intVal != 1) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            key.name() + " chỉ nhận 0 (tắt) hoặc 1 (bật) (UC57).");
      }
    } else if (key == SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN
        || key == SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX) {
      if (intVal < 0 || intVal > 255) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Ngưỡng độ sáng trung bình phải nằm trong khoảng 0–255 (UC57, BR-30).");
      }
      int meanLumaMin =
          key == SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN
              ? intVal
              : getExistingIntValue(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN);
      int meanLumaMax =
          key == SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX
              ? intVal
              : getExistingIntValue(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX);
      if (meanLumaMin >= meanLumaMax) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "SCAN_QUALITY_MEAN_LUMA_MIN phải nhỏ hơn SCAN_QUALITY_MEAN_LUMA_MAX (giá trị dự kiến: "
                + meanLumaMin
                + " < "
                + meanLumaMax
                + ") (UC57, BR-30).");
      }
    } else {
      if (intVal <= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Thời hạn tham số " + key.name() + " phải là số nguyên dương (> 0).");
      }
    }
  }

  private void validateSanctionLevelsOrder(SystemParameterKey currentKey, int newIntValue) {
    int s1 =
        (currentKey == SystemParameterKey.SANCTION_LEVEL_1_DAYS)
            ? newIntValue
            : getExistingIntValue(SystemParameterKey.SANCTION_LEVEL_1_DAYS);
    int s2 =
        (currentKey == SystemParameterKey.SANCTION_LEVEL_2_DAYS)
            ? newIntValue
            : getExistingIntValue(SystemParameterKey.SANCTION_LEVEL_2_DAYS);
    int s3 =
        (currentKey == SystemParameterKey.SANCTION_LEVEL_3_DAYS)
            ? newIntValue
            : getExistingIntValue(SystemParameterKey.SANCTION_LEVEL_3_DAYS);

    if (s1 >= s2 || s2 >= s3) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          String.format(
              "Ngưỡng chế tài phải tăng dần nghiêm ngặt: Mức 1 < Mức 2 < Mức 3 (giá trị dự kiến: %d < %d < %d).",
              s1, s2, s3));
    }
  }

  private int getExistingIntValue(SystemParameterKey key) {
    SystemParameter param = findEntity(key);
    try {
      return Integer.parseInt(param.getValue().trim());
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private void validatePercentParameter(SystemParameterKey key, String value) {
    BigDecimal percentVal;
    try {
      percentVal = new BigDecimal(value.trim());
    } catch (NumberFormatException ex) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          "Giá trị tham số tỉ lệ phần trăm phải là số hợp lệ.");
    }

    BigDecimal zero = BigDecimal.ZERO;
    BigDecimal thirty = BigDecimal.valueOf(30);
    BigDecimal fifty = BigDecimal.valueOf(50);
    BigDecimal hundred = BigDecimal.valueOf(100);

    if (key == SystemParameterKey.DEFAULT_COMMISSION_RATE) {
      if (percentVal.compareTo(zero) < 0 || percentVal.compareTo(thirty) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Tỉ lệ hoa hồng mặc định của sàn phải nằm trong khoảng từ 0% đến 30% (BR-10).");
      }
    } else if (key == SystemParameterKey.CONSIGNMENT_COMMISSION_RATE) {
      if (percentVal.compareTo(zero) < 0 || percentVal.compareTo(fifty) >= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Tỉ lệ hoa hồng nền tảng ký gửi phải nằm trong khoảng [0%, 50%) để đảm bảo tổng phí và"
                + " hoa hồng nhỏ hơn 100% (BR-54, BR-55).");
      }
    } else if (key == SystemParameterKey.CONSIGNMENT_FEE_RATE) {
      if (percentVal.compareTo(zero) < 0 || percentVal.compareTo(fifty) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Tỉ lệ phí ký gửi mặc định của Lab phải nằm trong khoảng từ 0% đến 50% (BR-54).");
      }
    } else if (key == SystemParameterKey.ORDER_CANCELLATION_FEE_RATE) {
      if (percentVal.compareTo(zero) < 0 || percentVal.compareTo(hundred) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Tỉ lệ phí hủy đơn phải nằm trong khoảng từ 0% đến 100% (BR-38).");
      }
    } else {
      if (percentVal.compareTo(zero) < 0 || percentVal.compareTo(hundred) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Tỉ lệ phần trăm phải nằm trong khoảng từ 0% đến 100%.");
      }
    }
  }

  private void validateDecimalParameter(SystemParameterKey key, String value) {
    BigDecimal decimalVal;
    try {
      decimalVal = new BigDecimal(value);
    } catch (NumberFormatException ex) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          "Giá trị tham số " + key.name() + " phải là số thập phân hợp lệ.");
    }
    if (decimalVal.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          "Giá trị tham số " + key.name() + " không được là số âm.");
    }
    validateRpeDecimalParameter(key, decimalVal);
  }

  private void validateRpeDecimalParameter(SystemParameterKey key, BigDecimal val) {
    BigDecimal zero = BigDecimal.ZERO;
    BigDecimal one = BigDecimal.ONE;
    if (key == SystemParameterKey.RPE_CONF_WEIGHT_SAMPLE
        || key == SystemParameterKey.RPE_CONF_WEIGHT_MATCH
        || key == SystemParameterKey.RPE_CONF_WEIGHT_CONDITION
        || key == SystemParameterKey.RPE_CONF_WEIGHT_RECENCY) {
      if (val.compareTo(zero) < 0 || val.compareTo(one) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Trọng số tin cậy " + key.name() + " phải nằm trong khoảng [0, 1].");
      }
      validateConfidenceWeightsPositiveSum(key, val);
    } else if (key == SystemParameterKey.RPE_CONF_GAMMA_ASK) {
      BigDecimal gammaCeiling = new BigDecimal("0.833");
      if (val.compareTo(zero) < 0 || val.compareTo(gammaCeiling) >= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Hệ số phạt giá rao bán RPE_CONF_GAMMA_ASK phải nằm trong khoảng [0, 0.833) (Algo 5).");
      }
    } else if (key == SystemParameterKey.RPE_CONF_TIER_MEDIUM_MIN
        || key == SystemParameterKey.RPE_CONF_TIER_HIGH_MIN) {
      if (val.compareTo(zero) <= 0 || val.compareTo(one) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Ngưỡng phân hạng tin cậy " + key.name() + " phải nằm trong khoảng (0, 1].");
      }
      BigDecimal mediumMin =
          key == SystemParameterKey.RPE_CONF_TIER_MEDIUM_MIN
              ? val
              : getExistingDecimalValue(
                  SystemParameterKey.RPE_CONF_TIER_MEDIUM_MIN, new BigDecimal("0.55"));
      BigDecimal highMin =
          key == SystemParameterKey.RPE_CONF_TIER_HIGH_MIN
              ? val
              : getExistingDecimalValue(
                  SystemParameterKey.RPE_CONF_TIER_HIGH_MIN, new BigDecimal("0.75"));
      if (mediumMin.compareTo(highMin) >= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Ngưỡng tin cậy phải thỏa 0 < RPE_CONF_TIER_MEDIUM_MIN < RPE_CONF_TIER_HIGH_MIN <= 1.");
      }
    } else if (key == SystemParameterKey.RPE_TUKEY_K_SOFT
        || key == SystemParameterKey.RPE_TUKEY_K_EXTREME) {
      if (val.compareTo(zero) <= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Hệ số Tukey " + key.name() + " phải lớn hơn 0.");
      }
      BigDecimal kSoft =
          key == SystemParameterKey.RPE_TUKEY_K_SOFT
              ? val
              : getExistingDecimalValue(
                  SystemParameterKey.RPE_TUKEY_K_SOFT, new BigDecimal("1.50"));
      BigDecimal kExtreme =
          key == SystemParameterKey.RPE_TUKEY_K_EXTREME
              ? val
              : getExistingDecimalValue(
                  SystemParameterKey.RPE_TUKEY_K_EXTREME, new BigDecimal("3.00"));
      if (kSoft.compareTo(kExtreme) >= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Hệ số Tukey phải thỏa 0 < RPE_TUKEY_K_SOFT < RPE_TUKEY_K_EXTREME.");
      }
    } else if (key == SystemParameterKey.RPE_DEDUP_SPAM_RATIO_THRESHOLD) {
      if (val.compareTo(zero) <= 0 || val.compareTo(one) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Ngưỡng cảnh báo spam RPE_DEDUP_SPAM_RATIO_THRESHOLD phải nằm trong khoảng (0, 1].");
      }
    } else if (key == SystemParameterKey.RPE_DISPERSION_HIGH_THRESHOLD) {
      if (val.compareTo(zero) <= 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Ngưỡng phân tán RPE_DISPERSION_HIGH_THRESHOLD phải lớn hơn 0.");
      }
    } else if (key == SystemParameterKey.RPE_GRADE_FACTOR_A
        || key == SystemParameterKey.RPE_GRADE_FACTOR_B
        || key == SystemParameterKey.RPE_GRADE_FACTOR_C
        || key == SystemParameterKey.RPE_GRADE_FACTOR_D) {
      if (val.compareTo(zero) <= 0 || val.compareTo(one) > 0) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "Hệ số tình trạng " + key.name() + " phải nằm trong khoảng (0, 1].");
      }
    }
  }

  private void validateConfidenceWeightsPositiveSum(SystemParameterKey currentKey, BigDecimal val) {
    BigDecimal w1 =
        currentKey == SystemParameterKey.RPE_CONF_WEIGHT_SAMPLE
            ? val
            : getExistingDecimalValue(
                SystemParameterKey.RPE_CONF_WEIGHT_SAMPLE, new BigDecimal("0.35"));
    BigDecimal w2 =
        currentKey == SystemParameterKey.RPE_CONF_WEIGHT_MATCH
            ? val
            : getExistingDecimalValue(
                SystemParameterKey.RPE_CONF_WEIGHT_MATCH, new BigDecimal("0.25"));
    BigDecimal w3 =
        currentKey == SystemParameterKey.RPE_CONF_WEIGHT_CONDITION
            ? val
            : getExistingDecimalValue(
                SystemParameterKey.RPE_CONF_WEIGHT_CONDITION, new BigDecimal("0.25"));
    BigDecimal w4 =
        currentKey == SystemParameterKey.RPE_CONF_WEIGHT_RECENCY
            ? val
            : getExistingDecimalValue(
                SystemParameterKey.RPE_CONF_WEIGHT_RECENCY, new BigDecimal("0.15"));
    if (w1.add(w2).add(w3).add(w4).compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          "Tổng 4 trọng số tin cậy RPE_CONF_WEIGHT_* phải lớn hơn 0 (Algo 5).");
    }
  }

  private BigDecimal getExistingDecimalValue(SystemParameterKey key, BigDecimal fallback) {
    return systemParameterRepository
        .findByKey(key)
        .map(
            p -> {
              try {
                return new BigDecimal(p.getValue().trim());
              } catch (NumberFormatException ex) {
                return fallback;
              }
            })
        .orElse(fallback);
  }

  private void validateStringParameter(SystemParameterKey key, String value) {
    if (value.isBlank()) {
      throw new BusinessException(
          ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
          "Giá trị tham số " + key.name() + " không được để trống.");
    }
    if (key == SystemParameterKey.RPE_QUANTILE_METHOD) {
      if (!"LINEAR_INTERPOLATION".equals(value) && !"NEAREST_RANK".equals(value)) {
        throw new BusinessException(
            ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE,
            "RPE_QUANTILE_METHOD chỉ chấp nhận LINEAR_INTERPOLATION hoặc NEAREST_RANK.");
      }
    }
  }

  private Map<String, Object> toSnapshot(SystemParameter entity) {
    Map<String, Object> snapshot = new LinkedHashMap<>();
    snapshot.put("key", entity.getKey().name());
    snapshot.put("value", entity.getValue());
    snapshot.put("valueType", entity.getValueType().name());
    snapshot.put("version", entity.getVersion());
    if (entity.getUpdatedBy() != null) {
      snapshot.put("updatedByAccountId", entity.getUpdatedBy().getId());
    }
    return snapshot;
  }

  private SystemParameter findEntity(SystemParameterKey key) {
    return systemParameterRepository
        .findByKey(key)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.SYSTEM_PARAMETER_NOT_FOUND,
                    "Không tìm thấy tham số hệ thống: " + key.name()));
  }
}
