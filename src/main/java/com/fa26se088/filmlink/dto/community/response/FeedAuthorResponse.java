package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.net.URI;

/** Tác giả bài feed hoặc bình luận; không lộ id, email (NFR-PRI-04). */
public record FeedAuthorResponse(String displayName, URI avatarUrl, UserAccountRole role) {}
