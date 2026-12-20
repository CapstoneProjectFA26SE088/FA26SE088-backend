package com.fa26se088.filmlink.dto.community.response;

import java.net.URI;

/**
 * Tác giả bài Expert; {@code expert} để FE hiện huy hiệu, {@code accountId} để dẫn sang trang cá nhân
 * công khai (LI-01).
 */
public record ExpertArticleAuthorResponse(
    Long accountId, String displayName, URI avatarUrl, boolean expert) {}
