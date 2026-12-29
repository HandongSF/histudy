package edu.handong.csee.histudy.service;

import static edu.handong.csee.histudy.util.ImageDirectories.REPORTS;
import static org.springframework.util.ResourceUtils.isUrl;

import edu.handong.csee.histudy.domain.AcademicTerm;
import edu.handong.csee.histudy.domain.ReportImage;
import edu.handong.csee.histudy.domain.StudyGroup;
import edu.handong.csee.histudy.domain.StudyReport;
import edu.handong.csee.histudy.domain.User;
import edu.handong.csee.histudy.exception.*;
import edu.handong.csee.histudy.repository.*;
import edu.handong.csee.histudy.util.ImagePathMapper;
import edu.handong.csee.histudy.util.Utils;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.commons.io.IOUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
@RequiredArgsConstructor
public class ImageService {

  @Value("${custom.resource.location}")
  private String imageBaseLocation;

  private final AcademicTermRepository academicTermRepository;
  private final UserRepository userRepository;
  private final StudyReportRepository studyReportRepository;
  private final StudyApplicantRepository studyApplicantRepository;

  private final ImagePathMapper imagePathMapper;
  private final StudyGroupRepository studyGroupRepository;

  public record ReportImageResource(Resource resource, MediaType mediaType) {}

  @Transactional(readOnly = true)
  public Optional<ReportImageResource> loadReportImage(String filename) {
    if (!isSafeSingleFilename(filename)) {
      return Optional.empty();
    }

    Optional<MediaType> mediaTypeOr = resolveImageMediaType(filename);
    if (mediaTypeOr.isEmpty()) {
      return Optional.empty();
    }

    Path basePath;
    try {
      basePath = Path.of(imageBaseLocation).toRealPath();
    } catch (IOException e) {
      return Optional.empty();
    }

    Path reportsDir = basePath.resolve(REPORTS).normalize();
    Optional<Path> reportFile = resolveContainedRegularFile(reportsDir, filename);
    if (reportFile.isPresent()) {
      return Optional.of(
          new ReportImageResource(new FileSystemResource(reportFile.get()), mediaTypeOr.get()));
    }

    Optional<Path> legacyFile = resolveContainedRegularFile(basePath, filename);
    if (legacyFile.isPresent()) {
      return Optional.of(
          new ReportImageResource(new FileSystemResource(legacyFile.get()), mediaTypeOr.get()));
    }

    return Optional.empty();
  }

  public String getImagePaths(
      String email, MultipartFile imageAsFormData, Optional<Long> reportIdOr) {
    AcademicTerm currentTerm =
        academicTermRepository.findCurrentSemester().orElseThrow(NoCurrentTermFoundException::new);
    User user = userRepository.findUserByEmail(email).orElseThrow(UserNotFoundException::new);
    StudyGroup studyGroup =
        studyGroupRepository
            .findByUserAndTerm(user, currentTerm)
            .orElseThrow(StudyGroupNotFoundException::new);

    if (reportIdOr.isPresent()) {
      Long id = reportIdOr.get();
      StudyReport report =
          studyReportRepository.findById(id).orElseThrow(ReportNotFoundException::new);
      if (!Objects.equals(report.getStudyGroup().getStudyGroupId(), studyGroup.getStudyGroupId())) {
        throw new ReportNotFoundException();
      }
      Optional<String> sameResource = getSameContent(imageAsFormData, report);

      if (sameResource.isPresent()) {
        return imagePathMapper.getFullPath(sameResource.get());
      }
    }
    int year = currentTerm.getAcademicYear();
    int semester = currentTerm.getSemester().getNumber();
    String formattedDateTime = Utils.getCurrentFormattedDateTime("yyyyMMdd_HHmmss");

    String originalName = Objects.requireNonNullElse(imageAsFormData.getOriginalFilename(), ".jpg");
    String extension = originalName.substring(originalName.lastIndexOf("."));

    // yyyy-{1|2|3|4}-group{%02d}-report_{yyyyMMdd}_{HHmmss}.{extension}
    // e.g. 2023-2-group07-report_20230923_123456.jpg
    String pathname =
        String.format(
            REPORTS + "%d-%d-group%02d-report_%s%s",
            year,
            semester,
            studyGroup.getTag(),
            formattedDateTime,
            extension);
    String savedImagePath = saveImage(imageAsFormData, pathname);

    return imagePathMapper.getFullPath(savedImagePath);
  }

