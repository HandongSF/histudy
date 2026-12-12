package edu.handong.csee.histudy.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.handong.csee.histudy.domain.AcademicTerm;
import edu.handong.csee.histudy.domain.Course;
import edu.handong.csee.histudy.domain.Role;
import edu.handong.csee.histudy.domain.StudyApplicant;
import edu.handong.csee.histudy.domain.StudyGroup;
import edu.handong.csee.histudy.domain.TermType;
import edu.handong.csee.histudy.domain.User;
import edu.handong.csee.histudy.dto.CourseDto;
import edu.handong.csee.histudy.dto.CourseIdDto;
import edu.handong.csee.histudy.exception.CourseInUseException;
import edu.handong.csee.histudy.exception.CourseNotFoundException;
import edu.handong.csee.histudy.exception.NoCurrentTermFoundException;
import edu.handong.csee.histudy.exception.StudyGroupNotFoundException;
import edu.handong.csee.histudy.observability.audit.*;
import edu.handong.csee.histudy.service.repository.fake.FakeAcademicTermRepository;
import edu.handong.csee.histudy.service.repository.fake.FakeCourseRepository;
import edu.handong.csee.histudy.service.repository.fake.FakeStudyGroupRepository;
import edu.handong.csee.histudy.service.repository.fake.FakeUserRepository;
import edu.handong.csee.histudy.util.CourseCSV;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CourseServiceTest {
  private final AuditContext context = new AuditContext("request", 42L, Role.ADMIN);
  private final java.util.List<Object> events = new ArrayList<>();

  private final AcademicTerm currentTerm =
      AcademicTerm.builder().academicYear(2025).semester(TermType.SPRING).isCurrent(true).build();
  private final AcademicTerm previousTerm =
      AcademicTerm.builder().academicYear(2024).semester(TermType.FALL).isCurrent(false).build();
  private final User memberUser =
      User.builder()
          .sub("sub-1")
          .sid("22230001")
          .email("member@histudy.com")
          .name("Member")
          .role(Role.USER)
          .build();
  private final Course currentCourse =
      Course.builder()
          .name("자료구조")
          .code("CSEE201")
          .professor("Kim")
          .academicTerm(currentTerm)
          .build();
  private final Course previousCourse =
      Course.builder()
          .name("운영체제")
          .code("CSEE301")
          .professor("Lee")
          .academicTerm(previousTerm)
          .build();
  private final List<CourseCSV> replacementCsvData =
      List.of(
          CourseCSV.builder().code("CSEE101").title("프로그래밍입문").professor("Kim").build(),
          CourseCSV.builder().code("CSEE102").title("이산수학").professor("Lee").build());

  private FakeCourseRepository courseRepository;
  private FakeUserRepository userRepository;
  private FakeAcademicTermRepository academicTermRepository;
  private FakeStudyGroupRepository studyGroupRepository;
  private CourseService courseService;

  @BeforeEach
  void setUp() {
    courseRepository = new FakeCourseRepository();
    userRepository = new FakeUserRepository();
    academicTermRepository = new FakeAcademicTermRepository();
    studyGroupRepository = new FakeStudyGroupRepository();
    courseService =
        new CourseService(
            events::add,
            courseRepository,
            userRepository,
            academicTermRepository,
            studyGroupRepository);
  }

  @Test
  void 현재_학기_과목_목록을_조회하면_현재_학기_과목만_반환한다() {
    // Given
    academicTermRepository.save(currentTerm);
    academicTermRepository.save(previousTerm);
    courseRepository.saveAll(List.of(currentCourse, previousCourse));

    // When
    List<CourseDto.CourseInfo> result = courseService.getCurrentCourses();

    // Then
    assertThat(result).hasSize(1);
    assertThat(result.get(0).getName()).isEqualTo("자료구조");
  }

  @Test
  void 과목명을_검색하면_검색어와_일치하는_과목을_반환한다() {
    // Given
    academicTermRepository.save(currentTerm);
    courseRepository.saveAll(
        List.of(
            Course.builder()
                .name("Algorithms")
                .code("CSEE221")
                .professor("Kim")
                .academicTerm(currentTerm)
                .build(),
            Course.builder()
                .name("Database")
                .code("CSEE223")
                .professor("Park")
                .academicTerm(currentTerm)
                .build()));

    // When
    List<CourseDto.CourseInfo> result = courseService.search("algo");

    // Then
    assertThat(result).hasSize(1);
    assertThat(result.get(0).getName()).isEqualTo("Algorithms");
  }

  @Test
  void 과목_CSV로_교체하면_기존_과목을_대체한다() {
    // Given
    academicTermRepository.save(currentTerm);
    courseRepository.saveAll(
        List.of(
            Course.builder()
                .name("Old Course")
                .code("OLD101")
                .professor("Old")
                .academicTerm(currentTerm)
                .build()));

    // When
    courseService.replaceCourses(replacementCsvData, context);

    // Then
    assertThat(courseRepository.findAll()).hasSize(2);
    assertThat(courseRepository.findAll())
        .extracting(Course::getName)
        .containsExactlyInAnyOrder("프로그래밍입문", "이산수학");
    assertThat(courseRepository.findAll())
        .allMatch(course -> course.getAcademicTerm().equals(currentTerm));
  }

  @Test
  void 사용중인_현재_학기_과목이_있으면_CSV_교체를_거절한다() {
    // Given
    academicTermRepository.save(currentTerm);
    Course savedCourse = courseRepository.saveAll(List.of(currentCourse)).get(0);
    courseRepository.markReferenced(savedCourse.getCourseId());

    // When Then
    assertThatThrownBy(() -> courseService.replaceCourses(replacementCsvData, context))
        .isInstanceOf(CourseInUseException.class)
        .hasMessage("사용 중인 강의는 삭제할 수 없습니다.");
    assertThat(events).singleElement().isInstanceOf(CourseChangeRejectedEvent.class);
    assertThat(courseRepository.findAll()).containsExactly(savedCourse);
  }

  @Test
  void 다른_학기의_사용중인_과목이_있어도_CSV_교체를_허용한다() {
    // Given
    AcademicTerm anotherCurrentTerm =
        AcademicTerm.builder().academicYear(2026).semester(TermType.SPRING).isCurrent(true).build();
    academicTermRepository.save(currentTerm);
    academicTermRepository.save(anotherCurrentTerm);
    Course savedCurrentCourse = courseRepository.saveAll(List.of(currentCourse)).get(0);
    Course referencedOtherTermCourse =
        courseRepository
            .saveAll(
                List.of(
                    Course.builder()
                        .name("알고리즘")
                        .code("CSEE202")
                        .professor("Park")
                        .academicTerm(anotherCurrentTerm)
                        .build()))
            .get(0);
    courseRepository.markReferenced(referencedOtherTermCourse.getCourseId());

    // When
    courseService.replaceCourses(replacementCsvData, context);

    // Then
    assertThat(courseRepository.findAll()).doesNotContain(savedCurrentCourse);
    assertThat(courseRepository.findAll()).contains(referencedOtherTermCourse);
    assertThat(courseRepository.findAll())
        .filteredOn(course -> course.getAcademicTerm().equals(currentTerm))
        .extracting(Course::getName)
        .containsExactlyInAnyOrder("프로그래밍입문", "이산수학");
  }

  @Test
  void 현재_학기_없이_과목_CSV로_교체하면_예외가_발생한다() {
    // Given
    // When Then
    assertThatThrownBy(() -> courseService.replaceCourses(replacementCsvData, context))
        .isInstanceOf(NoCurrentTermFoundException.class);
  }

  @Test
  void 그룹_과목_정보를_조회하면_같은_그룹의_과목을_반환한다() {
    // Given
    academicTermRepository.save(currentTerm);
    User user = userRepository.save(memberUser);
    Course commonCourse = courseRepository.saveAll(List.of(currentCourse)).get(0);
    StudyApplicant applicant =
        StudyApplicant.of(currentTerm, user, List.of(), List.of(commonCourse));
    StudyGroup group = StudyGroup.of(1, currentTerm, List.of(applicant));
    studyGroupRepository.save(group);

    // When
    List<CourseDto.CourseInfo> result = courseService.getTeamCourses("member@histudy.com");

    // Then
    assertThat(result).hasSize(1);
    assertThat(result.get(0).getName()).isEqualTo("자료구조");
  }

  @Test
  void 그룹이_없는_유저가_그룹_과목_정보를_조회하면_예외가_발생한다() {
    // Given
    academicTermRepository.save(currentTerm);
    userRepository.save(memberUser);

    // When Then
    assertThatThrownBy(() -> courseService.getTeamCourses("member@histudy.com"))
        .isInstanceOf(StudyGroupNotFoundException.class);
  }

  @Test
  void 등록된_과목을_삭제하면_과목이_제거된다() {
    // Given
    academicTermRepository.save(currentTerm);
    Course savedCourse = courseRepository.saveAll(List.of(currentCourse)).get(0);

    // When
    int result = courseService.deleteCourse(new CourseIdDto(savedCourse.getCourseId()), context);

    // Then
    assertThat(events)
        .containsExactly(
            new CourseDeletedEvent(
                context, currentTerm.getAcademicTermId(), savedCourse.getCourseId(), true, true));
    assertThat(result).isEqualTo(1);
    assertThat(courseRepository.findAll()).isEmpty();
  }

  @Test
  void 현재_학기_미사용_과목을_삭제하면_과목이_제거된다() {
    // Given
    Course savedCourse = courseRepository.saveAll(List.of(currentCourse)).get(0);

    // When
    courseService.deleteCurrentCourse(savedCourse.getCourseId(), context);

    // Then
    assertThat(courseRepository.findAll()).isEmpty();
  }

  @Test
  void 없는_과목을_삭제하면_예외가_발생한다() {
    // Given
    // When Then
    assertThatThrownBy(() -> courseService.deleteCurrentCourse(999L, context))
        .isInstanceOf(CourseNotFoundException.class);
  }

  @Test
  void 과거_학기_과목을_삭제하면_예외가_발생한다() {
    // Given
    Course savedCourse = courseRepository.saveAll(List.of(previousCourse)).get(0);

    // When Then
    assertThatThrownBy(() -> courseService.deleteCurrentCourse(savedCourse.getCourseId(), context))
        .isInstanceOf(CourseNotFoundException.class);
  }

  @Test
  void 학기정보가_없는_과목을_삭제하면_예외가_발생한다() {
    // Given
    Course courseWithoutTerm =
        Course.builder().name("잘못된 과목").code("INVALID").professor("Unknown").build();
    Course savedCourse = courseRepository.saveAll(List.of(courseWithoutTerm)).get(0);

    // When Then
    assertThatThrownBy(() -> courseService.deleteCurrentCourse(savedCourse.getCourseId(), context))
        .isInstanceOf(CourseNotFoundException.class);
    assertThat(events).isEmpty();
    assertThat(courseRepository.findAll()).containsExactly(savedCourse);
  }

  @Test
  void 사용중인_과목을_삭제하면_예외가_발생한다() {
    // Given
    Course savedCourse = courseRepository.saveAll(List.of(currentCourse)).get(0);
    courseRepository.markReferenced(savedCourse.getCourseId());

    // When Then
    assertThatThrownBy(() -> courseService.deleteCurrentCourse(savedCourse.getCourseId(), context))
        .isInstanceOf(CourseInUseException.class)
        .hasMessage("사용 중인 강의는 삭제할 수 없습니다.");
    assertThat(events).singleElement().isInstanceOf(CourseChangeRejectedEvent.class);
    assertThat(courseRepository.findAll()).containsExactly(savedCourse);
  }

  @Test
  void 감사문맥없이_과목을_삭제하면_변경전에_실패한다() {
    // given
    Course saved = courseRepository.saveAll(List.of(currentCourse)).get(0);
    // when then
    assertThatThrownBy(() -> courseService.deleteCourse(new CourseIdDto(saved.getCourseId()), null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> courseService.deleteCurrentCourse(saved.getCourseId(), null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> courseService.replaceCourses(replacementCsvData, null))
        .isInstanceOf(NullPointerException.class);
    assertThat(courseRepository.findAll()).containsExactly(saved);
    assertThat(events).isEmpty();
  }

  @Test
  void 구형삭제는_과거학기의_과목도_기존정책대로_삭제한다() {
    // given
    academicTermRepository.save(previousTerm);
    Course saved = courseRepository.saveAll(List.of(previousCourse)).get(0);
    courseRepository.markReferenced(saved.getCourseId());

    // when
    int result = courseService.deleteCourse(new CourseIdDto(saved.getCourseId()), context);

    // then
    assertThat(result).isEqualTo(1);
    assertThat(courseRepository.findAll()).isEmpty();
    assertThat(events)
        .containsExactly(
            new CourseDeletedEvent(
                context, previousTerm.getAcademicTermId(), saved.getCourseId(), true, true));
  }

  @Test
  void 구형삭제의_대상이_없으면_영과_변경없음_이벤트를_반환한다() {
    // given
    Long missingId = 999L;

    // when
    int result = courseService.deleteCourse(new CourseIdDto(missingId), context);

    // then
    assertThat(result).isZero();
    assertThat(events)
        .containsExactly(new CourseDeletedEvent(context, null, missingId, false, true));
  }

  @Test
  void 구형삭제는_학기가_없는_과목의_성공도_기록한다() {
    // given
    Course saved = courseRepository.saveAll(List.of(Course.builder().name("과목").build())).get(0);

    // when
    int result = courseService.deleteCourse(new CourseIdDto(saved.getCourseId()), context);

    // then
    assertThat(result).isEqualTo(1);
    assertThat(events)
        .containsExactly(new CourseDeletedEvent(context, null, saved.getCourseId(), true, true));
  }
}
