package com.fa26se088.filmlink.dto.marketplace.response;

import java.net.URI;

/** Ảnh bằng chứng đính kèm yêu cầu trả hàng ký gửi (UC66). */
public record ConsignmentReturnPhotoResponse(Long id, URI url, short displayOrder) {}
