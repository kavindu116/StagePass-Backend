package com.kavindu.stagepass.common.exception;

/** 409: e.g. "an account with this email already exists". */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
