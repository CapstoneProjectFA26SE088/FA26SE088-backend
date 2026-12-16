package com.fa26se088.filmlink.repository.account;

import com.fa26se088.filmlink.entity.account.ExpertUpgradeApplication;
import com.fa26se088.filmlink.entity.account.enums.ExpertApplicationStatus;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpertUpgradeApplicationRepository
    extends JpaRepository<ExpertUpgradeApplication, Long> {

  boolean existsByApplicantAccountIdAndStatus(Long accountId, ExpertApplicationStatus status);

  /** UC09: hồ sơ gần nhất của tài khoản. */
  Optional<ExpertUpgradeApplication> findFirstByApplicantAccountIdOrderByCreatedAtDescIdDesc(
      Long accountId);

  /** UC10: hàng đợi của Admin, cũ nhất trước. */
  Page<ExpertUpgradeApplication> findByStatusOrderByCreatedAtAscIdAsc(
      ExpertApplicationStatus status, Pageable pageable);
}
