package com.kavindu.stagepass.common.exception;

/** 401: wrong email/password, or an invalid/expired/reused refresh token. One vague message on purpose. */
public class AuthenticationFailedException extends RuntimeException {
    public AuthenticationFailedException(String message) {
        super(message);
    }
}
