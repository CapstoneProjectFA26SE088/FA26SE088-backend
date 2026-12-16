package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.community.ModeratableContentService;
import com.fa26se088.filmlink.service.community.ModeratableContentService.ContentSnapshot;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Tra cổng nội dung theo loại. Loại chưa có cổng → 400 {@code REPORT_TARGET_NOT_SUPPORTED}. */
@Component
class ModeratableContentRegistry {

  private final Map<ModeratableContentType, ModeratableContentService> services;

  ModeratableContentRegistry(List<ModeratableContentService> services) {
    this.services =
        services.stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    ModeratableContentService::targetType, Function.identity()));
  }

  ModeratableContentService require(ModeratableContentType targetType) {
    ModeratableContentService service = services.get(targetType);
    if (service == null) {
      throw new BusinessException(
          ErrorCode.REPORT_TARGET_NOT_SUPPORTED, "Loại nội dung này chưa hỗ trợ báo cáo.");
    }
    return service;
  }

  /** Khoá nội dung tới hết transaction; không tồn tại → 404. */
  ContentSnapshot lock(ModeratableContentType targetType, Long targetId) {
    return require(targetType).lock(targetId).orElseThrow(ModeratableContentRegistry::notFound);
  }

  ContentSnapshot get(ModeratableContentType targetType, Long targetId) {
    return require(targetType).findAll(List.of(targetId)).stream()
        .findFirst()
        .orElseThrow(ModeratableContentRegistry::notFound);
  }

  /** Đọc nội dung nhiều loại, mỗi loại một lần. */
  Map<ContentKey, ContentSnapshot> findAll(Collection<ContentKey> keys) {
    Map<ModeratableContentType, Set<Long>> idsByType =
        keys.stream()
            .collect(
                Collectors.groupingBy(
                    ContentKey::targetType,
                    Collectors.mapping(ContentKey::targetId, Collectors.toSet())));
    Map<ContentKey, ContentSnapshot> result = new HashMap<>();
    idsByType.forEach(
        (type, ids) ->
            require(type)
                .findAll(ids)
                .forEach(content -> result.put(new ContentKey(type, content.targetId()), content)));
    return result;
  }

  static BusinessException notFound() {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Nội dung không còn tồn tại.");
  }

  record ContentKey(ModeratableContentType targetType, Long targetId) {}
}
