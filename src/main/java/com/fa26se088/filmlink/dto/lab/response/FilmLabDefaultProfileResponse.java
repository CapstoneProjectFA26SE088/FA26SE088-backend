package com.fa26se088.filmlink.dto.lab.response;

import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;

/**
 * UC77, BR-71: profile scan + in mặc định của lab.
 *
 * @param profile {@code null} khi lab chưa đặt (AI không khả dụng thì đơn dùng profile trung tính)
 */
public record FilmLabDefaultProfileResponse(ScanPrintProfile profile) {}
