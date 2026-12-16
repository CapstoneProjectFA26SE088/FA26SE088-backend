package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.utils.TestImages;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/** F1: đánh giá lab (UC37, BR-33) và lab trả lời (UC38) theo SPEC Community F1-F2 v0.1. */
class LabReviewIntegrationTest extends CommunityIntegrationTestBase {

  private static final String CONTENT = "Lab tráng đẹp, scan đúng màu, giao đúng hẹn.";

  // ---------------------------------------------------------------- tạo

  @Test
  @DisplayName("UC37 tạo đánh giá cho đơn CLOSED kèm 2 ảnh → 201, báo chủ lab, ghi audit")
  void create_success() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");

    ResultActions result =
        create(photographer, orderId, 5, images("photos", 2))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.serviceOrderId").value(orderId))
            .andExpect(jsonPath("$.orderCode").isNotEmpty())
            .andExpect(jsonPath("$.filmLabId").value(labId))
            .andExpect(jsonPath("$.labName").value("Community Lab"))
            .andExpect(jsonPath("$.rating").value(5))
            .andExpect(jsonPath("$.content").value(CONTENT))
            .andExpect(jsonPath("$.photos", hasSize(2)))
            .andExpect(jsonPath("$.photos[0].displayOrder").value(1))
            .andExpect(jsonPath("$.photos[0].url", containsString("lab-review-photo")))
            .andExpect(jsonPath("$.status").value("VISIBLE"))
            .andExpect(jsonPath("$.author.id").value(photographer.getId()))
            .andExpect(jsonPath("$.author.displayName").value("Lab Tester"))
            .andExpect(jsonPath("$.author.avatarUrl", nullValue()))
            .andExpect(jsonPath("$.labReply", nullValue()))
            .andExpect(jsonPath("$.labRepliedAt", nullValue()));

