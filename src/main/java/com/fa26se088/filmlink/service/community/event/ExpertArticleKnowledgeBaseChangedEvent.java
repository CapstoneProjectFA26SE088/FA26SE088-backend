package com.fa26se088.filmlink.service.community.event;

/**
 * Bài Expert vào hoặc ra khỏi Knowledge Base của chatbot (UC42–UC44, BR-29). Community phát trong
 * transaction; domain {@code ai} (tầng trên) lắng nghe sau khi commit để tạo / xoá chunk.
 */
public record ExpertArticleKnowledgeBaseChangedEvent(Long articleId, Action action) {

  /** Việc cần làm với chunk của bài. */
  public enum Action {
    /** Bài vừa được duyệt: tạo chunk và embedding. */
    INDEX,
    /** Bài vừa rời Knowledge Base: xoá chunk. */
    REMOVE
  }
}
