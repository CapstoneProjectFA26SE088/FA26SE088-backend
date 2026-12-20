package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.community.response.ForumAuthorResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Tác giả của Forum theo id tài khoản, nạp một lần cho cả trang. */
@Component
@RequiredArgsConstructor
class ForumAuthorReader {

  private final CommunityProfileReader profileReader;

  /** BR-02: huy hiệu Expert suy ra từ role hiện tại, không lưu. */
  Map<Long, ForumAuthorResponse> findAll(Collection<Long> accountIds) {
    return profileReader.findAuthors(accountIds).values().stream()
        .map(
            author ->
                new ForumAuthorResponse(
                    author.id(),
                    author.displayName(),
                    author.avatarUrl(),
                    author.role(),
                    author.role() == UserAccountRole.PHOTOGRAPHY_EXPERT))
        .collect(Collectors.toMap(ForumAuthorResponse::accountId, author -> author));
  }
}
