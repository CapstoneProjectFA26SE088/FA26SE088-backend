package com.fa26se088.filmlink.dto.community.response;

import java.net.URI;

/** Một ảnh của đánh giá hoặc bài feed; {@code url} là link ký có hạn. */
public record CommunityPhotoResponse(Long id, Short displayOrder, URI url) {}
