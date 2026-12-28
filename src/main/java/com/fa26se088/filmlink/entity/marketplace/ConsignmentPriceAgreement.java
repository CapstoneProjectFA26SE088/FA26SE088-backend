package com.fa26se088.filmlink.entity.marketplace;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Bản ghi chốt giá ký gửi theo phiên bản, bất biến (append-only), bảng {@code
 * consignment_price_agreements} (UC47, UC48, BR-52).
 *
 * <p>Không kế thừa {@code BaseEntity} vì bảng không có cột {@code updated_at} và được bảo vệ bởi
 * trigger {@code trg_append_only()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "consignment_price_agreements")
public class ConsignmentPriceAgreement {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "consignment_item_id", nullable = false)
  private Long consignmentItemId;

  @Column(name = "price_offer_id", nullable = false)
  private Long priceOfferId;

  @Column(name = "version_number", nullable = false)
  private Short versionNumber;

  @Column(name = "agreed_price_vnd", nullable = false)
  private Long agreedPriceVnd;

  @Column(name = "agreed_by_lab_account_id", nullable = false)
  private Long agreedByLabAccountId;

  @Column(name = "agreed_by_seller_account_id", nullable = false)
  private Long agreedBySellerAccountId;

  @Column(name = "agreed_at", nullable = false)
  private Instant agreedAt;

  @Column(name = "reference_snapshot_id")
  private Long referenceSnapshotId;
}