    String body = body(result);
    Instant createdAt = Instant.parse(JsonPath.read(body, "$.createdAt"));
    Instant editableUntil = Instant.parse(JsonPath.read(body, "$.editableUntil"));
    assertThat(editableUntil).isEqualTo(createdAt.plus(Duration.ofDays(7)));
    assertThat(communityNotifications(owner)).isEqualTo(1);
    assertAudited("LAB_REVIEW_CREATED", "LAB_REVIEW", idOf(result), 1);
  }

  @ParameterizedTest
  @CsvSource({
    "DELIVERED, ORDER_NOT_CLOSED",
    "IN_PROCESSING, ORDER_NOT_CLOSED",
    "CANCELLED, ORDER_CANCELLED"
  })
  @DisplayName("UC37 đơn chưa CLOSED / đã huỷ → 422; GET trả canReview = false kèm lý do")
  void create_orderNotEligible(String orderStatus, String reason) throws Exception {
    long orderId = order(photographer, labId, orderStatus);

    create(photographer, orderId, 5)
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.errorCode").value("REVIEW_ORDER_NOT_ELIGIBLE"));
    fetch("/api/v1/orders/" + orderId + "/review", photographer)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_FOUND"))
        .andExpect(jsonPath("$.canReview").value(false))
        .andExpect(jsonPath("$.reasonIfNot").value(reason));
  }

  @Test
  @DisplayName("UC37 GET đánh giá của đơn: chưa có → 404 canReview = true, reasonIfNot null; có → 200")
  void getByOrder() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    String path = "/api/v1/orders/" + orderId + "/review";

    ResultActions missing =
        fetch(path, photographer)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_FOUND"))
            .andExpect(jsonPath("$.canReview").value(true));
    assertThat(body(missing)).contains("\"reasonIfNot\":null");

    long reviewId = idOf(create(photographer, orderId, 4));
    fetch(path, photographer).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(reviewId));
  }

  @Test
  @DisplayName("UC37 đánh giá lần hai cho cùng đơn → 409 REVIEW_ALREADY_EXISTS")
  void create_duplicate() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    create(photographer, orderId, 5).andExpect(status().isCreated());

    create(photographer, orderId, 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("REVIEW_ALREADY_EXISTS"));
  }

  @Test
  @DisplayName("UC37 đơn của người khác → 404 ORDER_NOT_FOUND, không có canReview")
  void otherPhotographersOrder_notFound() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    UserAccount other = account(UserAccountRole.PHOTOGRAPHER);

    create(other, orderId, 5)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    fetch("/api/v1/orders/" + orderId + "/review", other)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"))
        .andExpect(jsonPath("$.canReview").doesNotExist());
  }

  @Test
  @DisplayName("UC37 chỉ Photographer / Expert được đánh giá: Lab Owner 403, không token 401")
  void create_roles() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    create(owner, orderId, 5).andExpect(status().isForbidden());
    create(null, orderId, 5).andExpect(status().isUnauthorized());

    UserAccount expert = account(UserAccountRole.PHOTOGRAPHY_EXPERT);
    create(expert, order(expert, labId, "CLOSED"), 5).andExpect(status().isCreated());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"rating\":0,\"content\":\"Nội dung đủ dài hơn hai mươi ký tự.\"}",
        "{\"rating\":6,\"content\":\"Nội dung đủ dài hơn hai mươi ký tự.\"}",
        "{\"content\":\"Nội dung đủ dài hơn hai mươi ký tự.\"}",
        "{\"rating\":5,\"content\":\"Quá ngắn\"}",
        "{\"rating\":5,\"content\":\"Ngắn                         \"}",
        "{\"rating\":5}"
      })
  @DisplayName("UC37 số sao hoặc nội dung không hợp lệ → 400 kèm errors[]")
  void create_invalidData(String data) throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    callMultipart(HttpMethod.POST, "/api/v1/orders/" + orderId + "/review", photographer, data)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").isNotEmpty());
  }

  @Test
  @DisplayName("UC37 quá 5 ảnh, ảnh sai định dạng, ảnh > 10 MB → 400 trường photos, không lưu gì")
  void create_invalidPhotos() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");

    create(photographer, orderId, 5, images("photos", 6))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value("photos"));

    byte[] big = Arrays.copyOf(png(), 10 * MB + 1);
    for (byte[] bad : List.of("%PDF-1.7 không phải ảnh".getBytes(), big)) {
      create(photographer, orderId, 5, image("photos", png()), image("photos", bad))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
          .andExpect(jsonPath("$.messageCode").value("MSG08"))
          .andExpect(jsonPath("$.errors[0].field").value("photos"));
    }
    assertThat(count("SELECT count(*) FROM lab_reviews WHERE service_order_id = ?", orderId))
        .isZero();
    assertThat(communityNotifications(owner)).isZero();
  }

  @Test
  @DisplayName("UC37 ảnh đánh giá có GPS, Orientation = 6 → lưu không còn EXIF và đã xoay đúng")
  void create_stripsPhotoMetadata() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    long reviewId =
        idOf(
            create(photographer, orderId, 5, image("photos", TestImages.jpegWithExif(6)))
                .andExpect(status().isCreated()));
    assertStrippedAndRotated(
        "SELECT blob_key FROM lab_review_photos WHERE lab_review_id = ?", reviewId);
  }

  // ---------------------------------------------------------------- sửa

  @Test
  @DisplayName("UC37 sửa trong 7 ngày: giữ ảnh 1 và 3, thêm 2 ảnh → thứ tự dồn lại 1..4")
  void update_keepsAndAddsPhotos() throws Exception {
    long orderId = order(photographer, labId, "CLOSED");
    String created = body(create(photographer, orderId, 5, images("photos", 3)));
    long reviewId = ((Number) JsonPath.read(created, "$.id")).longValue();
    List<Number> photoIds = JsonPath.read(created, "$.photos[*].id");
    age(reviewId, "6 days");

    String data =
        "{\"rating\":3,\"content\":\"%s\",\"keepPhotoIds\":[%s,%s]}"
            .formatted(CONTENT + " Đã sửa.", photoIds.get(2), photoIds.get(0));
    ResultActions updated =
        update(photographer, reviewId, data, images("photos", 2))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating").value(3))
            .andExpect(jsonPath("$.content").value(CONTENT + " Đã sửa."))
            .andExpect(jsonPath("$.photos", hasSize(4)))
            .andExpect(jsonPath("$.photos[0].id").value(photoIds.get(0)))
            .andExpect(jsonPath("$.photos[1].id").value(photoIds.get(2)));

    List<Integer> orders = JsonPath.read(body(updated), "$.photos[*].displayOrder");
    assertThat(orders).containsExactly(1, 2, 3, 4);
    assertAudited("LAB_REVIEW_UPDATED", "LAB_REVIEW", reviewId, 1);
  }

  @Test
  @DisplayName("UC37 keepPhotoIds: không gửi → giữ ảnh cũ, [] → bỏ hết; chỉ đổi ảnh vẫn đổi updatedAt")
  void update_keepPhotoIdsSemantics() throws Exception {
    long reviewId =
        idOf(create(photographer, order(photographer, labId, "CLOSED"), 5, images("photos", 2)));

    update(photographer, reviewId, data(5)).andExpect(jsonPath("$.photos", hasSize(2)));

    age(reviewId, "1 day");
    String base = "{\"rating\":5,\"content\":\"" + CONTENT + "\",\"keepPhotoIds\":[]}";
    ResultActions cleared =
        update(photographer, reviewId, base)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.photos", hasSize(0)));
    String body = body(cleared);
    assertThat(Instant.parse(JsonPath.read(body, "$.updatedAt")))
        .isAfter(Instant.parse(JsonPath.<String>read(body, "$.createdAt")).plusSeconds(3600));
  }

  @Test
  @DisplayName("UC37 sửa: tổng ảnh > 5 hoặc keepPhotoIds của đánh giá khác → 400")
  void update_invalidPhotos() throws Exception {
    long reviewId =
        idOf(create(photographer, order(photographer, labId, "CLOSED"), 5, images("photos", 3)));

    update(photographer, reviewId, data(5), images("photos", 3))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("photos"));
    update(
            photographer,
            reviewId,
            "{\"rating\":5,\"content\":\"" + CONTENT + "\",\"keepPhotoIds\":[999999999]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("keepPhotoIds"));
  }

  @Test
  @DisplayName("UC37 sửa sau 7 ngày → 422 REVIEW_EDIT_WINDOW_EXPIRED")
  void update_afterWindow() throws Exception {
    long reviewId = review(5);
    jdbcTemplate.update(
        "UPDATE lab_reviews SET created_at = now() - interval '7 days 1 minute' WHERE id = ?",
        reviewId);

    update(photographer, reviewId, data(1))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.errorCode").value("REVIEW_EDIT_WINDOW_EXPIRED"));
  }

  @Test
  @DisplayName("UC37 sửa đánh giá của người khác → 404; đánh giá bị ẩn → 409")
  void update_notOwnerOrHidden() throws Exception {
    long reviewId = review(5);
    update(account(UserAccountRole.PHOTOGRAPHER), reviewId, data(1))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_FOUND"));

    setStatus(reviewId, "HIDDEN");
    update(photographer, reviewId, data(1))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_VISIBLE"));
  }

  // ---------------------------------------------------------------- xem

  @Test
  @DisplayName("UC37 GET /me/reviews: chỉ đánh giá của mình, gồm cả bài bị ẩn, mới nhất trước")
  void myReviews() throws Exception {
    long first = review(5);
    age(first, "1 day");
    long second = review(4);
    setStatus(second, "HIDDEN");
    UserAccount other = account(UserAccountRole.PHOTOGRAPHER);
    create(other, order(other, labId, "CLOSED"), 1).andExpect(status().isCreated());

    ResultActions result =
        fetch("/api/v1/me/reviews", photographer)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.content[0].status").value("HIDDEN"));
    assertThat(ids(result)).containsExactly(second, first);
  }

  @Test
  @DisplayName("UC37 API công khai: không cần token, chỉ VISIBLE, lọc số sao, phân trang, ẩn id tác giả")
  void publicReviews() throws Exception {
    long five = review(5);
    age(five, "2 days");
    long four = review(4);
    setStatus(review(1), "HIDDEN");
    setStatus(review(1), "REMOVED");
    String avatar = "avatar/2026/12/00000000-0000-0000-0000-000000000001.png";
    jdbcTemplate.update(
        "UPDATE user_accounts SET avatar_blob_key = ? WHERE id = ?", avatar, photographer.getId());
    String path = "/api/v1/public/film-labs/" + labId + "/reviews";

    ResultActions all =
        fetch(path, null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].author.id").doesNotExist())
            .andExpect(jsonPath("$.content[0].serviceOrderId").doesNotExist())
            .andExpect(jsonPath("$.content[0].orderCode").doesNotExist())
            .andExpect(jsonPath("$.content[0].author.displayName").value("Lab Tester"))
            .andExpect(jsonPath("$.content[0].author.avatarUrl", containsString("avatar")));
    assertThat(ids(all)).containsExactly(four, five);
    assertThat(body(all)).doesNotContain(photographer.getEmail(), "serviceOrderId", "orderCode");
    for (String privatePath : List.of("/api/v1/me/reviews", "/api/v1/lab/reviews")) {
      fetch(privatePath, privatePath.contains("/lab/") ? owner : photographer)
          .andExpect(jsonPath("$.content[0].serviceOrderId").isNumber())
          .andExpect(jsonPath("$.content[0].orderCode").isNotEmpty());
    }

    assertThat(ids(fetch(path + "?rating=5", null))).containsExactly(five);
    fetch(path + "?page=1&size=1", null)
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.content[0].id").value(five));
    fetch(path + "?rating=6", null).andExpect(status().isBadRequest());
    fetch("/api/v1/public/film-labs/999999999/reviews", null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
  }

  @Test
  @DisplayName("UC37 summary và Lab Recommendation: đánh giá HIDDEN không tính vào điểm trung bình")
  void averageIgnoresHiddenReviews() throws Exception {
    String summary = "/api/v1/public/film-labs/" + labId + "/reviews/summary";
    fetch(summary, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.averageRating", nullValue()))
        .andExpect(jsonPath("$.reviewCount").value(0))
        .andExpect(jsonPath("$.distribution.5").value(0));

    review(5);
    review(4);
    review(4);
    setStatus(review(1), "HIDDEN");

    fetch(summary, null)
        .andExpect(jsonPath("$.averageRating").value(4.33))
        .andExpect(jsonPath("$.reviewCount").value(3))
        .andExpect(jsonPath("$.distribution.1").value(0))
        .andExpect(jsonPath("$.distribution.2").value(0))
        .andExpect(jsonPath("$.distribution.3").value(0))
        .andExpect(jsonPath("$.distribution.4").value(2))
        .andExpect(jsonPath("$.distribution.5").value(1));

    // Toạ độ riêng của lớp test này để lab của lớp khác không lọt vào bán kính.
    fixture.setCoordinates(labId, "8.680000", "106.600000");
    fixture.insertReadyMachines(labId);
    fixture.insertPackage(labId, "C41 135", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.setAcceptingOrders(labId, true);
    fetch("/api/v1/ai/lab-recommendations?lat=8.68&lng=106.6", photographer)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].labId").value(labId))
        .andExpect(jsonPath("$.items[0].averageRating").value(4.33));
  }

  // ---------------------------------------------------------------- lab trả lời

  @Test
  @DisplayName("UC38 lab trả lời rồi sửa câu trả lời: lưu câu mới, chỉ báo người viết lần đầu")
  void reply_createAndEdit() throws Exception {
    long reviewId = review(5);

    reply(owner, reviewId, "Cảm ơn bạn đã tin tưởng lab!")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.labReply").value("Cảm ơn bạn đã tin tưởng lab!"))
        .andExpect(jsonPath("$.labRepliedAt").isNotEmpty());
    reply(owner, reviewId, "Cảm ơn bạn, hẹn gặp lại!")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.labReply").value("Cảm ơn bạn, hẹn gặp lại!"));

    assertThat(communityNotifications(photographer)).isEqualTo(1);
    assertAudited("LAB_REVIEW_REPLIED", "LAB_REVIEW", reviewId, 2);
    fetch("/api/v1/public/film-labs/" + labId + "/reviews", null)
        .andExpect(jsonPath("$.content[0].labReply").value("Cảm ơn bạn, hẹn gặp lại!"));
  }

  @Test
  @DisplayName("UC38 lab khác trả lời → 404; đánh giá bị ẩn → 409; Photographer → 403; nội dung sai → 400")
  void reply_errors() throws Exception {
    long reviewId = review(5);
    UserAccount otherOwner = account(UserAccountRole.FILM_LAB_OWNER);
    lab(otherOwner, "Other Lab");

    reply(otherOwner, reviewId, "Xin chào")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_FOUND"));
    reply(photographer, reviewId, "Xin chào").andExpect(status().isForbidden());
    reply(owner, reviewId, " ").andExpect(status().isBadRequest());
    reply(owner, reviewId, "a".repeat(1001)).andExpect(status().isBadRequest());

    for (String hidden : List.of("HIDDEN", "REMOVED")) {
      setStatus(reviewId, hidden);
      reply(owner, reviewId, "Xin chào")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_VISIBLE"));
    }
  }

  @Test
  @DisplayName("UC38 GET /lab/reviews: chỉ lab mình, kèm bài HIDDEN, lọc replied")
  void labReviews() throws Exception {
    long replied = review(5);
    reply(owner, replied, "Cảm ơn bạn!").andExpect(status().isOk());
    age(replied, "1 day");
    long hidden = review(2);
    setStatus(hidden, "HIDDEN");
    UserAccount otherOwner = account(UserAccountRole.FILM_LAB_OWNER);
    lab(otherOwner, "Other Lab");

    assertThat(ids(fetch("/api/v1/lab/reviews", owner))).containsExactly(hidden, replied);
    assertThat(ids(fetch("/api/v1/lab/reviews?replied=false", owner))).containsExactly(hidden);
    assertThat(ids(fetch("/api/v1/lab/reviews?replied=true", owner))).containsExactly(replied);
    assertThat(ids(fetch("/api/v1/lab/reviews", otherOwner))).isEmpty();
    fetch("/api/v1/lab/reviews", photographer).andExpect(status().isForbidden());
  }

  // ---------------------------------------------------------------- tiện ích

  private static String data(int rating) {
    return "{\"rating\":" + rating + ",\"content\":\"" + CONTENT + "\"}";
  }

  private ResultActions create(
      UserAccount caller, long orderId, int rating, MockMultipartFile... photos) throws Exception {
    return callMultipart(
        HttpMethod.POST, "/api/v1/orders/" + orderId + "/review", caller, data(rating), photos);
  }

  private ResultActions update(
      UserAccount caller, long reviewId, String data, MockMultipartFile... photos)
      throws Exception {
    return callMultipart(HttpMethod.PUT, "/api/v1/reviews/" + reviewId, caller, data, photos);
  }

  private ResultActions reply(UserAccount caller, long reviewId, String reply) throws Exception {
    return callJson(
        put("/api/v1/lab/reviews/" + reviewId + "/reply"),
        caller,
        "{\"reply\":\"" + reply + "\"}");
  }

  /** Đánh giá {@code rating} sao của {@link #photographer} cho một đơn CLOSED mới; trả id. */
  private long review(int rating) throws Exception {
    return idOf(
        create(photographer, order(photographer, labId, "CLOSED"), rating)
            .andExpect(status().isCreated()));
  }

  private void setStatus(long reviewId, String status) {
    jdbcTemplate.update("UPDATE lab_reviews SET status = ? WHERE id = ?", status, reviewId);
  }

  /** Lùi thời điểm tạo và sửa về trước {@code interval}. */
  private void age(long reviewId, String interval) {
    jdbcTemplate.update(
        "UPDATE lab_reviews SET created_at = now() - CAST(? AS interval),"
            + " updated_at = now() - CAST(? AS interval) WHERE id = ?",
        interval,
        interval,
        reviewId);
  }
}
