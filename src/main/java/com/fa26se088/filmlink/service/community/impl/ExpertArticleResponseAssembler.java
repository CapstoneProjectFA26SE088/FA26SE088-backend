package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.ExpertArticle;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import com.fa26se088.filmlink.mapper.community.ExpertArticleMapper;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

/** Dựng response bài Expert theo người xem; dùng chung cho tác giả, công khai và Moderator. */
@Component
@RequiredArgsConstructor
class ExpertArticleResponseAssembler {

  private final CommunityProfileReader profileReader;
  private final ExpertArticleMapper expertArticleMapper;

  /** Chi tiết một bài, có {@code content}. {@code viewer} null khi không đăng nhập. */
  ExpertArticleResponse toDetail(ExpertArticle article, AuthenticatedAccount viewer) {
    Long authorId = article.getAuthorAccountId();
    AuthorProfile author = profileReader.findAuthors(Set.of(authorId)).get(authorId);
    return toResponse(article, author, viewer, true);
  }

  /** Danh sách, không có {@code content}; nạp tác giả một lần cho cả trang. */
  PageResponse<ExpertArticleResponse> toPage(
      Page<ExpertArticle> page, AuthenticatedAccount viewer) {
    Map<Long, AuthorProfile> authors =
        profileReader.findAuthors(
            page.getContent().stream()
                .map(ExpertArticle::getAuthorAccountId)
                .collect(Collectors.toSet()));
    return PageResponse.from(
        page,
        article -> toResponse(article, authors.get(article.getAuthorAccountId()), viewer, false));
  }

  private ExpertArticleResponse toResponse(
      ExpertArticle article,
      AuthorProfile author,
      AuthenticatedAccount viewer,
      boolean withContent) {
    boolean isAuthor = viewer != null && viewer.id().equals(article.getAuthorAccountId());
    return expertArticleMapper.toResponse(
        article,
        new ExpertArticleAuthorResponse(
            author.id(),
            author.displayName(),
            author.avatarUrl(),
            author.role() == UserAccountRole.PHOTOGRAPHY_EXPERT),
        withContent,
        isAuthor || isModerator(viewer),
        isAuthor && article.getStatus() == ExpertArticleStatus.PUBLISHED);
  }

  /** BR-05: Admin có mọi quyền của Moderator. */
  private static boolean isModerator(AuthenticatedAccount viewer) {
    return viewer != null
        && (viewer.role() == UserAccountRole.MODERATOR || viewer.role() == UserAccountRole.ADMIN);
  }
}
