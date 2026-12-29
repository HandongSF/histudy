package edu.handong.csee.histudy.controller;

import edu.handong.csee.histudy.domain.Role;
import edu.handong.csee.histudy.exception.ForbiddenException;
import edu.handong.csee.histudy.service.ImageService;
import io.jsonwebtoken.Claims;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/images/reports")
public class ReportImageController {

  private final ImageService imageService;

  @GetMapping("/{filename}")
  public ResponseEntity<Resource> getReportImage(
      @PathVariable String filename, @RequestAttribute Claims claims) {
    if (!Role.isAuthorized(claims, Role.USER, Role.MEMBER, Role.ADMIN)) {
      throw new ForbiddenException();
    }

    return imageService
        .loadReportImage(filename)
        .map(
            img ->
                ResponseEntity.ok()
                    .contentType(img.mediaType())
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                    .header("X-Content-Type-Options", "nosniff")
                    .body(img.resource()))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }
}
