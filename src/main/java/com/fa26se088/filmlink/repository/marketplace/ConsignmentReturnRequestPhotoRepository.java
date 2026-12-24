package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentReturnRequestPhoto;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ConsignmentReturnRequestPhoto} (UC66). */
@Repository
public interface ConsignmentReturnRequestPhotoRepository
    extends JpaRepository<ConsignmentReturnRequestPhoto, Long> {

  List<ConsignmentReturnRequestPhoto> findByConsignmentReturnRequestIdOrderByDisplayOrderAsc(
      Long consignmentReturnRequestId);

  List<ConsignmentReturnRequestPhoto> findByConsignmentReturnRequestIdInOrderByDisplayOrderAsc(
      Collection<Long> consignmentReturnRequestIds);
}
