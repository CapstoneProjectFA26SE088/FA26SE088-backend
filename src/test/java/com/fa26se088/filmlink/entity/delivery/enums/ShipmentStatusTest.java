package com.fa26se088.filmlink.entity.delivery.enums;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.mapper.delivery.GhnStatusMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ShipmentStatusTest {

  @Test
  @DisplayName("C4-01 fromDeliveryStatus maps every DeliveryStatus to exact DB ShipmentStatus")
  void fromDeliveryStatus_mapsAllValues() {
    assertThat(ShipmentStatus.fromDeliveryStatus(null)).isNull();
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.CREATED))
        .isEqualTo(ShipmentStatus.CREATED);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.PICKING))
        .isEqualTo(ShipmentStatus.PICKING_UP);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.PICKED_UP))
        .isEqualTo(ShipmentStatus.IN_TRANSIT);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.IN_TRANSIT))
        .isEqualTo(ShipmentStatus.IN_TRANSIT);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.DELIVERING))
        .isEqualTo(ShipmentStatus.IN_TRANSIT);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.RETURNING))
        .isEqualTo(ShipmentStatus.IN_TRANSIT);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.DELIVERY_FAILED))
        .isEqualTo(ShipmentStatus.FAILED);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.DELIVERED))
        .isEqualTo(ShipmentStatus.DELIVERED);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.RETURNED))
        .isEqualTo(ShipmentStatus.RETURNED);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.CANCELLED))
        .isEqualTo(ShipmentStatus.CANCELLED);
    assertThat(ShipmentStatus.fromDeliveryStatus(DeliveryStatus.LOST))
        .isEqualTo(ShipmentStatus.LOST);
  }

  @Test
  @DisplayName("C4-02 canTransition allows forward progress and retry from FAILED")
  void canTransition_allowsForwardAndFailedRetry() {
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.CREATED, ShipmentStatus.PICKING_UP))
        .isTrue();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.PICKING_UP, ShipmentStatus.IN_TRANSIT))
        .isTrue();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.IN_TRANSIT, ShipmentStatus.FAILED))
        .isTrue();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.FAILED, ShipmentStatus.IN_TRANSIT))
        .isTrue();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.IN_TRANSIT, ShipmentStatus.DELIVERED))
        .isTrue();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.IN_TRANSIT, ShipmentStatus.LOST))
        .isTrue();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.IN_TRANSIT, ShipmentStatus.IN_TRANSIT))
        .isTrue();
  }

  @Test
  @DisplayName("C4-03 canTransition blocks regression and any exit from terminal states")
  void canTransition_blocksRegressionAndTerminalExits() {
    assertThat(ShipmentStatus.canTransition(null, ShipmentStatus.CREATED)).isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.CREATED, null)).isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.IN_TRANSIT, ShipmentStatus.CREATED))
        .isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.IN_TRANSIT, ShipmentStatus.PICKING_UP))
        .isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.DELIVERED, ShipmentStatus.IN_TRANSIT))
        .isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.DELIVERED, ShipmentStatus.LOST))
        .isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.RETURNED, ShipmentStatus.DELIVERED))
        .isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.CANCELLED, ShipmentStatus.CREATED))
        .isFalse();
    assertThat(ShipmentStatus.canTransition(ShipmentStatus.LOST, ShipmentStatus.DELIVERED))
        .isFalse();
    assertThat(DeliveryStatus.LOST.isTerminal()).isTrue();
    assertThat(DeliveryStatus.LOST.canTransitionTo(DeliveryStatus.DELIVERED)).isFalse();
  }

  @Test
  @DisplayName("C4-04 GhnStatusMapper maps lost and damage to DeliveryStatus.LOST")
  void ghnStatusMapper_mapsLostAndDamage() {
    GhnStatusMapper mapper = new GhnStatusMapper();
    assertThat(mapper.map("lost")).isEqualTo(DeliveryStatus.LOST);
    assertThat(mapper.map("damage")).isEqualTo(DeliveryStatus.LOST);
  }
}
