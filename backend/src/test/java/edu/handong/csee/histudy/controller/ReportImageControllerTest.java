package edu.handong.csee.histudy.controller;

import static edu.handong.csee.histudy.support.AuthClaimsFactory.adminClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.invalidRoleClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.memberClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.userClaims;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.handong.csee.histudy.exception.InvalidTokenTypeException;
import edu.handong.csee.histudy.interceptor.AuthenticationInterceptor;
import edu.handong.csee.histudy.service.DiscordService;
import edu.handong.csee.histudy.service.ImageService;
import edu.handong.csee.histudy.service.JwtService;
import io.jsonwebtoken.Claims;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ReportImageControllerTest {

  private final byte[] imageBytes = "webp-content".getBytes(StandardCharsets.UTF_8);

  private ImageService imageService;
  private JwtService jwtService;
  private DiscordService discordService;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    imageService = mock(ImageService.class);
    jwtService = mock(JwtService.class);
    discordService = mock(DiscordService.class);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new ReportImageController(imageService))
            .setControllerAdvice(new ExceptionController(discordService))
            .build();
  }

  @Test
  void 로그인한사용자는_보고서이미지를_조회할수있다() throws Exception {
    // given
    List<Claims> authorizedClaims =
        List.of(
            userClaims("user@test.com"),
            memberClaims("member@test.com"),
            adminClaims("admin@test.com"));
    ImageService.ReportImageResource imageResource =
        new ImageService.ReportImageResource(
            new ByteArrayResource(imageBytes), MediaType.parseMediaType("image/webp"));
    when(imageService.loadReportImage("sample.webp")).thenReturn(Optional.of(imageResource));

    // when then
    for (Claims claims : authorizedClaims) {
      mockMvc
          .perform(get("/api/images/reports/sample.webp").requestAttr("claims", claims))
          .andExpect(status().isOk())
          .andExpect(content().contentType("image/webp"))
          .andExpect(content().bytes(imageBytes))
          .andExpect(header().string("Cache-Control", containsString("private")))
          .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }
  }

  @Test
  void 없는_보고서이미지를_조회하면_404를_반환한다() throws Exception {
    // given
    when(imageService.loadReportImage("missing.webp")).thenReturn(Optional.empty());

    // when then
    mockMvc
        .perform(
            get("/api/images/reports/missing.webp").requestAttr("claims", userClaims("u@test.com")))
        .andExpect(status().isNotFound());
  }

  @Test
  void 권한이_유효하지않은_토큰으로_보고서이미지를_조회하면_403을_반환한다() throws Exception {
    // given
    Claims claims = invalidRoleClaims("guest@test.com");

    // when then
    mockMvc
        .perform(get("/api/images/reports/sample.webp").requestAttr("claims", claims))
        .andExpect(status().isForbidden());
    verifyNoInteractions(imageService);
  }

  @Test
  void 인증헤더없이_보고서이미지를_조회하면_401을_반환한다() throws Exception {
    // given
    when(jwtService.extractToken(any())).thenThrow(new InvalidTokenTypeException());
    MockMvc securedMockMvc =
        MockMvcBuilders.standaloneSetup(new ReportImageController(imageService))
            .setControllerAdvice(new ExceptionController(discordService))
            .addInterceptors(new AuthenticationInterceptor(jwtService))
            .build();

    // when then
    securedMockMvc
        .perform(get("/api/images/reports/sample.webp"))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(imageService);
  }
}
