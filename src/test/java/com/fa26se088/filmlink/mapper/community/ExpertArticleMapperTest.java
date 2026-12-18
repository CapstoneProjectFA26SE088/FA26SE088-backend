package com.fa26se088.filmlink.mapper.community;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ExpertArticleMapperTest {

  @Test
  @DisplayName("UC42 excerpt: gộp khoảng trắng, nội dung tới 200 ký tự giữ nguyên")
  void excerpt_shortContent() {
    assertThat(ExpertArticleMapper.excerpt("  Dòng một\n\n  dòng   hai "))
        .isEqualTo("Dòng một dòng hai");
    assertThat(ExpertArticleMapper.excerpt("a".repeat(200))).isEqualTo("a".repeat(200));
  }

  @Test
  @DisplayName("UC42 excerpt: nội dung dài cắt còn 200 ký tự, không cắt đôi emoji")
  void excerpt_longContent() {
    assertThat(ExpertArticleMapper.excerpt("a".repeat(201))).isEqualTo("a".repeat(199) + "…");
    String emoji = ExpertArticleMapper.excerpt("📷".repeat(300));
    assertThat(emoji).isEqualTo("📷".repeat(199) + "…");
  }
}
