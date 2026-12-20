package com.fa26se088.filmlink.dto.community.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.net.URI;

/**
 * Người viết đánh giá. {@code accountId} luôn có, để FE dẫn sang trang cá nhân công khai (LI-01).
 * {@code id} cùng giá trị, chỉ có ở API cần đăng nhập, giữ lại cho client cũ.
 */
public record LabReviewAuthorResponse(
    @JsonInclude(JsonInclude.Include.NON_NULL) Long id,
    Long accountId,
    String displayName,
    URI avatarUrl) {}
