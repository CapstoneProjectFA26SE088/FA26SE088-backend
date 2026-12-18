package com.fa26se088.filmlink.dto.masterdata.response;

import com.fa26se088.filmlink.entity.masterdata.enums.ParameterValueType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterCategory;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import java.time.Instant;

/** Response trả về thông tin chi tiết của một tham số hệ thống kèm nhóm nghiệp vụ. */
public record SystemParameterResponse(
    Long id,
    SystemParameterKey key,
    SystemParameterCategory category,
    String value,
    ParameterValueType valueType,
    String description,
    Integer version,
    Long updatedByAccountId,
    Instant updatedAt) {

  /** Constructor tương thích ngược tự suy ra {@code category} từ {@code key}. */
  public SystemParameterResponse(
      Long id,
      SystemParameterKey key,
      String value,
      ParameterValueType valueType,
      String description,
      Integer version,
      Long updatedByAccountId,
      Instant updatedAt) {
    this(
        id,
        key,
        key != null ? key.getCategory() : null,
        value,
        valueType,
        description,
        version,
        updatedByAccountId,
        updatedAt);
  }
}
