package edu.handong.csee.histudy.exception;

public class InvalidCredentialException extends RuntimeException {

  public InvalidCredentialException() {
    super("Google 인증 정보가 유효하지 않습니다.");
  }
}
