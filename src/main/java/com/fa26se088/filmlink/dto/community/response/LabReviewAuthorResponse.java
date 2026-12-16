package com.fa26se088.filmlink.dto.community.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.net.URI;

/**
 * Người viết đánh giá. {@code id} chỉ có ở API cần đăng nhập; API công khai không có trường này
 * (NFR-PRI-04).
 */
public record LabReviewAuthorResponse(
    @JsonInclude(JsonInclude.Include.NON_NULL) Long id, String displayName, URI avatarUrl) {}
