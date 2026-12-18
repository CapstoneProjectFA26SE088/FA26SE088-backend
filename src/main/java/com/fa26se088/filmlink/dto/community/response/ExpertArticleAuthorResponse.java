package com.fa26se088.filmlink.dto.community.response;

import java.net.URI;

/** Tác giả bài Expert; {@code expert} để FE hiện huy hiệu. */
public record ExpertArticleAuthorResponse(String displayName, URI avatarUrl, boolean expert) {}
