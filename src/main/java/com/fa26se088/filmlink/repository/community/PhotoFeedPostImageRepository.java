package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.PhotoFeedPostImage;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PhotoFeedPostImageRepository extends JpaRepository<PhotoFeedPostImage, Long> {

  List<PhotoFeedPostImage> findByPhotoFeedPostIdInOrderByDisplayOrderAsc(Collection<Long> postIds);
}
