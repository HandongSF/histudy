package edu.handong.csee.histudy.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ImagePathMapperTest {

  private ImagePathMapper imagePathMapper;

  @BeforeEach
  void setUp() {
    imagePathMapper = new ImagePathMapper();
    ReflectionTestUtils.setField(imagePathMapper, "origin", "https://histudy.handong.edu");
    ReflectionTestUtils.setField(imagePathMapper, "imageBasePath", "/images");
  }

  @Test
  void 배너이미지경로는_기존_공개정적경로를_유지한다() {
    // given
    String bannerPath = "banner/promo.png";

    // when
    String result = imagePathMapper.getFullPath(bannerPath);

    // then
    assertThat(result).isEqualTo("https://histudy.handong.edu/images/banner/promo.png");
  }

  @Test
  void 보고서이미지경로는_인증API경로로_변환한다() {
    // given
    String reportPath = "reports/2025-1-group01-report_1.webp";

    // when
    String result = imagePathMapper.getFullPath(reportPath);

    // then
    assertThat(result)
        .isEqualTo("https://histudy.handong.edu/api/images/reports/2025-1-group01-report_1.webp");
  }

  @Test
  void 레거시_보고서파일명은_인증API경로로_변환한다() {
    // given
    String legacyFilename = "legacy.jpg";

    // when
    String result = imagePathMapper.getFullPath(legacyFilename);

    // then
    assertThat(result).isEqualTo("https://histudy.handong.edu/api/images/reports/legacy.jpg");
  }

  @Test
  void 파이어베이스_외부URL은_변경하지않는다() {
    // given
    String firebaseUrl = "https://firebasestorage.googleapis.com/v0/b/x/o/a.png";

    // when
    String result = imagePathMapper.getFullPath(firebaseUrl);

    // then
    assertThat(result).isEqualTo(firebaseUrl);
  }

  @Test
  void 다양한_보고서이미지URL을_상대경로로_정규화한다() {
    // given
    List<String> urls =
        List.of(
            "https://histudy.handong.edu/api/images/reports/a.webp",
            "https://histudy.handong.edu/api/images/reports/a.webp?v=1#top",
            "/api/images/reports/a.webp",
            "/histudy/api/images/reports/a.webp",
            "https://histudy.handong.edu/images/reports/a.webp",
            "https://histudy.handong.edu/images/reports/images/a.webp",
            "https://private.example/images/private.png");

    // when
    List<String> result = imagePathMapper.extractFilename(urls);

    // then
    assertThat(result)
        .containsExactly(
            "reports/a.webp",
            "reports/a.webp",
            "reports/a.webp",
            "reports/a.webp",
            "reports/a.webp",
            "reports/a.webp",
            "private.png");
  }
}
