package com.example.auth_service.mail;

public interface EmailSender {
    void sendVerificationCode(String to, String code);
}
