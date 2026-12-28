package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * BR-07, UC24 (N-11): Admin chỉ lùi công đoạn khi đơn {@code IN_PROCESSING} và còn công đoạn đứng
 * trước công đoạn hiện tại. Report 5: Func103.
 */
class StageRevertPolicyTest {

  @Test
  @DisplayName("Func103-UTCID01 canRevert IN_PROCESSING order at DEVELOPING returns true")
  void inProcessingAtDeveloping() {
    assertThat(
            StageRevertPolicy.canRevert(
                ServiceOrderStatus.IN_PROCESSING, ProcessingStage.DEVELOPING))
        .isTrue();
  }

  @Test
  @DisplayName("Func103-UTCID02 canRevert IN_PROCESSING order at SCANNING returns true")
  void inProcessingAtScanning() {
    assertThat(
            StageRevertPolicy.canRevert(ServiceOrderStatus.IN_PROCESSING, ProcessingStage.SCANNING))
        .isTrue();
  }

  @Test
  @DisplayName("Func103-UTCID03 canRevert IN_PROCESSING order at last stage QC returns true")
  void inProcessingAtLastStage() {
    assertThat(StageRevertPolicy.canRevert(ServiceOrderStatus.IN_PROCESSING, ProcessingStage.QC))
        .isTrue();
  }

  @Test
  @DisplayName("Func103-UTCID04 canRevert IN_PROCESSING order at first stage RECEIVED is false")
  void inProcessingAtFirstStage() {
    assertThat(
            StageRevertPolicy.canRevert(ServiceOrderStatus.IN_PROCESSING, ProcessingStage.RECEIVED))
        .isFalse();
  }

  @Test
  @DisplayName("Func103-UTCID05 canRevert AWAITING_MACHINE_ASSIGNMENT order returns false")
  void awaitingMachineAssignment() {
    assertThat(
            StageRevertPolicy.canRevert(
                ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT, ProcessingStage.DEVELOPING))
        .isFalse();
  }

  @Test
  @DisplayName("Func103-UTCID06 canRevert AWAITING_TOP_UP order at QC returns false")
  void awaitingTopUp() {
    assertThat(StageRevertPolicy.canRevert(ServiceOrderStatus.AWAITING_TOP_UP, ProcessingStage.QC))
        .isFalse();
  }

  @Test
  @DisplayName("Func103-UTCID07 canRevert READY_FOR_HANDOVER order at QC returns false")
  void readyForHandover() {
    assertThat(
            StageRevertPolicy.canRevert(ServiceOrderStatus.READY_FOR_HANDOVER, ProcessingStage.QC))
        .isFalse();
  }

  @Test
  @DisplayName("Func103-UTCID08 canRevert CANCELLED order at DEVELOPING returns false")
  void cancelled() {
    assertThat(
            StageRevertPolicy.canRevert(ServiceOrderStatus.CANCELLED, ProcessingStage.DEVELOPING))
        .isFalse();
  }

  @Test
  @DisplayName("Func103-UTCID09 canRevert with null order status returns false")
  void nullStatus() {
    assertThat(StageRevertPolicy.canRevert(null, ProcessingStage.DEVELOPING)).isFalse();
  }
}
