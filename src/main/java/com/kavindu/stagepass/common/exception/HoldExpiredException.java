package com.kavindu.stagepass.common.exception;

public class HoldExpiredException extends RuntimeException{
    public HoldExpiredException(){
        super("Your seat hold has expired. Please pick your seats again.");
    }
}
