package edu.handong.csee.histudy.controller;

import static edu.handong.csee.histudy.dto.AcademicTermDto.*;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.adminClaims;
import static edu.handong.csee.histudy.support.AuthClaimsFactory.userClaims;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import edu.handong.csee.histudy.controller.form.AcademicTermForm;
import edu.handong.csee.histudy.domain.Role;
import edu.handong.csee.histudy.domain.TermType;
import edu.handong.csee.histudy.dto.AcademicTermDto;
import edu.handong.csee.histudy.dto.TeamDto;
import edu.handong.csee.histudy.dto.TeamReportDto;
import edu.handong.csee.histudy.dto.UserDto;
import edu.handong.csee.histudy.interceptor.AuthenticationInterceptor;
import edu.handong.csee.histudy.matching.application.MatchingApplicationService;
import edu.handong.csee.histudy.observability.audit.AuditContext;
import edu.handong.csee.histudy.observability.audit.AuditContextResolver;
import edu.handong.csee.histudy.service.AcademicTermService;
import edu.handong.csee.histudy.service.DiscordService;
import edu.handong.csee.histudy.service.JwtService;
import edu.handong.csee.histudy.service.TeamService;
import edu.handong.csee.histudy.service.UserService;
import io.jsonwebtoken.Claims;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.result.MockMvcResultHandlers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(AdminController.class)
class AdminControllerTest {
  private final edu.handong.csee.histudy.observability.audit.AuditContext auditContext =
      new edu.handong.csee.histudy.observability.audit.AuditContext(
          "request-admin", 42L, edu.handong.csee.histudy.domain.Role.ADMIN);

  private MockMvc mockMvc;

  @Autowired private ObjectMapper objectMapper;

  @MockitoBean private AuthenticationInterceptor authenticationInterceptor;

  @MockitoBean private TeamService teamService;

  @MockitoBean private MatchingApplicationService matchingApplicationService;

  @MockitoBean private AuditContextResolver auditContextResolver;

  @MockitoBean private UserService userService;

  @MockitoBean private AcademicTermService academicTermService;

  @MockitoBean private JwtService jwtService;

  @MockitoBean private DiscordService discordService;

