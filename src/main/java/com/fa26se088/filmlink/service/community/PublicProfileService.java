package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.dto.community.response.PublicProfileResponse;
import org.springframework.data.domain.Pageable;

/**
 * Trang cá nhân công khai (LI-01). Chỉ tài khoản {@code ACTIVE}, không đang bị khoá tạm, là
 * Photographer, Photography Expert hoặc Film Lab Owner; mọi trường hợp khác → 404 {@code PUBLIC_PROFILE_NOT_FOUND}, không nói lý do.
 */
public interface PublicProfileService {

  PublicProfileResponse getProfile(Long accountId);

  /** Bài Photo Feed đang hiển thị của người đó, mới nhất trước. */
  PageResponse<FeedPostResponse> getFeedPosts(Long viewerId, Long accountId, Pageable pageable);
}
