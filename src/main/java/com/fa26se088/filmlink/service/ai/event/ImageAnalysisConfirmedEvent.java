package com.fa26se088.filmlink.service.ai.event;

/**
 * UC40, BR-67: Photographer vừa xác nhận hoặc sửa gợi ý của một ảnh. Phát trong transaction xác
 * nhận; nghe sau commit để tạo lại embedding.
 *
 * @param analysisId id {@code image_analyses}
 */
public record ImageAnalysisConfirmedEvent(Long analysisId) {}
