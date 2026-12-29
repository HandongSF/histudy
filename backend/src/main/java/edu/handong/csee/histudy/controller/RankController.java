package edu.handong.csee.histudy.controller;

import edu.handong.csee.histudy.domain.Role;
import edu.handong.csee.histudy.dto.TeamRankDto;
import edu.handong.csee.histudy.exception.ForbiddenException;
import edu.handong.csee.histudy.service.TeamService;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/ranks")
public class RankController {

  private final TeamService teamService;

  @GetMapping
  public TeamRankDto getRanks(@RequestAttribute Claims claims) {
    if (!Role.isAuthorized(claims, Role.USER, Role.MEMBER, Role.ADMIN)) {
      throw new ForbiddenException();
    }
    return teamService.getAllTeams();
  }
}
