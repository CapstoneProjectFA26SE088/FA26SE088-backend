package com.fa26se088.filmlink.dto.moderation.response;

import java.net.URI;
import java.time.Instant;

/** Tệp bằng chứng đính kèm khiếu nại kèm signed URL 15 phút (UC51). */
public record ComplaintEvidenceFileResponse(
    Long id,
    Long uploadedByAccountId,
    String fileName,
    String contentType,
    long sizeBytes,
    URI downloadUrl,
    Instant createdAt) {}
