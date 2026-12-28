package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.service.order.impl.ScanDeliveryPolicy.IncompleteRoll;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** BR-08: cuộn còn thiếu ảnh xem trước hoặc link đã kiểm. Report 5: Func128. */
class ScanDeliveryPolicyTest {

  private static final Instant VERIFIED_AT = Instant.parse("2026-12-23T03:00:00Z");
  private static final String LINK = "https://drive.example.com/roll";

  @Test
  @DisplayName("Func128-UTCID01 incompleteRolls is empty when every roll has previews and a link")
  void incompleteRolls_allReady_isEmpty() {
    assertThat(
            ScanDeliveryPolicy.incompleteRolls(
                List.of(roll(1), roll(2)),
                Map.of(1L, scan(1, 36, LINK, VERIFIED_AT), 2L, scan(2, 24, LINK, VERIFIED_AT))))
        .isEmpty();
  }

  @Test
  @DisplayName("Func128-UTCID02 incompleteRolls lists only the incomplete rolls in roll order")
  void incompleteRolls_mixed_listsOnlyIncompleteInOrder() {
    assertThat(
            ScanDeliveryPolicy.incompleteRolls(
                List.of(roll(1), roll(2), roll(3)),
                Map.of(
                    1L, scan(1, 0, LINK, VERIFIED_AT),
                    2L, scan(2, 36, LINK, VERIFIED_AT),
                    3L, scan(3, 36, null, null))))
        .containsExactly(incomplete(1, true, false), incomplete(3, false, true));
  }

  @Test
  @DisplayName("Func128-UTCID03 incompleteRolls of an empty roll list is empty")
  void incompleteRolls_noRolls_isEmpty() {
    assertThat(ScanDeliveryPolicy.incompleteRolls(List.of(), Map.of())).isEmpty();
  }

  @Test
  @DisplayName("Func128-UTCID04 incompleteRolls accepts a roll with exactly 1 preview")
  void incompleteRolls_onePreview_isEnough() {
    assertThat(incompleteOf(scan(1, 1, LINK, VERIFIED_AT))).isEmpty();
  }

  @Test
  @DisplayName("Func128-UTCID05 incompleteRolls reports a roll with 0 previews")
  void incompleteRolls_zeroPreviews_isMissingPreview() {
    assertThat(incompleteOf(scan(1, 0, LINK, VERIFIED_AT)))
        .containsExactly(incomplete(1, true, false));
  }

  @Test
  @DisplayName("Func128-UTCID06 incompleteRolls reports a roll without a full-resolution link")
  void incompleteRolls_noLink_isMissingLink() {
    assertThat(incompleteOf(scan(1, 36, null, null))).containsExactly(incomplete(1, false, true));
  }

  @Test
  @DisplayName("Func128-UTCID07 incompleteRolls reports a link that was never verified")
  void incompleteRolls_unverifiedLink_isMissingLink() {
    assertThat(incompleteOf(scan(1, 36, LINK, null))).containsExactly(incomplete(1, false, true));
  }

  @Test
  @DisplayName("Func128-UTCID08 incompleteRolls reports both parts when a roll has no scan status")
  void incompleteRolls_noStatus_isMissingBoth() {
    assertThat(ScanDeliveryPolicy.incompleteRolls(List.of(roll(1)), Map.of()))
        .containsExactly(incomplete(1, true, true));
  }

  // --- helpers ---

  private static List<IncompleteRoll> incompleteOf(RollScanStatusResponse status) {
    return ScanDeliveryPolicy.incompleteRolls(List.of(roll(1)), Map.of(1L, status));
  }

  private static FilmRoll roll(long id) {
    FilmRoll roll = new FilmRoll();
    ReflectionTestUtils.setField(roll, "id", id);
    roll.setRollSequence((short) id);
    return roll;
  }

  private static RollScanStatusResponse scan(
      long rollId, long previews, String link, Instant verifiedAt) {
    return new RollScanStatusResponse(rollId, rollId + 1000, previews, link, verifiedAt);
  }

  private static IncompleteRoll incomplete(long id, boolean noPreview, boolean noLink) {
    return new IncompleteRoll(id, (short) id, noPreview, noLink);
  }
}
