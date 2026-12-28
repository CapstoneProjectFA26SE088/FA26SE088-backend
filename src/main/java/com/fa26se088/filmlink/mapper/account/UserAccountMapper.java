package com.fa26se088.filmlink.mapper.account;

import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.entity.account.UserAccount;
import java.net.URI;
import org.springframework.stereotype.Component;

/** Chuyển {@link UserAccount} sang DTO. Viết tay, không dùng MapStruct. */
@Component
public class UserAccountMapper {

  public UserAccountResponse toResponse(UserAccount account, URI avatarUrl) {
    return toResponse(account, avatarUrl, null);
  }

  public UserAccountResponse toResponse(UserAccount account, URI avatarUrl, URI coverUrl) {
    return new UserAccountResponse(
        account.getId(),
        account.getEmail(),
        account.getFullName(),
        account.getPhoneNumber(),
        account.getAvatarBlobKey(),
        account.getRole(),
        account.getStatus(),
        account.getEmailVerifiedAt(),
        account.getCreatedAt(),
        account.isMustChangePassword(),
        avatarUrl,
        account.isInAppNotificationEnabled(),
        account.isEmailNotificationEnabled(),
        account.isPushNotificationEnabled(),
        coverUrl);
  }
}
