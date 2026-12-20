package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.dto.community.response.PublicProfileResponse;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.community.PhotoFeedService;
import com.fa26se088.filmlink.service.community.PublicProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PublicProfileServiceImpl implements PublicProfileService {

  private final PublicProfileReader profileReader;
  private final PhotoFeedService photoFeedService;

  @Override
  @Transactional(readOnly = true)
  public PublicProfileResponse getProfile(Long accountId) {
    return profileReader.find(accountId).orElseThrow(PublicProfileServiceImpl::notFound);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedPostResponse> getFeedPosts(
      Long viewerId, Long accountId, Pageable pageable) {
    if (!profileReader.exists(accountId)) {
      throw notFound();
    }
    return photoFeedService.getPostsByAuthor(viewerId, accountId, pageable);
  }

  private static BusinessException notFound() {
    return new BusinessException(
        ErrorCode.PUBLIC_PROFILE_NOT_FOUND, "Không tìm thấy trang cá nhân.");
  }
}
