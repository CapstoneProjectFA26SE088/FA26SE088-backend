package com.fa26se088.filmlink.service.masterdata.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.masterdata.request.UpdateSystemParameterRequest;
import com.fa26se088.filmlink.entity.masterdata.SystemParameter;
import com.fa26se088.filmlink.entity.masterdata.enums.ParameterValueType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.masterdata.MasterdataMapper;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.masterdata.SystemParameterRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * UC57, UC54: Func162 validateIntegerParameter, phần nhánh {@code SCAN_QUALITY_*}, gọi qua {@code
 * updateParameter} (method được test là private).
 */
@ExtendWith(MockitoExtension.class)
class SystemParameterAdminScanQualityValidationTest {

  @Mock private SystemParameterRepository systemParameterRepository;
  @Mock private UserAccountRepository userAccountRepository;
  @Mock private AuditLogService auditLogService;

  private SystemParameterAdminServiceImpl adminService;

  @BeforeEach
  void setUp() {
    adminService =
        new SystemParameterAdminServiceImpl(
            systemParameterRepository,
            userAccountRepository,
            auditLogService,
            new MasterdataMapper());
  }

  @Test
  @DisplayName("Func162-UTCID01 validateIntegerParameter accepts SCAN_QUALITY_ENABLED = 0")
  void enabled_zero() {
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_ENABLED, ParameterValueType.INTEGER, "1", "0");
  }

  @Test
  @DisplayName("Func162-UTCID02 validateIntegerParameter accepts SCAN_QUALITY_ENABLED = 1")
  void enabled_one() {
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_ENABLED, ParameterValueType.INTEGER, "0", "1");
  }

  @Test
  @DisplayName("Func162-UTCID03 validateIntegerParameter rejects SCAN_QUALITY_ENABLED = 2")
  void enabled_two() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_ENABLED, ParameterValueType.INTEGER, "1", "2");
  }

  @Test
  @DisplayName("Func162-UTCID04 validateIntegerParameter rejects SCAN_QUALITY_ENABLED = -1")
  void enabled_negative() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_ENABLED, ParameterValueType.INTEGER, "1", "-1");
  }

  @Test
  @DisplayName("Func162-UTCID05 validateIntegerParameter rejects SCAN_QUALITY_ENABLED = abc")
  void enabled_notANumber() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_ENABLED, ParameterValueType.INTEGER, "1", "abc");
  }

  @Test
  @DisplayName("Func162-UTCID06 validateIntegerParameter accepts SCAN_QUALITY_MEAN_LUMA_MIN = 0")
  void meanLumaMin_zero() {
    counterpart(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, "205");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "50", "0");
  }

  @Test
  @DisplayName("Func162-UTCID07 validateIntegerParameter accepts SCAN_QUALITY_MEAN_LUMA_MIN = 255")
  void meanLumaMin_255() {
    // 256 không lưu được trong thực tế: chỉ để tách cận 255 khỏi kiểm tra chéo MIN < MAX.
    counterpart(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, "256");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "50", "255");
  }

  @Test
  @DisplayName("Func162-UTCID08 validateIntegerParameter rejects SCAN_QUALITY_MEAN_LUMA_MIN = 256")
  void meanLumaMin_256() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "50", "256");
  }

  @Test
  @DisplayName("Func162-UTCID09 validateIntegerParameter accepts SCAN_QUALITY_MEAN_LUMA_MIN = 50")
  void meanLumaMin_50() {
    counterpart(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, "205");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "60", "50");
  }

  @Test
  @DisplayName("Func162-UTCID10 validateIntegerParameter rejects SCAN_QUALITY_MEAN_LUMA_MIN = -1")
  void meanLumaMin_negative() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "50", "-1");
  }

  @Test
  @DisplayName("Func162-UTCID11 validateIntegerParameter rejects SCAN_QUALITY_MEAN_LUMA_MAX = 256")
  void meanLumaMax_256() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, ParameterValueType.INTEGER, "205", "256");
  }

  @Test
  @DisplayName("Func162-UTCID12 validateIntegerParameter rejects LAB_REVIEW_EDIT_DAYS = 0")
  void otherKey_zeroStillRejected() {
    assertRejected(
        SystemParameterKey.LAB_REVIEW_EDIT_DAYS, ParameterValueType.INTEGER, "7", "0");
  }

  @Test
  @DisplayName("UC57: SCAN_QUALITY_CLIPPED_MAX_PERCENT (PERCENT) = 30 lưu được qua API Admin")
  void clippedMaxPercent_accepted() {
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_CLIPPED_MAX_PERCENT, ParameterValueType.PERCENT, "25", "30");
  }

  @Test
  @DisplayName("UC57: SCAN_QUALITY_MIN_SHARPNESS (DECIMAL) = 100.00 lưu được qua API Admin")
  void minSharpness_accepted() {
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_MIN_SHARPNESS, ParameterValueType.DECIMAL, "90", "100.00");
  }

  @Test
  @DisplayName("UC57: MEAN_LUMA_MIN phải nhỏ hơn MEAN_LUMA_MAX hiện hành (205)")
  void meanLumaMin_crossCheck() {
    counterpart(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, "205");
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "50", "205");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, ParameterValueType.INTEGER, "50", "204");
  }

  @Test
  @DisplayName("UC57: MEAN_LUMA_MAX phải lớn hơn MEAN_LUMA_MIN hiện hành (50), nhận tới 255")
  void meanLumaMax_crossCheck() {
    counterpart(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, "50");
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, ParameterValueType.INTEGER, "205", "50");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, ParameterValueType.INTEGER, "205", "255");
  }

  @Test
  @DisplayName("UC57: SCAN_QUALITY_LLM_VERIFY_ENABLED từ chối 2, nhận 0")
  void llmVerifyEnabled_zeroOrOne() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED, ParameterValueType.INTEGER, "1", "2");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED, ParameterValueType.INTEGER, "1", "0");
  }

  @Test
  @DisplayName("UC57: SCAN_QUALITY_LOW_DETAIL_STDDEV (DECIMAL) = 12.50 lưu được qua API Admin")
  void lowDetailStdDev_accepted() {
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_LOW_DETAIL_STDDEV,
        ParameterValueType.DECIMAL,
        "12.00",
        "12.50");
  }

  @Test
  @DisplayName("UC57: SCAN_QUALITY_LLM_DAILY_LIMIT từ chối 0, nhận 500")
  void llmDailyLimit_positive() {
    assertRejected(
        SystemParameterKey.SCAN_QUALITY_LLM_DAILY_LIMIT, ParameterValueType.INTEGER, "300", "0");
    assertAccepted(
        SystemParameterKey.SCAN_QUALITY_LLM_DAILY_LIMIT, ParameterValueType.INTEGER, "300", "500");
  }

  /** Giá trị hiện hành của ngưỡng độ sáng còn lại, service đọc để kiểm tra chéo. */
  private void counterpart(SystemParameterKey key, String value) {
    SystemParameter entity = new SystemParameter();
    entity.setKey(key);
    entity.setValue(value);
    lenient().when(systemParameterRepository.findByKey(key)).thenReturn(Optional.of(entity));
  }

  private void assertAccepted(
      SystemParameterKey key, ParameterValueType type, String current, String value) {
    SystemParameter entity = existing(key, type, current);

    adminService.updateParameter(key, new UpdateSystemParameterRequest(value, 0), null);

    assertThat(entity.getValue()).isEqualTo(value);
    verify(systemParameterRepository).saveAndFlush(entity);
    verify(auditLogService).recordSuccess(any(AuditEntry.class));
  }

  /** Bị từ chối thì giá trị giữ nguyên, không lưu, không ghi audit. */
  private void assertRejected(
      SystemParameterKey key, ParameterValueType type, String current, String value) {
    SystemParameter entity = existing(key, type, current);
    UpdateSystemParameterRequest request = new UpdateSystemParameterRequest(value, 0);

    assertThatThrownBy(() -> adminService.updateParameter(key, request, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE));

    assertThat(entity.getValue()).isEqualTo(current);
    verify(systemParameterRepository, never()).saveAndFlush(any());
    verify(systemParameterRepository, never()).save(any());
    verifyNoInteractions(auditLogService);
  }

  private SystemParameter existing(SystemParameterKey key, ParameterValueType type, String value) {
    SystemParameter entity = new SystemParameter();
    entity.setKey(key);
    entity.setValue(value);
    entity.setValueType(type);
    entity.setVersion(0);
    when(systemParameterRepository.findByKey(key)).thenReturn(Optional.of(entity));
    return entity;
  }
}
