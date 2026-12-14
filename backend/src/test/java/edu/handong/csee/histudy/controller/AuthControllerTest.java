package edu.handong.csee.histudy.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import edu.handong.csee.histudy.controller.form.TokenForm;
import edu.handong.csee.histudy.domain.Role;
import edu.handong.csee.histudy.domain.StudyApplicant;
import edu.handong.csee.histudy.domain.User;
import edu.handong.csee.histudy.exception.InvalidCredentialException;
import edu.handong.csee.histudy.jwt.GrantType;
import edu.handong.csee.histudy.jwt.JwtPair;
import edu.handong.csee.histudy.service.DiscordService;
import edu.handong.csee.histudy.service.GoogleCredentialVerifier;
import edu.handong.csee.histudy.service.GoogleCredentialVerifier.GoogleIdentity;
import edu.handong.csee.histudy.service.JwtService;
import edu.handong.csee.histudy.service.UserService;
import io.jsonwebtoken.Claims;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest({AuthController.class, ExceptionController.class})
class AuthControllerTest {

  @Autowired private MockMvc mockMvc;

  @MockitoBean private UserService userService;

  @MockitoBean private JwtService jwtService;

  @MockitoBean private DiscordService discordService;

  @MockitoBean private GoogleCredentialVerifier googleCredentialVerifier;

  @BeforeEach
  void stubValidCredential() {
    when(googleCredentialVerifier.verify("google-id-token"))
        .thenReturn(new GoogleIdentity("google-sub", "user@test.com", "handong.ac.kr", true));
  }

  @Autowired private ObjectMapper objectMapper;

  @Test
  void 사용자가_로그인시_성공() throws Exception {
    User user = mock(User.class);
    when(user.getEmail()).thenReturn("user@test.com");
    when(user.getName()).thenReturn("Test User");
    when(user.getRole()).thenReturn(Role.USER);

    JwtPair tokens = new JwtPair(List.of("access-token", "refresh-token"));

    when(userService.getUser(any())).thenReturn(user);
    when(userService.getUserInfo(anyString())).thenReturn(Optional.empty());
    when(jwtService.issueToken(anyString(), anyString(), any(Role.class))).thenReturn(tokens);

    mockMvc
        .perform(loginRequest())
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"))
        .andExpect(jsonPath("$.isRegistered").value(true))
        .andExpect(jsonPath("$.tokenType").value("Bearer "))
        .andExpect(jsonPath("$.role").value("USER"));
  }

  @Test
  void 검증된_토큰의_sub로_사용자를_찾는다() throws Exception {
    // Given
    User user = mock(User.class);
    when(user.getEmail()).thenReturn("user@test.com");
    when(user.getName()).thenReturn("Test User");
    when(user.getRole()).thenReturn(Role.USER);

    when(userService.getUser(any())).thenReturn(user);
    when(userService.getUserInfo(anyString())).thenReturn(Optional.empty());
    when(jwtService.issueToken(anyString(), anyString(), any(Role.class)))
        .thenReturn(new JwtPair(List.of("access-token", "refresh-token")));

    // When
    mockMvc.perform(loginRequest()).andExpect(status().isOk());

    // Then
    verify(googleCredentialVerifier).verify("google-id-token");
    verify(userService).getUser(Optional.of("google-sub"));
  }

  @Test
  void 유효하지않은_토큰으로_로그인시_401() throws Exception {
    // Given
    doThrow(new InvalidCredentialException()).when(googleCredentialVerifier).verify(anyString());

    // When
    mockMvc.perform(loginRequest()).andExpect(status().isUnauthorized());

    // Then
    verify(userService, never()).getUser(any());
    verify(jwtService, never()).issueToken(anyString(), anyString(), any(Role.class));
  }

  @Test
  void sub_파라미터로는_로그인할_수_없다() throws Exception {
    // Given
    String sub = "google-sub";

    // When
    mockMvc
        .perform(get("/api/auth/login").param("sub", sub))
        .andExpect(status().is4xxClientError());

    // Then
    verify(userService, never()).getUser(any());
  }

  @Test
  void 사용자가_토큰재발급시_성공() throws Exception {
    TokenForm tokenForm = new TokenForm("refresh_token", "refresh-token");

    Claims claims = mock(Claims.class);
    when(claims.getSubject()).thenReturn("user@test.com");

    when(jwtService.validate(anyString())).thenReturn(claims);
    when(jwtService.issueToken(any(Claims.class), any(GrantType.class)))
        .thenReturn("new-access-token");

    mockMvc
        .perform(
            post("/api/auth/token")
                .contentType(MediaType.APPLICATION_JSON_VALUE)
                .content(objectMapper.writeValueAsString(tokenForm)))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"))
        .andExpect(jsonPath("$.tokenType").value("Bearer "))
        .andExpect(jsonPath("$.grantType").value("ACCESS_TOKEN"))
        .andExpect(jsonPath("$.token").value("new-access-token"));
  }

  @Test
  void 사용자가_토큰없이재발급시_실패() throws Exception {
    TokenForm tokenForm = new TokenForm("refresh_token", null);

    mockMvc
        .perform(
            post("/api/auth/token")
                .contentType(MediaType.APPLICATION_JSON_VALUE)
                .content(objectMapper.writeValueAsString(tokenForm)))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void 그룹배정된사용자_로그인시_MEMBER역할반환() throws Exception {
    User user = mock(User.class);
    when(user.getEmail()).thenReturn("member@test.com");
    when(user.getName()).thenReturn("Test Member");
    when(user.getRole()).thenReturn(Role.USER);

    StudyApplicant applicant = mock(StudyApplicant.class);
    when(applicant.hasStudyGroup()).thenReturn(true);

    JwtPair tokens = new JwtPair(List.of("access-token", "refresh-token"));

    when(userService.getUser(any())).thenReturn(user);
    when(userService.getUserInfo(anyString())).thenReturn(Optional.of(applicant));
    when(jwtService.issueToken(anyString(), anyString(), any(Role.class))).thenReturn(tokens);

    mockMvc
        .perform(loginRequest())
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"))
        .andExpect(jsonPath("$.role").value("MEMBER"));
  }

  @Test
  void 관리자사용자_로그인시_ADMIN역할반환() throws Exception {
    User admin = mock(User.class);
    when(admin.getEmail()).thenReturn("admin@test.com");
    when(admin.getName()).thenReturn("Test Admin");
    when(admin.getRole()).thenReturn(Role.ADMIN);

    JwtPair tokens = new JwtPair(List.of("access-token", "refresh-token"));

    when(userService.getUser(any())).thenReturn(admin);
    when(jwtService.issueToken(anyString(), anyString(), any(Role.class))).thenReturn(tokens);

    mockMvc
        .perform(loginRequest())
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"))
        .andExpect(jsonPath("$.role").value("ADMIN"));
  }

  private static RequestBuilder loginRequest() {
    return post("/api/auth/login")
        .contentType(MediaType.APPLICATION_JSON_VALUE)
        .content("{\"credential\":\"google-id-token\"}");
  }
}
