package edu.handong.csee.histudy.service;

import edu.handong.csee.histudy.domain.*;
import edu.handong.csee.histudy.dto.ApplyFormDto;
import edu.handong.csee.histudy.dto.UserDto;
import edu.handong.csee.histudy.exception.*;
import edu.handong.csee.histudy.observability.audit.AuditContext;
import edu.handong.csee.histudy.observability.audit.EmptyGroupsCleanedEvent;
import edu.handong.csee.histudy.observability.audit.GroupMemberChangedEvent;
import edu.handong.csee.histudy.observability.audit.StudyApplicationAuditEvent;
import edu.handong.csee.histudy.repository.*;
import edu.handong.csee.histudy.repository.StudyApplicantRepository;
import edu.handong.csee.histudy.service.command.LegacyStudyApplicationCommand;
import edu.handong.csee.histudy.service.command.SignUpCommand;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class UserService {

  private final UserRepository userRepository;
  private final CourseRepository courseRepository;
  private final StudyGroupRepository studyGroupRepository;
  private final AcademicTermRepository academicTermRepository;
  private final StudyApplicantRepository studyApplicantRepository;
  private final StudyReportRepository studyReportRepository;
  private final ApplicationEventPublisher eventPublisher;

  public List<User> search(Optional<String> keyword) {
    if (keyword.isEmpty() || keyword.get().isBlank()) {
      return userRepository.findAll(Sort.by(Sort.Direction.ASC, "sid"));
    }
    return userRepository.findUserByNameOrSidOrEmail(keyword.get());
  }

  // Legacy v1 application API keeps its deprecated response shape.
  @SuppressWarnings("deprecation")
  public ApplyFormDto apply(
      LegacyStudyApplicationCommand command, String email, AuditContext context) {
    Objects.requireNonNull(context, "context must not be null");
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    User user = userRepository.findUserByEmail(email).orElseThrow(UserNotFoundException::new);

    Optional<StudyApplicant> previous = removeFormHistoryIfExists(user, currentTerm);

    List<User> partners =
        command.friendStudentIds().stream()
            .map(sid -> userRepository.findUserBySid(sid).orElseThrow(UserNotFoundException::new))
            .toList();

    List<Course> courses =
        command.courseIds().stream()
            .map(id -> courseRepository.findById(id).orElseThrow(CourseNotFoundException::new))
            .toList();

    StudyApplicant applicant = StudyApplicant.of(currentTerm, user, partners, courses);

    partners.forEach(
        partner ->
            studyApplicantRepository
                .findByUserAndTerm(partner, currentTerm)
                .ifPresent(
                    partnerApplication -> {
                      partnerApplication.changeStatusIfReceivedBy(
                          user, StudyPartnerRequest::accept);

                      applicant.changeStatusIfReceivedBy(partner, StudyPartnerRequest::accept);
                    }));
    StudyApplicant saved = studyApplicantRepository.save(applicant);
    publishSubmission(context, saved, previous);
    return new ApplyFormDto(saved);
  }

  public StudyApplicant apply(
      List<Long> friendsIds, List<Long> courseIds, String email, AuditContext context) {
    Objects.requireNonNull(context, "context must not be null");
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    User user = userRepository.findUserByEmail(email).orElseThrow(UserNotFoundException::new);

    Optional<StudyApplicant> previous = removeFormHistoryIfExists(user, currentTerm);

    List<User> partners =
        friendsIds.stream()
            .map(id -> userRepository.findById(id).orElseThrow(UserNotFoundException::new))
            .toList();

    List<Course> courses =
        courseIds.stream()
            .map(id -> courseRepository.findById(id).orElseThrow(CourseNotFoundException::new))
            .toList();

    StudyApplicant applicant = StudyApplicant.of(currentTerm, user, partners, courses);

    partners.forEach(
        partner ->
            studyApplicantRepository
                .findByUserAndTerm(partner, currentTerm)
                .ifPresent(
                    partnerApplication -> {
                      partnerApplication.changeStatusIfReceivedBy(
                          user, StudyPartnerRequest::accept);

                      applicant.changeStatusIfReceivedBy(partner, StudyPartnerRequest::accept);
                    }));
    StudyApplicant saved = studyApplicantRepository.save(applicant);
    publishSubmission(context, saved, previous);
    return saved;
  }

  private Optional<StudyApplicant> removeFormHistoryIfExists(User user, AcademicTerm currentTerm) {
    Optional<StudyApplicant> previous =
        studyApplicantRepository.findByUserAndTerm(user, currentTerm);
    previous.ifPresent(
        applicant -> {
          if (applicant.hasStudyGroup()) {
            throw new IllegalStateException("그룹이 이미 배정된 신청서는 삭제할 수 없습니다.");
          }
          List<User> receivers = applicant.getRequestedUsers();

          for (User receiver : receivers) {
            studyApplicantRepository
                .findByUserAndTerm(receiver, currentTerm)
                .ifPresent(
                    partnerApplication ->
                        partnerApplication.changeStatusIfReceivedBy(
                            user, StudyPartnerRequest::unfriend));
          }
          studyApplicantRepository.delete(applicant);
        });
    return previous;
  }

  private void publishSubmission(
      AuditContext context, StudyApplicant applicant, Optional<StudyApplicant> previous) {
    eventPublisher.publishEvent(
        new StudyApplicationAuditEvent(
            context,
            StudyApplicationAuditEvent.Action.SUBMITTED,
            applicant.getAcademicTerm().getAcademicTermId(),
            applicant.getUser().getUserId(),
            applicant.getStudyApplicantId(),
            previous.map(StudyApplicant::getStudyApplicantId).orElse(null),
            applicant.getPartnerRequests().size(),
            applicant.getPreferredCourses().size()));
  }

  public void signUp(SignUpCommand command) {
    userRepository
        .findUserBySub(command.sub())
        .ifPresentOrElse(
            __ -> {
              throw new UserAlreadyExistsException();
            },
            () ->
                userRepository.save(
                    User.builder()
                        .sid(command.sid())
                        .email(command.email())
                        .name(command.name())
                        .sub(command.sub())
                        .role(Role.USER)
                        .build()));
  }

  public User getUser(Optional<String> subOr) {
    String sub = subOr.orElseThrow(MissingSubException::new);
    return userRepository.findUserBySub(sub).orElseThrow(UserNotFoundException::new);
  }

  public List<UserDto.UserInfo> getAppliedUsers() {
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    List<StudyApplicant> allForms = studyApplicantRepository.findAllByTerm(currentTerm);
    return getInfoFromUser(allForms);
  }

  public List<UserDto.UserInfo> getInfoFromUser(List<StudyApplicant> forms) {
    return forms.stream().map(form -> new UserDto.UserInfo(form.getUser(), form)).toList();
  }

  public Optional<StudyApplicant> getUserInfo(String email) {
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    User user = userRepository.findUserByEmail(email).orElseThrow(UserNotFoundException::new);
    return studyApplicantRepository.findByUserAndTerm(user, currentTerm);
  }

  public UserDto.UserMe getUserMe(Optional<String> emailOr) {
    String email = emailOr.orElseThrow(MissingEmailException::new);
    User user = userRepository.findUserByEmail(email).orElseThrow(UserNotFoundException::new);
    return new UserDto.UserMe(user);
  }

  public List<UserDto.UserInfo> getUnmatchedUsers() {
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);

    List<User> allUsers = userRepository.findAll(Sort.by(Sort.Direction.ASC, "sid"));
    List<User> assignedApplicantForms =
        studyApplicantRepository.findAssignedApplicants(currentTerm).stream()
            .map(StudyApplicant::getUser)
            .toList();

    return allUsers.stream()
        .filter(user -> !assignedApplicantForms.contains(user))
        .map(
            user -> {
              Optional<StudyApplicant> formOr =
                  studyApplicantRepository.findByUserAndTerm(user, currentTerm);

              return formOr
                  .map(form -> new UserDto.UserInfo(user, form))
                  .orElse(new UserDto.UserInfo(user));
            })
        .toList();
  }

  public void deleteUserForm(String sid, AuditContext context) {
    Objects.requireNonNull(context, "context must not be null");
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    User user = userRepository.findUserBySid(sid).orElseThrow(UserNotFoundException::new);
    Optional<StudyApplicant> removed = removeFormHistoryIfExists(user, currentTerm);
    eventPublisher.publishEvent(
        new StudyApplicationAuditEvent(
            context,
            StudyApplicationAuditEvent.Action.DELETED,
            currentTerm.getAcademicTermId(),
            user.getUserId(),
            removed.map(StudyApplicant::getStudyApplicantId).orElse(null),
            null,
            removed.map(applicant -> applicant.getPartnerRequests().size()).orElse(0),
            removed.map(applicant -> applicant.getPreferredCourses().size()).orElse(0)));
  }

  public void editUser(UserDto.UserEdit form, AuditContext context) {
    Objects.requireNonNull(context, "audit context must not be null");
    User user = userRepository.findById(form.getId()).orElseThrow(UserNotFoundException::new);
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    Optional<StudyApplicant> applicantOr =
        studyApplicantRepository.findByUserAndTerm(user, currentTerm);

    Long previousGroupId =
        applicantOr
            .map(StudyApplicant::getStudyGroup)
            .map(StudyGroup::getStudyGroupId)
            .orElse(null);
    user.edit(form.getSid(), form.getName());

    Optional.ofNullable(form.getTeam())
        .ifPresentOrElse(
            tag -> {
              StudyApplicant applicant = applicantOr.orElseThrow(NoStudyApplicationFound::new);
              studyGroupRepository
                  .findByTagAndAcademicTerm(tag, currentTerm)
                  .ifPresentOrElse(
                      existingGroup -> existingGroup.addMember(applicant),
                      () -> {
                        StudyGroup newGroup = StudyGroup.of(tag, currentTerm, List.of(applicant));
                        studyGroupRepository.save(newGroup);
                      });
            },
            () -> applicantOr.ifPresent(StudyApplicant::leaveStudyGroup));

    Long newGroupId =
        applicantOr
            .map(StudyApplicant::getStudyGroup)
            .map(StudyGroup::getStudyGroupId)
            .orElse(null);
    boolean groupChanged = !Objects.equals(previousGroupId, newGroupId);
    int deletedCount = 0;
    int preservedCount = 0;
    for (StudyGroup group : studyGroupRepository.findAllEmptyByAcademicTerm(currentTerm)) {
      if (!studyReportRepository.existsByStudyGroup(group)) {
        studyGroupRepository.deleteById(group.getStudyGroupId());
        deletedCount++;
      } else {
        preservedCount++;
      }
    }
    if (groupChanged) {
      eventPublisher.publishEvent(
          new GroupMemberChangedEvent(
              context,
              currentTerm.getAcademicTermId(),
              user.getUserId(),
              previousGroupId,
              newGroupId));
    }
    if (deletedCount > 0 || (groupChanged && preservedCount > 0)) {
      eventPublisher.publishEvent(
          new EmptyGroupsCleanedEvent(
              context, currentTerm.getAcademicTermId(), deletedCount, preservedCount));
    }
  }

  public List<UserDto.UserInfo> getAppliedWithoutGroup() {
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    List<StudyApplicant> unassignedApplicants =
        studyApplicantRepository.findUnassignedApplicants(currentTerm);
    return getInfoFromUser(unassignedApplicants);
  }
}
