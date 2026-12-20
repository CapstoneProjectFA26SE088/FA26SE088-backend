package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.net.URI;

/**
 * Tác giả thread hoặc câu trả lời; không có email, số điện thoại (NFR-PRI-04).
 *
 * @param expert BR-02: huy hiệu Expert, suy ra từ role hiện tại
 */
public record ForumAuthorResponse(
    Long accountId, String displayName, URI avatarUrl, UserAccountRole role, boolean expert) {}
