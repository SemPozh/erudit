package com.erudit.content.application;

public final class FileLinkFailure extends RuntimeException {
    private final int status;
    public FileLinkFailure(int status,String message) { super(message); this.status=status; }
    public int status() { return status; }
}
