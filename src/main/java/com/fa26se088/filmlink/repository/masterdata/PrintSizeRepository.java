package com.fa26se088.filmlink.repository.masterdata;

import com.fa26se088.filmlink.entity.masterdata.PrintSize;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PrintSizeRepository extends JpaRepository<PrintSize, Long> {

  /** BR-16: khổ in theo trạng thái, nhỏ trước. */
  List<PrintSize> findByStatusOrderByWidthMmAscHeightMmAscIdAsc(CatalogStatus status);

  /** Khổ in theo id và trạng thái, nhỏ trước. */
  List<PrintSize> findByIdInAndStatusOrderByWidthMmAscHeightMmAscIdAsc(
      Collection<Long> ids, CatalogStatus status);

  /** Khổ in theo id, mọi trạng thái, nhỏ trước. */
  List<PrintSize> findByIdInOrderByWidthMmAscHeightMmAscIdAsc(Collection<Long> ids);
}
