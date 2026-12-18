package com.fa26se088.filmlink.repository.archive;

import com.fa26se088.filmlink.entity.archive.ScanUsageConsent;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScanUsageConsentRepository extends JpaRepository<ScanUsageConsent, Long> {

  /** UC74: consent đang hiệu lực của các khung. */
  List<ScanUsageConsent> findByScanFileIdInAndRevokedAtIsNull(Collection<Long> scanFileIds);
}
