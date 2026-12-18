package com.fa26se088.filmlink.entity.moderation.enums;

/** UC50: quyết định của Moderator. {@link #RESTORE} chỉ sinh ra khi hoàn tác (UH-31). */
public enum ModerationDecision {
  KEEP,
  HIDE,
  REMOVE,
  RESTORE
}
