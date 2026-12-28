package com.example.discharge.service;

import java.io.File;

/** Stores an uploaded source document and returns a URI/path that identifies it. */
public interface FileStorage {
    String upload(File file);

    /** Read back a previously stored object. Not every backend supports it. */
    default byte[] read(String uri) {
        throw new UnsupportedOperationException("This storage backend cannot read documents back.");
    }
}