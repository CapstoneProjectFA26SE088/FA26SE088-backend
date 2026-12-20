package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.net.URI;

/**
 * Tác giả bài feed hoặc bình luận; không lộ email, số điện thoại (NFR-PRI-04). {@code accountId} để
 * FE dẫn sang trang cá nhân công khai (LI-01).
 */
public record FeedAuthorResponse(
    Long accountId, String displayName, URI avatarUrl, UserAccountRole role) {}
