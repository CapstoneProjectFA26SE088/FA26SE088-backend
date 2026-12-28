package com.fa26se088.filmlink.entity.delivery;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentFeePayer;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import com.fa26se088.filmlink.entity.delivery.enums.ShippingType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Vận đơn giao nhận phim/thiết bị (ERD #21, UC21, UC27, bảng {@code shipments}). */
@Getter
@Setter
@Entity
@Table(name = "shipments")
public class Shipment extends BaseEntity {

  @Column(name = "service_order_id")
  private Long serviceOrderId;

  @Column(name = "consignment_sale_id")
  private Long consignmentSaleId;

  @Enumerated(EnumType.STRING)
  @Column(name = "direction", nullable = false, length = 30)
  private ShipmentDirection direction;

  @Enumerated(EnumType.STRING)
  @Column(name = "shipping_type", nullable = false, length = 20)
  private ShippingType shippingType;

  @Column(name = "provider", nullable = false, length = 30)
  private String provider;

  @Enumerated(EnumType.STRING)
  @Column(name = "integration_mode", nullable = false, length = 10)
  private ShipmentIntegrationMode integrationMode = ShipmentIntegrationMode.API;

  @Column(name = "provider_order_code", length = 100)
  private String providerOrderCode;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ShipmentStatus status = ShipmentStatus.CREATED;

  @Column(name = "estimated_fee_vnd")
  private Long estimatedFeeVnd;

  @Column(name = "actual_fee_vnd")
  private Long actualFeeVnd;

  @Enumerated(EnumType.STRING)
  @Column(name = "fee_payer", nullable = false, length = 20)
  private ShipmentFeePayer feePayer = ShipmentFeePayer.PHOTOGRAPHER;

  @Column(name = "cod_amount_vnd", nullable = false)
  private Long codAmountVnd = 0L;

  @Column(name = "recipient_address_line", nullable = false, length = 255)
  private String recipientAddressLine;

  @Column(name = "recipient_district", nullable = false, length = 100)
  private String recipientDistrict;

  @Column(name = "recipient_province", nullable = false, length = 100)
  private String recipientProvince;

  @Column(name = "recipient_phone", nullable = false, length = 15)
  private String recipientPhone;

  @Column(name = "driver_name", length = 100)
  private String driverName;

  @Column(name = "driver_phone", length = 15)
  private String driverPhone;
}
