package edu.handong.csee.histudy.controller;

import static edu.handong.csee.histudy.support.AuthClaimsFactory.adminClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.invalidRoleClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.memberClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.userClaims;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.handong.csee.histudy.dto.TeamRankDto;
import edu.handong.csee.histudy.exception.InvalidTokenTypeException;
import edu.handong.csee.histudy.interceptor.AuthenticationInterceptor;
import edu.handong.csee.histudy.service.DiscordService;
import edu.handong.csee.histudy.service.JwtService;
import edu.handong.csee.histudy.service.TeamService;
import io.jsonwebtoken.Claims;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RankControllerTest {

  private TeamService teamService;
  private JwtService jwtService;
  private DiscordService discordService;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    teamService = mock(TeamService.class);
    jwtService = mock(JwtService.class);
    discordService = mock(DiscordService.class);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new RankController(teamService))
            .setControllerAdvice(new ExceptionController(discordService))
            .build();
  }

  @Test
  void 로그인한사용자는_썸네일포함_랭킹을_조회할수있다() throws Exception {
    // given
    List<Claims> authorizedClaims =
        List.of(
            userClaims("user@test.com"),
            memberClaims("member@test.com"),
            adminClaims("admin@test.com"));
    when(teamService.getAllTeams()).thenReturn(new TeamRankDto(List.of()));

    // when then
    for (Claims claims : authorizedClaims) {
      mockMvc
          .perform(get("/api/ranks").requestAttr("claims", claims))
          .andExpect(status().isOk())
          .andExpect(content().contentType("application/json"));
    }
    verify(teamService, times(3)).getAllTeams();
  }

  @Test
  void 권한이_유효하지않은_토큰으로_랭킹을_조회하면_403을_반환한다() throws Exception {
    // given
    Claims claims = invalidRoleClaims("guest@test.com");

    // when then
    mockMvc
        .perform(get("/api/ranks").requestAttr("claims", claims))
        .andExpect(status().isForbidden());
    verifyNoInteractions(teamService);
  }

  @Test
  void 인증헤더없이_랭킹을_조회하면_401을_반환한다() throws Exception {
    // given
    when(jwtService.extractToken(any())).thenThrow(new InvalidTokenTypeException());
    MockMvc securedMockMvc =
        MockMvcBuilders.standaloneSetup(new RankController(teamService))
            .setControllerAdvice(new ExceptionController(discordService))
            .addInterceptors(new AuthenticationInterceptor(jwtService))
            .build();

    // when then
    securedMockMvc.perform(get("/api/ranks")).andExpect(status().isUnauthorized());
    verifyNoInteractions(teamService);
  }
}
