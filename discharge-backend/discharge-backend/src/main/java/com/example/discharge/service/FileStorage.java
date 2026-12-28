package com.example.discharge.service;

import java.io.File;

/** Stores an uploaded source document and returns a URI/path that identifies it. */
public interface FileStorage {
    String upload(File file);
}
