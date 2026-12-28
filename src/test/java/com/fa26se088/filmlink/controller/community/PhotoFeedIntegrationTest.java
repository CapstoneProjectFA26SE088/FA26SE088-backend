package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.utils.TestImages;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/** F2: Photo Feed và bài PR của lab (UC39, N-06) theo SPEC Community F1-F2 v0.1. */
class PhotoFeedIntegrationTest extends CommunityIntegrationTestBase {

  private static final String POSTS = "/api/v1/feed/posts";
  private static final String PUBLIC_POSTS = "/api/v1/public/feed/posts";

  // ---------------------------------------------------------------- đăng

  @Test
  @DisplayName("UC39 Photographer đăng bài 2 ảnh, phim trong danh mục, gắn lab → 201, labPost = false")
  void create_byPhotographer() throws Exception {
    long stockId = filmStock("Portra 400");
    String data =
        """
        {"caption":"Chiều Sài Gòn","filmStockId":%d,"filmStockNameText":null,
         "camera":"Nikon FM2","filmLabId":%d}
        """
            .formatted(stockId, labId);

    create(photographer, data, images("images", 2))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.labPost").value(false))
        .andExpect(jsonPath("$.author.displayName").value("Lab Tester"))
        .andExpect(jsonPath("$.author.avatarUrl", nullValue()))
        .andExpect(jsonPath("$.author.role").value("PHOTOGRAPHER"))
        .andExpect(jsonPath("$.author.id").doesNotExist())
        .andExpect(jsonPath("$.lab.id").value(labId))
        .andExpect(jsonPath("$.lab.name").value("Community Lab"))
        .andExpect(jsonPath("$.caption").value("Chiều Sài Gòn"))
        .andExpect(jsonPath("$.filmStock.id").value(stockId))
        .andExpect(jsonPath("$.filmStock.name").value("Kodak Portra 400"))
        .andExpect(jsonPath("$.filmStockNameText", nullValue()))
        .andExpect(jsonPath("$.camera").value("Nikon FM2"))
        .andExpect(jsonPath("$.images", hasSize(2)))
        .andExpect(jsonPath("$.images[1].displayOrder").value(2))
        .andExpect(jsonPath("$.images[0].url", containsString("feed-photo")))
        .andExpect(jsonPath("$.likeCount").value(0))
        .andExpect(jsonPath("$.commentCount").value(0))
        .andExpect(jsonPath("$.likedByMe").value(false))
        .andExpect(jsonPath("$.status").value("VISIBLE"))
        .andExpect(jsonPath("$.createdAt").isNotEmpty())
        .andExpect(jsonPath("$.editable").value(true));
  }

  @Test
  @DisplayName("UC39 Film Lab Owner đăng bài: filmLabId bị ép về lab của mình, labPost = true")
  void create_byLabOwner_forcesOwnLab() throws Exception {
    UserAccount otherOwner = account(UserAccountRole.FILM_LAB_OWNER);
    long otherLab = lab(otherOwner, "Other Lab");

    long postId =
        idOf(
            create(owner, "{\"filmLabId\":" + otherLab + "}", images("images", 1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.labPost").value(true))
                .andExpect(jsonPath("$.lab.id").value(labId))
                .andExpect(jsonPath("$.author.role").value("FILM_LAB_OWNER")));
    callJson(put(POSTS + "/" + postId), owner, "{\"filmLabId\":" + otherLab + "}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lab.id").value(labId));
  }

  @Test
  @DisplayName("UC39 10 ảnh → 201; 0 ảnh, 11 ảnh → 400 FEED_IMAGE_COUNT_INVALID trường images")
  void create_imageCount() throws Exception {
    create(photographer, "{}", images("images", 10))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.images", hasSize(10)));
    for (int count : new int[] {0, 11}) {
      create(photographer, "{}", images("images", count))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("FEED_IMAGE_COUNT_INVALID"))
          .andExpect(jsonPath("$.errors[0].field").value("images"));
    }
  }

  @Test
  @DisplayName("UC39 ảnh sai định dạng hoặc > 10 MB → 400 MSG08, không lưu bài")
  void create_invalidImage() throws Exception {
    byte[] big = Arrays.copyOf(png(), 10 * MB + 1);
    for (byte[] bad : List.of("GIF89a".getBytes(), big)) {
      create(photographer, "{}", image("images", png()), image("images", bad))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
          .andExpect(jsonPath("$.messageCode").value("MSG08"))
          .andExpect(jsonPath("$.errors[0].field").value("images"));
    }
    assertThat(
            count(
                "SELECT count(*) FROM photo_feed_posts WHERE author_account_id = ?",
                photographer.getId()))
        .isZero();
  }

