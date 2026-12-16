package com.fa26se088.filmlink.mapper.community;

import com.fa26se088.filmlink.dto.community.response.ExpertArticleAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.community.ExpertArticle;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import org.springframework.stereotype.Component;

/** Chuyển bài Expert sang DTO. */
@Component
public class ExpertArticleMapper {

  static final int MAX_EXCERPT_LENGTH = 200;

  /** {@code withContent} false: danh sách, chỉ trả {@code excerpt}. */
  public ExpertArticleResponse toResponse(
      ExpertArticle article,
      ExpertArticleAuthorResponse author,
      boolean withContent,
      boolean withRejectionReason,
      boolean editable) {
    return new ExpertArticleResponse(
        article.getId(),
        article.getTitle(),
        article.getCategory(),
        withContent ? article.getContent() : null,
        excerpt(article.getContent()),
        article.getStatus(),
        article.getKbStatus(),
        article.getKbStatus() == ExpertArticleKbStatus.APPROVED,
        withRejectionReason ? article.getKbRejectionReason() : null,
        author,
        article.getCreatedAt(),
        article.getUpdatedAt(),
        article.getVersion(),
        editable);
  }

  /** Gộp khoảng trắng, cắt còn {@value #MAX_EXCERPT_LENGTH} ký tự, tính cả dấu "…". */
  static String excerpt(String content) {
    String text = content.strip().replaceAll("\\s+", " ");
    if (text.codePointCount(0, text.length()) <= MAX_EXCERPT_LENGTH) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, MAX_EXCERPT_LENGTH - 1)).stripTrailing()
        + "…";
  }
}
