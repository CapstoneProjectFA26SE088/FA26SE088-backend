package com.fa26se088.filmlink.dto.order.response;

/** UC22 (N-10): hành động Film Lab Owner hoặc Admin làm được trên đơn. */
public enum LabOrderActionCode {
  ACCEPT,
  REJECT,
  CONFIRM_RECEIPT,
  VIEW_SCHEDULE_PROPOSAL,
  CONFIRM_SCHEDULE,
  RECORD_NEXT_STAGE,
  UPLOAD_SCANS,
  SET_FULL_RESOLUTION_LINK,
  RECORD_DAMAGE,
  DELIVER_SCANS,
  RETURN_FILM,
  /** UC24 (N-11): chỉ có trong cây tiến trình của Admin. */
  REVERT_STAGE
}
