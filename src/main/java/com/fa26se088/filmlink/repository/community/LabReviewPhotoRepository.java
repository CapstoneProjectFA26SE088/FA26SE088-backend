package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.LabReviewPhoto;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LabReviewPhotoRepository extends JpaRepository<LabReviewPhoto, Long> {

  List<LabReviewPhoto> findByLabReviewIdInOrderByDisplayOrderAsc(Collection<Long> labReviewIds);
}
