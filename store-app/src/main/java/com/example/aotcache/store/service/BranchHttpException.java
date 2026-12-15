package com.example.aotcache.store.service;

import com.example.aotcache.store.contract.ExecutionBranch;
import org.springframework.http.HttpStatus;

public class BranchHttpException extends RuntimeException {

    private final HttpStatus status;
    private final ExecutionBranch branch;

    public BranchHttpException(HttpStatus status, ExecutionBranch branch, String message) {
        super(message);
        this.status = status;
        this.branch = branch;
    }

    public HttpStatus status() {
        return status;
    }

    public ExecutionBranch branch() {
        return branch;
    }
}
