package com.fa26se088.filmlink.service.ai.listener;

import com.fa26se088.filmlink.service.ai.KnowledgeBaseIndexer;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * BR-29: tạo / xoá chunk Knowledge Base của bài Expert sau khi community commit (UC42–UC44).
 *
 * <p>{@code NOT_SUPPORTED}: ở pha AFTER_COMMIT transaction cũ vẫn còn gắn với thread; nếu không
 * tách ra, lệnh ghi của indexer sẽ tham gia transaction đã commit và bị mất.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpertArticleKnowledgeBaseListener {

  private final KnowledgeBaseIndexer knowledgeBaseIndexer;

  /** Lỗi chỉ ghi log: thao tác của Moderator / tác giả đã lưu; Admin chạy reindex để bù. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public void onKnowledgeBaseChanged(ExpertArticleKnowledgeBaseChangedEvent event) {
    try {
      switch (event.action()) {
        case INDEX -> knowledgeBaseIndexer.indexArticle(event.articleId());
        case REMOVE -> knowledgeBaseIndexer.removeArticle(event.articleId());
      }
    } catch (RuntimeException ex) {
      log.error(
          "Knowledge Base {} failed for Expert Article {}", event.action(), event.articleId(), ex);
    }
  }
}
