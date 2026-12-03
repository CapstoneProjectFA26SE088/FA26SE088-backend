/**
 * Kiểu dữ liệu dùng chung của hồ sơ scan và in (UC77, BR-71): {@link
 * com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile}, enum nguồn / bề mặt giấy và {@link
 * com.fa26se088.filmlink.dto.common.profile.ProfileValidator} (khoảng giá trị).
 *
 * <p>Đặt ở {@code dto/common} vì ba domain ở ba tầng cùng dùng: {@code lab} (tầng 1, profile mặc
 * định của lab), {@code order} (tầng 3, chép vào cuộn / dòng in) và {@code ai} (tầng 4, đề xuất).
 * Đặt trong {@code entity/order} thì {@code lab} phải import ngược lên tầng 3.
 */
package com.fa26se088.filmlink.dto.common.profile;
