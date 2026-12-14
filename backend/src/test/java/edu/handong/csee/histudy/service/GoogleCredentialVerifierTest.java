package edu.handong.csee.histudy.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.handong.csee.histudy.exception.InvalidCredentialException;
import edu.handong.csee.histudy.exception.MissingTokenException;
import edu.handong.csee.histudy.service.GoogleCredentialVerifier.GoogleIdentity;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class GoogleCredentialVerifierTest {

  private static final String CLIENT_ID = "client-id.apps.googleusercontent.com";

  @Test
  void 형식이_잘못된_토큰은_거부한다() {
    // Given
    GoogleCredentialVerifier verifier = new GoogleCredentialVerifier(CLIENT_ID, false);

    // When & Then
    assertThatThrownBy(() -> verifier.verify("not-a-jwt"))
        .isInstanceOf(InvalidCredentialException.class);
    assertThatThrownBy(() -> verifier.verify("e30.e30.c2ln"))
        .isInstanceOf(InvalidCredentialException.class);
  }

  @Test
  void 발급시각이_없는_토큰은_거부한다() {
    // Given
    GoogleCredentialVerifier verifier = new GoogleCredentialVerifier(CLIENT_ID, false);
    Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
    String payload =
        "{\"iss\":\"https://accounts.google.com\",\"aud\":\""
            + CLIENT_ID
            + "\",\"sub\":\"1\",\"exp\":4102444800}";
    String token =
        b64.encodeToString("{\"alg\":\"RS256\",\"kid\":\"x\"}".getBytes(StandardCharsets.UTF_8))
            + "."
            + b64.encodeToString(payload.getBytes(StandardCharsets.UTF_8))
            + ".c2ln";

    // When & Then
    assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(InvalidCredentialException.class);
  }

  @Test
  void 토큰이_없으면_거부한다() {
    // Given
    GoogleCredentialVerifier verifier = new GoogleCredentialVerifier(CLIENT_ID, false);

    // When & Then
    assertThatThrownBy(() -> verifier.verify(null)).isInstanceOf(MissingTokenException.class);
    assertThatThrownBy(() -> verifier.verify(" ")).isInstanceOf(MissingTokenException.class);
  }

  @Test
  void 개발용_로그인은_설정을_켜지_않으면_거부한다() {
    // Given
    GoogleCredentialVerifier verifier = new GoogleCredentialVerifier(CLIENT_ID, false);

    // When & Then
    assertThatThrownBy(() -> verifier.verify("dev:test1"))
        .isInstanceOf(InvalidCredentialException.class);
  }

  @Test
  void 클라이언트_ID가_없으면_모든_토큰을_거부한다() {
    // Given
    GoogleCredentialVerifier verifier = new GoogleCredentialVerifier("", false);

    // When & Then
    assertThatThrownBy(() -> verifier.verify("e30.e30.c2ln"))
        .isInstanceOf(InvalidCredentialException.class);
  }

  @Test
  void 개발용_로그인을_켜면_sub만으로_식별한다() {
    // Given
    GoogleCredentialVerifier verifier = new GoogleCredentialVerifier("", true);

    // When
    GoogleIdentity identity = verifier.verify("dev:test1");

    // Then
    assertThat(identity.sub()).isEqualTo("test1");
    assertThat(identity.isSchoolAccount()).isTrue();
  }

  @Test
  void 학교_도메인이면서_이메일이_확인된_계정만_학교_계정이다() {
    // Given
    GoogleIdentity handongEdu = new GoogleIdentity("s", "a@handong.edu", "handong.edu", true);
    GoogleIdentity handongAcKr = new GoogleIdentity("s", "a@handong.ac.kr", "handong.ac.kr", true);
    GoogleIdentity gmail = new GoogleIdentity("s", "a@gmail.com", null, true);
    GoogleIdentity unverified = new GoogleIdentity("s", "a@handong.edu", "handong.edu", false);

    // When & Then
    assertThat(handongEdu.isSchoolAccount()).isTrue();
    assertThat(handongAcKr.isSchoolAccount()).isTrue();
    assertThat(gmail.isSchoolAccount()).isFalse();
    assertThat(unverified.isSchoolAccount()).isFalse();
  }
}