  @BeforeEach
  void setUp() throws Exception {
    when(authenticationInterceptor.preHandle(any(), any(), any())).thenReturn(true);
    when(auditContextResolver.resolve(any(), any())).thenReturn(auditContext);

    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new AdminController(
                    teamService,
                    userService,
                    academicTermService,
                    matchingApplicationService,
                    auditContextResolver))
            .setControllerAdvice(new ExceptionController(discordService))
            .addInterceptors(authenticationInterceptor)
            .build();
  }

  @Test
  void 관리자가_그룹활동조회시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    List<TeamDto> teams = List.of();
    when(teamService.getTeams(anyString())).thenReturn(teams);

    mockMvc
        .perform(get("/api/admin/manageGroup").requestAttr("claims", claims))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json"));
  }

  @Test
  void 관리자가_그룹보고서조회시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    TeamReportDto reportDto = mock(TeamReportDto.class);
    when(teamService.getTeamReports(anyLong(), anyString())).thenReturn(reportDto);

    mockMvc
        .perform(get("/api/admin/groupReport/1").requestAttr("claims", claims))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json"));
  }

  @Test
  void 관리자가_신청유저목록조회시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    List<UserDto.UserInfo> users = List.of();
    when(userService.getAppliedUsers()).thenReturn(users);

    mockMvc
        .perform(get("/api/admin/allUsers").requestAttr("claims", claims))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json"));
  }

  @Test
  void 관리자가_그룹매칭실행시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    AuditContext context = new AuditContext("request-admin", 42L, Role.ADMIN);
    when(auditContextResolver.resolve("admin@test.com", Role.ADMIN)).thenReturn(context);

    mockMvc
        .perform(post("/api/admin/team-match").requestAttr("claims", claims))
        .andExpect(status().isCreated());

    verify(matchingApplicationService).match(context);
    verify(auditContextResolver).resolve("admin@test.com", Role.ADMIN);
  }

  @Test
  void 일반유저가_그룹매칭실행시_실패() throws Exception {
    // Given
    Claims claims = userClaims("user@test.com");

    // When Then
    mockMvc
        .perform(post("/api/admin/team-match").requestAttr("claims", claims))
        .andExpect(status().isForbidden());

    verifyNoInteractions(matchingApplicationService, auditContextResolver);
  }

  @Test
  void 관리자가_미매칭유저조회시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    List<UserDto.UserInfo> users = List.of();
    when(userService.getUnmatchedUsers()).thenReturn(users);

    mockMvc
        .perform(get("/api/admin/unmatched-users").requestAttr("claims", claims))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json"));
  }

  @Test
  void 관리자가_유저지원폼삭제시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    AuditContext context = new AuditContext("request-delete", 42L, Role.ADMIN);
    when(auditContextResolver.resolve("admin@test.com", Role.ADMIN)).thenReturn(context);

    mockMvc
        .perform(delete("/api/admin/form").requestAttr("claims", claims).param("sid", "22500101"))
        .andExpect(status().isOk());
    verify(userService).deleteUserForm("22500101", context);
  }

  @Test
  void 비관리자_신청삭제는_감사문맥조회_전에_거절한다() throws Exception {
    // given
    Claims claims = userClaims("user@test.com");
    // when then
    mockMvc
        .perform(delete("/api/admin/form").requestAttr("claims", claims).param("sid", "22500101"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(userService, auditContextResolver);
  }

  @Test
  void 관리자가_유저정보수정시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    UserDto.UserEdit form = mock(UserDto.UserEdit.class);
    AuditContext context = new AuditContext("request-edit", 42L, Role.ADMIN);
    when(auditContextResolver.resolve("admin@test.com", Role.ADMIN)).thenReturn(context);

    mockMvc
        .perform(
            post("/api/admin/edit-user")
                .requestAttr("claims", claims)
                .contentType(MediaType.APPLICATION_JSON_VALUE)
                .content(objectMapper.writeValueAsString(form)))
        .andExpect(status().isOk());
    verify(userService).editUser(any(UserDto.UserEdit.class), eq(context));
  }

  @Test
  void 비관리자가_유저정보수정시_문맥조회와_편집을_실행하지_않는다() throws Exception {
    // given
    Claims claims = userClaims("user@test.com");
    // when
    var result =
        mockMvc.perform(
            post("/api/admin/edit-user")
                .requestAttr("claims", claims)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":1}"));
    // then
    result.andExpect(status().isForbidden());
    verifyNoInteractions(userService, auditContextResolver);
  }

  @Test
  void 관리자가_미배정유저목록조회시_성공() throws Exception {
    Claims claims = adminClaims("admin@test.com");

    List<UserDto.UserInfo> users = List.of();
    when(userService.getAppliedWithoutGroup()).thenReturn(users);

    mockMvc
        .perform(get("/api/admin/users/unassigned").requestAttr("claims", claims))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json"));
  }

  @Test
  void 일반유저가_관리자API접근시_실패() throws Exception {
    Claims claims = userClaims("user@test.com");

    mockMvc
        .perform(get("/api/admin/manageGroup").requestAttr("claims", claims))
        .andExpect(status().isForbidden());
  }

  @Test
  void 관리자가_학기생성시_성공() throws Exception {
    // Given
    Claims claims = adminClaims("admin@test.com");

    AcademicTermForm form = new AcademicTermForm(2025, TermType.SPRING);
    doNothing().when(academicTermService).createAcademicTerm(2025, TermType.SPRING, auditContext);

    // When & Then
    mockMvc
        .perform(
            post("/api/admin/academicTerm")
                .requestAttr("claims", claims)
                .contentType(MediaType.APPLICATION_JSON_VALUE)
                .content(objectMapper.writeValueAsString(form)))
        .andExpect(status().isCreated());

    verify(academicTermService).createAcademicTerm(2025, TermType.SPRING, auditContext);
  }

  @Test
  void 비관리자가_학기생성시_실패() throws Exception {
    // Given
    Claims claims = userClaims("user@test.com");

    AcademicTermForm form = new AcademicTermForm(2025, TermType.SPRING);

    // When & Then
    mockMvc
        .perform(
            post("/api/admin/academicTerm")
                .requestAttr("claims", claims)
                .contentType(MediaType.APPLICATION_JSON_VALUE)
                .content(objectMapper.writeValueAsString(form)))
        .andExpect(status().isForbidden());

    verify(academicTermService, never()).createAcademicTerm(any(), any(), any());
    verifyNoInteractions(auditContextResolver);
  }

  @Test
  void 관리자가_학기목록조회시_성공() throws Exception {
    // Given
    Claims claims = adminClaims("admin@test.com");

    List<AcademicTermItem> termItems =
        List.of(
            new AcademicTermItem(1L, 2024, TermType.FALL, false),
            new AcademicTermItem(2L, 2025, TermType.SPRING, true));
    AcademicTermDto response = new AcademicTermDto(termItems);
    when(academicTermService.getAllAcademicTerms()).thenReturn(response);

    // When & Then
    mockMvc
        .perform(get("/api/admin/academicTerm").requestAttr("claims", claims))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json"))
        .andExpect(jsonPath("$.academicTerms").isArray())
        .andExpect(jsonPath("$.academicTerms.length()").value(2))
        .andDo(MockMvcResultHandlers.print());

    verify(academicTermService).getAllAcademicTerms();
  }

  @Test
  void 비관리자가_학기목록조회시_실패() throws Exception {
    // Given
    Claims claims = userClaims("user@test.com");

    // When & Then
    mockMvc
        .perform(get("/api/admin/academicTerm").requestAttr("claims", claims))
        .andExpect(status().isForbidden());

    verify(academicTermService, never()).getAllAcademicTerms();
  }

  @Test
  void 관리자가_과목업로드양식다운로드시_CSV파일을_반환한다() throws Exception {
    // Given
    Claims claims = adminClaims("admin@test.com");
    String expectedContent =
        "\uFEFFtitle,code,prof\r\n" + "\"Software Engineering\",ITP40002,남재창\r\n";

    // When
    mockMvc
        .perform(get("/api/admin/academicTerm/course-template").requestAttr("claims", claims))

        // Then
        .andExpect(status().isOk())
        .andExpect(content().contentType("text/csv;charset=UTF-8"))
        .andExpect(
            header()
                .string(
                    "Content-Disposition", "attachment; filename=\"course-upload-template.csv\""))
        .andExpect(content().bytes(expectedContent.getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  void 비관리자가_과목업로드양식다운로드시_실패() throws Exception {
    // Given
    Claims claims = userClaims("user@test.com");

    // When
    mockMvc
        .perform(get("/api/admin/academicTerm/course-template").requestAttr("claims", claims))

        // Then
        .andExpect(status().isForbidden());
  }

  @Test
  void 관리자가_현재학기설정시_성공() throws Exception {
    // Given
    Claims claims = adminClaims("admin@test.com");

    Long termId = 1L;
    doNothing().when(academicTermService).setCurrentTerm(termId, auditContext);

    // When & Then
    mockMvc
        .perform(
            patch("/api/admin/academicTerm/{id}/current", termId).requestAttr("claims", claims))
        .andExpect(status().isOk());

    verify(academicTermService).setCurrentTerm(termId, auditContext);
  }

  @Test
  void 비관리자가_현재학기설정시_실패() throws Exception {
    // Given
    Claims claims = userClaims("user@test.com");

    Long termId = 1L;

    // When & Then
    mockMvc
        .perform(
            patch("/api/admin/academicTerm/{id}/current", termId).requestAttr("claims", claims))
        .andExpect(status().isForbidden());

    verify(academicTermService, never()).setCurrentTerm(any(), any());
    verifyNoInteractions(auditContextResolver);
  }

  @Test
  void 학기생성시_잘못된_JSON형식일때_실패() throws Exception {
    // Given
    Claims claims = adminClaims("admin@test.com");

    String invalidJson = "{\"year\": \"invalid\", \"term\": \"SPRING\"}";

    // When & Then
    mockMvc
        .perform(
            post("/api/admin/academicTerm")
                .requestAttr("claims", claims)
                .contentType(MediaType.APPLICATION_JSON_VALUE)
                .content(invalidJson))
        .andExpect(status().isBadRequest());

    verify(academicTermService, never()).createAcademicTerm(any(), any(), any());
    verifyNoInteractions(auditContextResolver);
  }
}
