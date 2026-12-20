package com.gunasotrack.complaint.attachment;

import org.springframework.core.io.Resource;

/**
 * Where uploaded files live. Callers only ever handle the stored name, so the disk implementation can be swapped
 * for another (for example a database table, if the host's disk is temporary) without touching them.
 */
public interface FileStorage {

    /** Saves the bytes under a new random name and returns that name. */
    String save(byte[] content, String extension);

    Resource load(String storedName);

    void delete(String storedName);
}
