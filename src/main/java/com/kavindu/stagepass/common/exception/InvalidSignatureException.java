package com.kavindu.stagepass.common.exception;

public class InvalidSignatureException extends RuntimeException{
    public InvalidSignatureException(String message){
        super(message);
    }
}
