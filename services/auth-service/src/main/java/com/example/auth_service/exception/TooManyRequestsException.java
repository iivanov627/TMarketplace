package com.example.auth_service.exception;

public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException() {
        super("Code was sent recently, try again later");
    }
}
