package com.erudit.file.application;

public class FileFailure extends RuntimeException {
    public enum Code { INVALID, TOO_LARGE, NOT_FOUND, FORBIDDEN, CONFLICT, UNAVAILABLE }
    private final Code code;
    public FileFailure(Code code, String message) { super(message); this.code = code; }
    public Code code() { return code; }
}
