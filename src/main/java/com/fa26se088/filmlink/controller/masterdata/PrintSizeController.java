package com.fa26se088.filmlink.controller.masterdata;

import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.service.masterdata.PrintSizeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Danh mục khổ ảnh in (M-02a, BR-16, BR-63). */
@RestController
@RequestMapping("/api/v1/print-sizes")
@RequiredArgsConstructor
@Tag(
    name = "Master Data",
    description = "Danh mục thông số kỹ thuật ngành phim (MD-01, MD-02, UC53, BR-16, BR-32)")
public class PrintSizeController {

  private final PrintSizeService printSizeService;

  @GetMapping
  @Operation(
      summary = "Lấy danh sách khổ ảnh in đang hoạt động (BR-63)",
      description =
          "API công khai (No-Auth), chỉ trả các khổ ACTIVE (3R, 4R, 5R, 6R, 8R, A4), nhỏ trước"
              + " (theo widthMm, heightMm).")
  public List<PrintSizeResponse> getPrintSizes() {
    return printSizeService.getActivePrintSizes();
  }
}
