package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.service.marketplace.pricing.AssetIdentityNormalizer.NormalizedAssetResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Kiểm thử đơn vị Layer 1 (V4 Algo 1): chuẩn hóa danh tính thiết bị trên dữ liệu Chợ Tốt thực tế. */
class AssetIdentityNormalizerImplTest {

  private final AssetIdentityNormalizerImpl normalizer = new AssetIdentityNormalizerImpl();

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Máy quay Sony Handycam MiniDV DCR-HC42",
        "Camcorder Panasonic VHS-C cổ",
        "Mic thu âm Boya BY-M1 chính hãng",
        "Micro Rode VideoMicro cho máy ảnh",
        "Thẻ nhớ Lexar SD Card 64GB 1000x",
        "Chân máy Tripod Benro nhôm nguyên khối",
        "Sạc pin R2CR5 charger cho máy film",
        "Máy chiếu phim Projector 8mm cổ",
        "Bán mic cài áo quay vlog"
      })
  @DisplayName("TC-RPE-L1-01 Chợ Tốt noise records (camcorder/mic/SD/tripod/charger) are flagged noise")
  void tcRpeL101_noiseKeywords_flaggedAsNoise(String rawTitle) {
    NormalizedAssetResult result = normalizer.normalize(null, rawTitle, null, false);

    assertThat(result.noise()).isTrue();
  }

  @ParameterizedTest
  @CsvSource({
    "Nikon, Micro-Nikkor 55mm f/2.8 AI-S, F",
    "Canon, Máy ảnh film Canon AE-1 Program body likenew, FD",
    "Olympus, Máy phim Olympus OM-1n ngoại hình đẹp, OM",
    "Minolta, Minolta X-700 hoạt động tốt, MD"
  })
  @DisplayName("TC-RPE-L1-02 Valid film gear including Micro-Nikkor is NOT falsely flagged as noise")
  void tcRpeL102_validFilmGear_notFlaggedAsNoise(String brand, String rawModel, String mount) {
    NormalizedAssetResult result = normalizer.normalize(brand, rawModel, mount, false);

    assertThat(result.noise()).isFalse();
    assertThat(result.comboBundle()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-L1-03 Vietnamese noise phrases and brand prefix strip cleanly to canonical model")
  void tcRpeL103_vietnameseNoiseAndBrandPrefix_normalizedIdentically() {
    String clean = normalizer.normalizeModelName("Canon", "Canon AE-1 Program");
    String noisyChoTot =
        normalizer.normalizeModelName(
            "Canon", "Máy ảnh film Canon AE-1 Program body ngoại hình đẹp ship cod");
    String noisyHyphen = normalizer.normalizeModelName("Nikon", "Máy film Nikon-FM2n likenew");
    String canonet = normalizer.normalizeModelName("Canon", "Canonet QL17 GIII fullbox");

    assertThat(clean).isEqualTo("AE1PROGRAM");
    assertThat(noisyChoTot).isEqualTo("AE1PROGRAM");
    assertThat(noisyHyphen).isEqualTo("FM2N");
    // "Canonet" must NOT have "Canon" stripped because 'e' is alphanumeric
    assertThat(canonet).isEqualTo("CANONETQL17GIII");
  }

  @ParameterizedTest
  @CsvSource({
    "Konica, Konica C35 EF kèm bao da, FIXED",
    "Canon, Canonet QL17 GIII + lens cố định 40mm f1.7, FD",
    "Nikon, Nikon One Touch 200 combo pin, F",
    "Olympus, Olympus Mju II đi kèm dây đeo, OM",
    "Yashica, Yashica Electro 35 GSN & bao da, CY"
  })
  @DisplayName("TC-RPE-L1-04 Fixed-lens whitelist overrides combo detection and nulls lens mount")
  void tcRpeL104_fixedLensWhitelist_notComboAndNullMount(
      String brand, String rawModel, String mount) {
    NormalizedAssetResult result = normalizer.normalize(brand, rawModel, mount, true);

    assertThat(result.fixedLensWhitelisted()).isTrue();
    assertThat(result.comboBundle()).isFalse();
    assertThat(result.sanitizedLensMount()).isNull();
    assertThat(result.noise()).isFalse();
  }

  @ParameterizedTest
  @CsvSource({
    "Canon, Canon AE-1 + lens 50mm f1.8, false",
    "Nikon, Nikon FM2n đi kèm 50mm f1.4 AI-S, false",
    "Pentax, Pentax K1000 & SMC 50mm f2, false",
    "Canon, Canon AE-1 với ống kính Nikon 50mm, false",
    "Minolta, Minolta SRT 101 body, true"
  })
  @DisplayName("TC-RPE-L1-05 Combo/bundle keywords, dual-brand text, and explicit flag mark comboBundle")
  void tcRpeL105_comboSignals_flaggedAsComboBundle(
      String brand, String rawModel, boolean explicitCombo) {
    NormalizedAssetResult result = normalizer.normalize(brand, rawModel, "FD", explicitCombo);

    assertThat(result.fixedLensWhitelisted()).isFalse();
    assertThat(result.comboBundle()).isTrue();
    assertThat(result.sanitizedLensMount()).isEqualTo("FD");
  }

  @Test
  @DisplayName("TC-RPE-PA-A1-01 Phase A V4 Benchmark: Chợ Tốt hygiene, combo, fixed-lens whitelist, and noise")
  void tcRpePaA101_phaseAV4Benchmark_printsAndAssertsExactHygiene() {
    NormalizedAssetResult srt101 = normalizer.normalize("Minolta", "Minolta SRT 101", null, false);
    NormalizedAssetResult srtCombo =
        normalizer.normalize("Minolta", "Minolta SRT 101 kèm lens 50mm f1.4", null, false);
    NormalizedAssetResult spotmaticCombo =
        normalizer.normalize("Pentax", "Pentax Spotmatic SP + len 55mm", null, false);
    NormalizedAssetResult dualBrandCombo =
        normalizer.normalize(null, "Mamiya 6 & Yashica Flex", null, false);
    NormalizedAssetResult nikonF601 = normalizer.normalize("Nikon", "Nikon F-601 body", null, false);

    NormalizedAssetResult konicaC35 = normalizer.normalize("Konica", "Konica C35 EF", "EF", false);
    NormalizedAssetResult canonetQl17 = normalizer.normalize("Canon", "Canonet QL17", "FD", false);
    NormalizedAssetResult nikonOneTouch =
        normalizer.normalize("Nikon", "Nikon One Touch 200", "F", false);

    NormalizedAssetResult noiseHandycam =
        normalizer.normalize(null, "Sony Handycam máy quay film", null, false);
    NormalizedAssetResult noiseBoya = normalizer.normalize(null, "Micro BOYA BY-M1", null, false);
    NormalizedAssetResult noiseSxs =
        normalizer.normalize(null, "Thẻ nhớ Sony SxS 64GB", null, false);
    NormalizedAssetResult noiseTripod = normalizer.normalize(null, "Chân máy Tripod", null, false);
    NormalizedAssetResult noiseCharger = normalizer.normalize(null, "Sạc pin R2CR5", null, false);

    printResult("Minolta SRT 101", srt101);
    printResult("Minolta SRT 101 kèm lens 50mm f1.4", srtCombo);
    printResult("Pentax Spotmatic SP + len 55mm", spotmaticCombo);
    printResult("Mamiya 6 & Yashica Flex", dualBrandCombo);
    printResult("Nikon F-601 body", nikonF601);
    printResult("Konica C35 EF (mount=EF)", konicaC35);
    printResult("Canonet QL17 (mount=FD)", canonetQl17);
    printResult("Nikon One Touch 200 (mount=F)", nikonOneTouch);
    printResult("Sony Handycam máy quay film", noiseHandycam);
    printResult("Micro BOYA BY-M1", noiseBoya);
    printResult("Thẻ nhớ Sony SxS 64GB", noiseSxs);
    printResult("Chân máy Tripod", noiseTripod);
    printResult("Sạc pin R2CR5", noiseCharger);

    assertThat(srt101.normalizedModel()).isEqualTo("SRT101");
    assertThat(srt101.comboBundle()).isFalse();
    assertThat(srt101.noise()).isFalse();

    assertThat(srtCombo.comboBundle()).isTrue();
    assertThat(srtCombo.noise()).isFalse();
    assertThat(spotmaticCombo.comboBundle()).isTrue();
    assertThat(spotmaticCombo.noise()).isFalse();
    assertThat(dualBrandCombo.comboBundle()).isTrue();
    assertThat(dualBrandCombo.noise()).isFalse();

    assertThat(nikonF601.normalizedModel()).isEqualTo("F601");
    assertThat(nikonF601.comboBundle()).isFalse();
    assertThat(nikonF601.noise()).isFalse();

    assertThat(konicaC35.fixedLensWhitelisted()).isTrue();
    assertThat(konicaC35.sanitizedLensMount()).isNull();
    assertThat(konicaC35.comboBundle()).isFalse();

    assertThat(canonetQl17.fixedLensWhitelisted()).isTrue();
    assertThat(canonetQl17.sanitizedLensMount()).isNull();
    assertThat(canonetQl17.comboBundle()).isFalse();

    assertThat(nikonOneTouch.fixedLensWhitelisted()).isTrue();
    assertThat(nikonOneTouch.sanitizedLensMount()).isNull();
    assertThat(nikonOneTouch.comboBundle()).isFalse();

    assertThat(noiseHandycam.noise()).isTrue();
    assertThat(noiseBoya.noise()).isTrue();
    assertThat(noiseSxs.noise()).isTrue();
    assertThat(noiseTripod.noise()).isTrue();
    assertThat(noiseCharger.noise()).isTrue();
  }

  @ParameterizedTest
  @CsvSource({
    "Canon, Canon AE-1 Program + FD 50mm f/1.4, FD",
    "Nikon, Nikon FM2n Black + Nikkor 50mm f/1.8, F",
    "Olympus, Olympus OM-1n + Zuiko 50mm f/1.8, OM",
    "Minolta, Minolta X-700 + MD 50mm f/1.7, MD",
    "Pentax, Pentax K1000 SE + SMC 50mm f/2, K"
  })
  @DisplayName("TC-RPE-L1-06 Staging combo listings using ' + ' without literal 'lens' are flagged comboBundle")
  void tcRpeL106_plusSeparatorWithoutLensWord_flaggedAsComboBundle(
      String brand, String rawModel, String mount) {
    NormalizedAssetResult result = normalizer.normalize(brand, rawModel, mount, false);

    assertThat(result.comboBundle()).isTrue();
    assertThat(result.noise()).isFalse();
    assertThat(result.sanitizedLensMount()).isEqualTo(mount);
  }

  private static void printResult(String label, NormalizedAssetResult r) {
    System.out.printf(
        "[AUDIT-A1] input=\"%s\" -> brand=%s, model=%s, mount=%s, whitelisted=%s, combo=%s, noise=%s%n",
        label,
        r.normalizedBrand(),
        r.normalizedModel(),
        r.sanitizedLensMount(),
        r.fixedLensWhitelisted(),
        r.comboBundle(),
        r.noise());
  }
}
