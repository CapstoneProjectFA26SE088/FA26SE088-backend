package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.service.community.ModeratableContentService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import java.net.URI;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Phần chung của cổng kiểm duyệt: đọc, khoá và đổi trạng thái; lớp con chỉ khai báo nội dung. */
@RequiredArgsConstructor
abstract class AbstractModeratableContentService<E extends BaseEntity>
    implements ModeratableContentService {

  private final JpaRepository<E, Long> repository;
  private final CommunityProfileReader profileReader;

  @Override
  @Transactional(readOnly = true)
  public List<ContentSnapshot> findAll(Collection<Long> ids) {
    return ids.isEmpty() ? List.of() : toSnapshots(repository.findAllById(ids));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<ContentSnapshot> lock(Long id) {
    return findForUpdate(id).map(entity -> toSnapshots(List.of(entity)).getFirst());
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void changeStatus(Long id, ContentStatus expected, ContentStatus next) {
    E entity = findForUpdate(id).orElseThrow();
    if (statusOf(entity) != expected) {
      throw new IllegalStateException(
          targetType() + " " + id + " đang là " + statusOf(entity) + ", không phải " + expected);
    }
    setStatus(entity, next);
    repository.saveAndFlush(entity);
  }

  abstract Optional<E> findForUpdate(Long id);

  abstract ContentStatus statusOf(E entity);

  abstract void setStatus(E entity, ContentStatus status);

  abstract Long authorIdOf(E entity);

  abstract String textOf(E entity);

  /** Link ảnh theo id nội dung; nội dung không có ảnh thì không có khoá. */
  abstract Map<Long, List<URI>> imagesOf(List<E> entities);

  /** Ngữ cảnh theo id nội dung, đủ mọi phần tử. */
  abstract Map<Long, ModerationContextResponse> contextsOf(List<E> entities);

  private List<ContentSnapshot> toSnapshots(List<E> entities) {
    Map<Long, AuthorProfile> authors =
        profileReader.findAuthors(
            entities.stream().map(this::authorIdOf).collect(Collectors.toSet()));
    Map<Long, List<URI>> images = imagesOf(entities);
    Map<Long, ModerationContextResponse> contexts = contextsOf(entities);
    return entities.stream()
        .map(
            entity -> {
              AuthorProfile author = authors.get(authorIdOf(entity));
              return new ContentSnapshot(
                  targetType(),
                  entity.getId(),
                  statusOf(entity),
                  author.id(),
                  author.displayName(),
                  author.role(),
                  textOf(entity),
                  images.getOrDefault(entity.getId(), List.of()),
                  contexts.get(entity.getId()),
                  entity.getCreatedAt(),
                  entity.getUpdatedAt(),
                  revisionOf(entity.getUpdatedAt()));
            })
        .toList();
  }

  /** Mọi lần sửa nội dung hoặc đổi trạng thái đều đổi {@code updated_at}. */
  private static String revisionOf(Instant updatedAt) {
    return Long.toString(updatedAt.getEpochSecond(), 36)
        + "-"
        + Integer.toString(updatedAt.getNano(), 36);
  }
}