  @Test
  @DisplayName("UC39 ảnh feed có GPS, Orientation = 6 → lưu không còn EXIF và đã xoay đúng")
  void create_stripsImageMetadata() throws Exception {
    long postId =
        idOf(
            create(photographer, "{}", image("images", TestImages.jpegWithExif(6)))
                .andExpect(status().isCreated()));
    assertStrippedAndRotated(
        "SELECT blob_key FROM photo_feed_post_images WHERE photo_feed_post_id = ?", postId);
  }

  @Test
  @DisplayName("UC39 ảnh quá 25 triệu điểm ảnh → 400 MSG08, thông báo nêu giới hạn")
  void create_tooManyPixels() throws Exception {
    BufferedImage large = new BufferedImage(5001, 5000, BufferedImage.TYPE_BYTE_GRAY);
    create(photographer, "{}", image("images", TestImages.encode(large, "png")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageCode").value("MSG08"))
        .andExpect(jsonPath("$.errors[0].field").value("images"))
        .andExpect(jsonPath("$.errors[0].message", containsString("25 triệu điểm ảnh")));
  }

  @Test
  @DisplayName("UC39 gửi cả filmStockId và filmStockNameText → 400; phim, lab không tồn tại → 400 / 404")
  void create_invalidTags() throws Exception {
    long stockId = filmStock("Portra 400");
    create(
            photographer,
            "{\"filmStockId\":" + stockId + ",\"filmStockNameText\":\"Phim lạ\"}",
            images("images", 1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("FEED_FILM_STOCK_CONFLICT"));
    create(photographer, "{\"filmStockId\":999999999}", images("images", 1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("filmStockId"));
    create(photographer, "{\"filmLabId\":999999999}", images("images", 1))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
    create(photographer, "{\"caption\":\"" + "a".repeat(2001) + "\"}", images("images", 1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("caption"));
  }

  @ParameterizedTest
  @EnumSource(
      value = UserAccountRole.class,
      names = {"ADMIN", "MODERATOR"})
  @DisplayName("UC39 Admin / Moderator đăng bài → 403")
  void create_forbiddenRoles(UserAccountRole role) throws Exception {
    create(account(role), "{}", images("images", 1))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
  }

  // ---------------------------------------------------------------- sửa, gỡ

  @Test
  @DisplayName("UC39 tác giả sửa caption và tag, ảnh giữ nguyên; người khác → 404")
  void update() throws Exception {
    long postId = publish(photographer, "{\"caption\":\"Cũ\",\"camera\":\"Nikon FM2\"}");

    callJson(
            put(POSTS + "/" + postId),
            photographer,
            "{\"caption\":\"Mới\",\"filmStockNameText\":\" Phim tự cuộn \"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.caption").value("Mới"))
        .andExpect(jsonPath("$.filmStockNameText").value("Phim tự cuộn"))
        .andExpect(jsonPath("$.camera", nullValue()))
        .andExpect(jsonPath("$.images", hasSize(1)));
    callJson(
            put(POSTS + "/" + postId),
            photographer,
            "{\"filmStockId\":" + filmStock("Portra 400") + ",\"filmStockNameText\":\"x\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("FEED_FILM_STOCK_CONFLICT"));
    callJson(put(POSTS + "/" + postId), owner, "{\"caption\":\"Chiếm\"}")
        .andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("UC39 gỡ bài → REMOVED, không xoá vật lý, không còn ở feed; gỡ lại vẫn 204, audit một lần")
  void remove() throws Exception {
    long postId = publish(photographer, "{\"filmLabId\":" + labId + "}");
    call(delete(POSTS + "/" + postId), owner).andExpect(status().isNotFound());

    call(delete(POSTS + "/" + postId), photographer).andExpect(status().isNoContent());
    call(delete(POSTS + "/" + postId), photographer).andExpect(status().isNoContent());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM photo_feed_posts WHERE id = ?", String.class, postId))
        .isEqualTo("REMOVED");
    assertAudited("FEED_POST_REMOVED", "PHOTO_FEED_POST", postId, 1);
    assertThat(ids(fetch(PUBLIC_POSTS + "?filmLabId=" + labId, null))).isEmpty();
    fetch(PUBLIC_POSTS + "/" + postId, photographer).andExpect(status().isNotFound());
    fetch(PUBLIC_POSTS + "/" + postId + "/comments", null).andExpect(status().isNotFound());
    fetch("/api/v1/me/feed/posts", photographer)
        .andExpect(jsonPath("$.content[0].id").value(postId))
        .andExpect(jsonPath("$.content[0].status").value("REMOVED"));
    callJson(put(POSTS + "/" + postId), photographer, "{}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FEED_POST_NOT_VISIBLE"));
  }

  // ---------------------------------------------------------------- xem

  @Test
  @DisplayName("UC39 feed công khai: lọc type / phim / lab, mới nhất trước; bài PR ở trang lab")
  void feed_filters() throws Exception {
    long stockId = filmStock("Portra 400");
    long userPost =
        publish(photographer, "{\"filmLabId\":" + labId + ",\"filmStockId\":" + stockId + "}");
    final long labPost = publish(owner, "{\"caption\":\"Khuyến mãi\"}");
    jdbcTemplate.update(
        "UPDATE photo_feed_posts SET created_at = now() - interval '1 day' WHERE id = ?", userPost);
    long hidden = publish(owner, "{}");
    jdbcTemplate.update("UPDATE photo_feed_posts SET status = 'HIDDEN' WHERE id = ?", hidden);
    String byLab = PUBLIC_POSTS + "?filmLabId=" + labId;

    assertThat(ids(fetch(byLab, null))).containsExactly(labPost, userPost);
    assertThat(ids(fetch(byLab + "&type=LAB", null))).containsExactly(labPost);
    assertThat(ids(fetch(byLab + "&type=USER", null))).containsExactly(userPost);
    assertThat(ids(fetch(byLab + "&filmStockId=" + stockId, null))).containsExactly(userPost);
    assertThat(ids(fetch(PUBLIC_POSTS + "?type=LAB&size=100", null)))
        .contains(labPost)
        .doesNotContain(userPost);
    assertThat(ids(fetch("/api/v1/public/film-labs/" + labId + "/posts", null)))
        .containsExactly(labPost);
    fetch("/api/v1/public/film-labs/999999999/posts", null).andExpect(status().isNotFound());
    fetch(PUBLIC_POSTS + "?type=KHAC", null).andExpect(status().isBadRequest());
    fetch(byLab + "&page=1&size=1", null)
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value(userPost));
  }

  @Test
  @DisplayName("UC39 chi tiết bài: có token thì điền likedByMe, editable; không token đều false")
  void detail_recognisesCaller() throws Exception {
    long postId = publish(photographer, "{}");
    call(put(POSTS + "/" + postId + "/like"), owner).andExpect(status().isOk());
    String path = PUBLIC_POSTS + "/" + postId;

    fetch(path, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.likeCount").value(1))
        .andExpect(jsonPath("$.likedByMe").value(false))
        .andExpect(jsonPath("$.editable").value(false));
    fetch(path, owner)
        .andExpect(jsonPath("$.likedByMe").value(true))
        .andExpect(jsonPath("$.editable").value(false));
    fetch(path, photographer)
        .andExpect(jsonPath("$.likedByMe").value(false))
        .andExpect(jsonPath("$.editable").value(true));
  }

  @Test
  @DisplayName("UC39 GET /me/feed/posts chỉ có bài của mình; không token → 401")
  void myPosts() throws Exception {
    long mine = publish(photographer, "{}");
    publish(owner, "{}");
    assertThat(ids(fetch("/api/v1/me/feed/posts", photographer))).containsExactly(mine);
    fetch("/api/v1/me/feed/posts", null).andExpect(status().isUnauthorized());
  }

  // ---------------------------------------------------------------- thích

  @Test
  @DisplayName("UC39 like 2 lần vẫn 1 lượt; bỏ thích 2 lần về 0; không token → 401")
  void like_isIdempotent() throws Exception {
    String path = POSTS + "/" + publish(photographer, "{}") + "/like";
    for (int i = 0; i < 2; i++) {
      call(put(path), owner)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.likeCount").value(1))
          .andExpect(jsonPath("$.likedByMe").value(true));
    }
    for (int i = 0; i < 2; i++) {
      call(delete(path), owner)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.likeCount").value(0))
          .andExpect(jsonPath("$.likedByMe").value(false));
    }
    call(put(path), null).andExpect(status().isUnauthorized());
  }

  @ParameterizedTest
  @ValueSource(strings = {"HIDDEN", "REMOVED"})
  @DisplayName("UC39 like / bình luận bài đã ẩn / gỡ → 409; bài không tồn tại → 404")
  void interact_withInvisiblePost(String postStatus) throws Exception {
    long postId = publish(photographer, "{}");
    jdbcTemplate.update(
        "UPDATE photo_feed_posts SET status = ? WHERE id = ?", postStatus, postId);

    call(put(POSTS + "/" + postId + "/like"), owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FEED_POST_NOT_VISIBLE"));
    comment(owner, postId, "Đẹp quá")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FEED_POST_NOT_VISIBLE"));
    call(put(POSTS + "/999999999/like"), owner).andExpect(status().isNotFound());
    comment(owner, 999999999L, "Đẹp quá").andExpect(status().isNotFound());
  }

  // ---------------------------------------------------------------- bình luận

  @Test
  @DisplayName("UC39 bình luận: cũ nhất trước, deletable theo người gọi, đếm đúng sau khi gỡ")
  void comments() throws Exception {
    long postId = publish(photographer, "{}");
    final long first =
        idOf(
            comment(owner, postId, "Ảnh đẹp quá")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value("Ảnh đẹp quá"))
                .andExpect(jsonPath("$.author.displayName").value("Lab Tester"))
                .andExpect(jsonPath("$.author.role").value("FILM_LAB_OWNER"))
                .andExpect(jsonPath("$.deletable").value(true)));
    final long second = idOf(comment(photographer, postId, "Cảm ơn lab"));
    String path = PUBLIC_POSTS + "/" + postId + "/comments";

    assertThat(ids(fetch(path, null))).containsExactly(first, second);
    fetch(path, owner)
        .andExpect(jsonPath("$.content[0].deletable").value(true))
        .andExpect(jsonPath("$.content[1].deletable").value(false));
    fetch(PUBLIC_POSTS + "/" + postId, null).andExpect(jsonPath("$.commentCount").value(2));

    String remove = "/api/v1/feed/comments/" + first;
    call(delete(remove), account(UserAccountRole.PHOTOGRAPHER)).andExpect(status().isNotFound());
    call(delete(remove), owner).andExpect(status().isNoContent());
    assertThat(ids(fetch(path, null))).containsExactly(second);
    fetch(PUBLIC_POSTS + "/" + postId, null).andExpect(jsonPath("$.commentCount").value(1));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM photo_feed_comments WHERE id = ?", String.class, first))
        .isEqualTo("REMOVED");
  }

  @Test
  @DisplayName("UC39 bình luận rỗng hoặc quá 1000 ký tự → 400; không token → 401")
  void comment_invalid() throws Exception {
    long postId = publish(photographer, "{}");
    comment(owner, postId, "  ").andExpect(status().isBadRequest());
    comment(owner, postId, "a".repeat(1001))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("content"));
    comment(null, postId, "Đẹp quá").andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC39 người viết sửa bình luận → 200, cắt khoảng trắng, updatedAt khác createdAt")
  void updateComment() throws Exception {
    long postId = publish(photographer, "{}");
    ResultActions created =
        comment(owner, postId, "Ảnh đep")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.editable").value(true))
            .andExpect(jsonPath("$.deletable").value(true));
    assertThat(timeOf(created, "updatedAt")).isEqualTo(timeOf(created, "createdAt"));
    final long first = idOf(created);
    final long second = idOf(comment(photographer, postId, "Cảm ơn lab"));

    ResultActions updated =
        editComment(owner, first, "  Ảnh đẹp  ")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(first))
            .andExpect(jsonPath("$.content").value("Ảnh đẹp"))
            .andExpect(jsonPath("$.author.accountId").value(owner.getId()))
            .andExpect(jsonPath("$.editable").value(true))
            .andExpect(jsonPath("$.deletable").value(true));
    assertThat(timeOf(updated, "updatedAt")).isAfter(timeOf(updated, "createdAt"));

    ResultActions list = fetch(PUBLIC_POSTS + "/" + postId + "/comments", null);
    assertThat(ids(list)).containsExactly(first, second);
    list.andExpect(jsonPath("$.content[0].content").value("Ảnh đẹp"));
  }

  @Test
  @DisplayName("UC39 sửa bình luận: không token → 401; chủ bài, người khác → 404; sai nội dung → 400")
  void updateComment_refused() throws Exception {
    long postId = publish(photographer, "{}");
    long commentId = idOf(comment(owner, postId, "Ảnh đẹp"));

    editComment(null, commentId, "Chiếm").andExpect(status().isUnauthorized());
    for (UserAccount other : List.of(photographer, account(UserAccountRole.PHOTOGRAPHER))) {
      editComment(other, commentId, "Chiếm")
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }
    editComment(owner, 999999999L, "Chiếm").andExpect(status().isNotFound());
    for (String invalid : List.of("  ", "a".repeat(1001))) {
      editComment(owner, commentId, invalid)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
          .andExpect(jsonPath("$.errors[0].field").value("content"));
    }
    fetch(PUBLIC_POSTS + "/" + postId + "/comments", null)
        .andExpect(jsonPath("$.content[0].content").value("Ảnh đẹp"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"HIDDEN", "REMOVED"})
  @DisplayName("UC39 sửa bình luận đã ẩn / gỡ, hoặc bình luận trên bài đã ẩn / gỡ → 409")
  void updateComment_invisible(String contentStatus) throws Exception {
    long postId = publish(photographer, "{}");
    long commentId = idOf(comment(owner, postId, "Ảnh đẹp"));

    jdbcTemplate.update(
        "UPDATE photo_feed_comments SET status = ? WHERE id = ?", contentStatus, commentId);
    editComment(owner, commentId, "Sửa")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FEED_COMMENT_NOT_VISIBLE"));

    jdbcTemplate.update(
        "UPDATE photo_feed_comments SET status = 'VISIBLE' WHERE id = ?", commentId);
    jdbcTemplate.update(
        "UPDATE photo_feed_posts SET status = ? WHERE id = ?", contentStatus, postId);
    editComment(owner, commentId, "Sửa")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FEED_POST_NOT_VISIBLE"));
  }

  @Test
  @DisplayName("UC39 chủ bài gỡ được bình luận của người khác nhưng không sửa được; audit một lần")
  void removeComment_byPostAuthor() throws Exception {
    long postId = publish(photographer, "{}");
    final long byOwner = idOf(comment(owner, postId, "Ảnh đẹp"));
    final long byPhotographer = idOf(comment(photographer, postId, "Cảm ơn lab"));
    String path = PUBLIC_POSTS + "/" + postId + "/comments";

    fetch(path, photographer)
        .andExpect(jsonPath("$.content[0].editable").value(false))
        .andExpect(jsonPath("$.content[0].deletable").value(true))
        .andExpect(jsonPath("$.content[1].editable").value(true))
        .andExpect(jsonPath("$.content[1].deletable").value(true));
    fetch(path, null)
        .andExpect(jsonPath("$.content[0].editable").value(false))
        .andExpect(jsonPath("$.content[0].deletable").value(false));

    call(delete("/api/v1/feed/comments/" + byOwner), null).andExpect(status().isUnauthorized());
    for (int i = 0; i < 2; i++) {
      call(delete("/api/v1/feed/comments/" + byOwner), photographer)
          .andExpect(status().isNoContent());
    }
    assertThat(ids(fetch(path, null))).containsExactly(byPhotographer);
    fetch(PUBLIC_POSTS + "/" + postId, null).andExpect(jsonPath("$.commentCount").value(1));
    assertAudited("FEED_COMMENT_REMOVED", "PHOTO_FEED_COMMENT", byOwner, 1);

    call(delete("/api/v1/feed/comments/" + byPhotographer), photographer)
        .andExpect(status().isNoContent());
    assertAudited("FEED_COMMENT_REMOVED", "PHOTO_FEED_COMMENT", byPhotographer, 0);
  }

  // ---------------------------------------------------------------- tiện ích

  private ResultActions create(UserAccount caller, String data, MockMultipartFile... files)
      throws Exception {
    return callMultipart(HttpMethod.POST, POSTS, caller, data, files);
  }

  /** Đăng bài một ảnh, trả id. */
  private long publish(UserAccount author, String data) throws Exception {
    return idOf(create(author, data, images("images", 1)).andExpect(status().isCreated()));
  }

  private ResultActions comment(UserAccount caller, long postId, String content)
      throws Exception {
    return callJson(
        post(POSTS + "/" + postId + "/comments"), caller, "{\"content\":\"" + content + "\"}");
  }

  private ResultActions editComment(UserAccount caller, long commentId, String content)
      throws Exception {
    return callJson(
        put("/api/v1/feed/comments/" + commentId), caller, "{\"content\":\"" + content + "\"}");
  }

  private static Instant timeOf(ResultActions result, String field) throws Exception {
    return Instant.parse(JsonPath.read(body(result), "$." + field));
  }

  private long filmStock(String name) {
    return count("SELECT id FROM film_stocks WHERE stock_name = ?", name);
  }
}
