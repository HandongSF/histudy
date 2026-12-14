package edu.handong.csee.histudy.controller.form;

/** Google Identity Services가 발급한 ID 토큰(credential)을 담는다. */
public record LoginForm(String credential) {}
