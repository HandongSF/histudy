package edu.handong.csee.histudy.service;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import edu.handong.csee.histudy.exception.InvalidCredentialException;
import edu.handong.csee.histudy.exception.MissingTokenException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Google ID 토큰의 서명·발급자·대상·만료를 확인하고, 사용자 식별 정보를 토큰에서 꺼낸다. */
@Slf4j
@Component
public class GoogleCredentialVerifier {

  private static final Set<String> SCHOOL_DOMAINS = Set.of("handong.edu", "handong.ac.kr");
  private static final String DEV_PREFIX = "dev:";

  private final GoogleIdTokenVerifier verifier;
  private final boolean devLogin;

  public GoogleCredentialVerifier(
      @Value("${custom.google.client-id:}") String clientId,
      @Value("${custom.google.dev-login:false}") boolean devLogin) {
    this.devLogin = devLogin;
    // Without a client ID every credential is rejected, so a misconfigured server fails closed.
    this.verifier =
        clientId.isBlank()
            ? null
            : new GoogleIdTokenVerifier.Builder(
                    new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(List.of(clientId))
                .build();
    if (verifier == null) {
      log.error("custom.google.client-id is not set; Google login is rejected");
    }
    if (devLogin) {
      log.warn("custom.google.dev-login is enabled; never enable it on a public server");
    }
  }

  public GoogleIdentity verify(String credential) {
    if (credential == null || credential.isBlank()) {
      throw new MissingTokenException();
    }
    if (devLogin && credential.startsWith(DEV_PREFIX)) {
      String sub = credential.substring(DEV_PREFIX.length());
      return new GoogleIdentity(sub, sub + "@handong.ac.kr", "handong.ac.kr", true);
    }
    if (verifier == null) {
      throw new InvalidCredentialException();
    }

    GoogleIdToken token;
    try {
      token = GoogleIdToken.parse(verifier.getJsonFactory(), credential);
    } catch (IOException | IllegalArgumentException e) {
      throw new InvalidCredentialException();
    }
    try {
      if (!verifier.verify(token)) {
        throw new InvalidCredentialException();
      }
    } catch (GeneralSecurityException | RuntimeException e) {
      // The library throws NullPointerException for tokens missing claims such as iat.
      throw new InvalidCredentialException();
    } catch (IOException e) {
      throw new UncheckedIOException("Failed to fetch Google public keys", e);
    }

    GoogleIdToken.Payload payload = token.getPayload();
    return new GoogleIdentity(
        payload.getSubject(),
        payload.getEmail(),
        payload.getHostedDomain(),
        Boolean.TRUE.equals(payload.getEmailVerified()));
  }

  public record GoogleIdentity(
      String sub, String email, String hostedDomain, boolean emailVerified) {

    public boolean isSchoolAccount() {
      return emailVerified && hostedDomain != null && SCHOOL_DOMAINS.contains(hostedDomain);
    }
  }
}