  private String saveImage(MultipartFile image, String pathname) {
    try {
      File file = new File(imageBaseLocation + pathname);
      File dir = file.getParentFile();

      if (!dir.exists()) {
        dir.mkdirs();
      }
      image.transferTo(file);
      return pathname;
    } catch (IOException e) {
      throw new FileTransferException();
    }
  }

  private Optional<String> getSameContent(MultipartFile src, StudyReport report) {
    List<String> targetPaths = report.getImages().stream().map(ReportImage::getPath).toList();

    return targetPaths.stream()
        .filter(
            path -> {
              try {
                if (isUrl(path)) {
                  return contentMatches(src, new URL(path));
                }
                return resolveLocalReportFile(path)
                    .map(resolved -> contentMatches(src, resolved))
                    .orElse(false);
              } catch (MalformedURLException e) {
                throw new RuntimeException(e);
              }
            })
        .findAny();
  }

  private Optional<Path> resolveLocalReportFile(String storedPath) {
    if (storedPath == null || storedPath.isBlank()) {
      return Optional.empty();
    }

    Path basePath;
    try {
      basePath = Path.of(imageBaseLocation).toRealPath();
    } catch (IOException e) {
      return Optional.empty();
    }

    Path directCandidate = basePath.resolve(storedPath).normalize();
    if (directCandidate.startsWith(basePath)
        && Files.isRegularFile(directCandidate, LinkOption.NOFOLLOW_LINKS)) {
      try {
        Path realDirect = directCandidate.toRealPath();
        if (realDirect.startsWith(basePath)) {
          return Optional.of(realDirect);
        }
      } catch (IOException e) {
        return Optional.empty();
      }
    }

    if (storedPath.startsWith(REPORTS)) {
      String filename = storedPath.substring(REPORTS.length());
      if (isSafeSingleFilename(filename)) {
        return resolveContainedRegularFile(basePath, filename);
      }
    }

    return Optional.empty();
  }

  private Optional<Path> resolveContainedRegularFile(Path directory, String filename) {
    try {
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
        return Optional.empty();
      }
      Path realDir = directory.toRealPath();
      Path candidate = realDir.resolve(filename).normalize();
      if (!Objects.equals(candidate.getParent(), realDir)
          || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
        return Optional.empty();
      }
      Path realCandidate = candidate.toRealPath();
      return Objects.equals(realCandidate.getParent(), realDir)
          ? Optional.of(realCandidate)
          : Optional.empty();
    } catch (IOException e) {
      return Optional.empty();
    }
  }

  private boolean isSafeSingleFilename(String filename) {
    return filename != null
        && !filename.isBlank()
        && !filename.contains("/")
        && !filename.contains("\\")
        && !filename.contains("..")
        && filename.indexOf('\0') < 0;
  }

  private Optional<MediaType> resolveImageMediaType(String filename) {
    if (filename.toLowerCase(Locale.ROOT).endsWith(".webp")) {
      return Optional.of(MediaType.parseMediaType("image/webp"));
    }
    return MediaTypeFactory.getMediaType(filename)
        .filter(mediaType -> "image".equals(mediaType.getType()));
  }

  private boolean contentMatches(MultipartFile src, Path targetPath) {
    try {
      byte[] targetContent = Files.readAllBytes(targetPath);
      return contentMatches(src.getBytes(), targetContent);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  private boolean contentMatches(MultipartFile src, URL targetPath) {
    try (InputStream in = targetPath.openStream()) {
      byte[] targetContent = IOUtils.toByteArray(in);
      return contentMatches(src.getBytes(), targetContent);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  private boolean contentMatches(byte[] sourceContent, byte[] targetContent) {
    return Arrays.equals(sourceContent, targetContent);
  }
}
