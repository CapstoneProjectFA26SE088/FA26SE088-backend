package com.fa26se088.filmlink.service.lab.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.lab.response.LabCustomerOrderResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class LabCustomerServiceImplTest {

  private static final long OWNER_ID = 1L;
  private static final long LAB_ID = 7L;
  private static final long CUSTOMER_ID = 88L;

  private final LabAccessService labAccessService = mock(LabAccessService.class);
  private final LabCustomerReader reader = mock(LabCustomerReader.class);
  private final LabCustomerServiceImpl service =
      new LabCustomerServiceImpl(labAccessService, reader);

  @BeforeEach
  void setUp() {
    FilmLab lab = mock(FilmLab.class);
    when(lab.getId()).thenReturn(LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
  }

  @Test
  @DisplayName("UC14, BR-44: khách không có đơn nào với lab → LAB_CUSTOMER_NOT_FOUND")
  void orders_noneAtThisLab_throwsNotFound() {
    when(reader.findOrders(eq(LAB_ID), eq(CUSTOMER_ID), any()))
        .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

    assertThatThrownBy(
            () -> service.getMyCustomerOrders(OWNER_ID, CUSTOMER_ID, PageRequest.of(0, 20)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LAB_CUSTOMER_NOT_FOUND));
  }

  @Test
  @DisplayName("UC14: trang vượt trang cuối của khách có đơn → trang rỗng, không phải 404")
  void orders_pageBeyondLast_returnsEmptyPage() {
    when(reader.findOrders(eq(LAB_ID), eq(CUSTOMER_ID), any()))
        .thenReturn(
            new PageImpl<LabCustomerOrderResponse>(List.of(), PageRequest.of(5, 20), 3));

    var page = service.getMyCustomerOrders(OWNER_ID, CUSTOMER_ID, PageRequest.of(5, 20));

    assertThat(page.content()).isEmpty();
    assertThat(page.totalElements()).isEqualTo(3);
  }

  @ParameterizedTest(name = "{0} → {1}")
  @CsvSource({"Minh Anh, %minh anh%", "50%, %50!%%", "a_b, %a!_b%", "a!b, %a!!b%"})
  @DisplayName("UC14: ô tìm kiếm không phân biệt hoa thường, ký tự đại diện là ký tự thường")
  void containsPattern_escapesWildcards(String q, String expected) {
    assertThat(LabCustomerReader.containsPattern(q)).isEqualTo(expected);
  }
}
