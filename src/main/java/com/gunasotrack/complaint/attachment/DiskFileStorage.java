package com.gunasotrack.complaint.attachment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Stores uploads in {@code app.storage-dir} (env STORAGE_DIR), outside the web app's static folder, so they can
 * only be fetched through the permission-checked attachment endpoint. Names are random UUIDs: the uploader's file
 * name is never used as a path.
 */
@Component
public class DiskFileStorage implements FileStorage {

    private static final Logger log = LoggerFactory.getLogger(DiskFileStorage.class);
    /** What {@link #save} produces: a UUID and one of our extensions. Anything else is refused. */
    private static final Pattern STORED_NAME = Pattern.compile("[0-9a-f-]{36}\\.(jpg|png|webp)");

    private final Path root;

    public DiskFileStorage(@Value("${app.storage-dir}") String storageDir) throws IOException {
        this.root = Path.of(storageDir).toAbsolutePath().normalize();
        Files.createDirectories(root);
        log.info("Uploads are stored in {}", root);
    }

    @Override
    public String save(byte[] content, String extension) {
        String name = UUID.randomUUID() + extension;
        try {
            Files.write(pathOf(name), content, StandardOpenOption.CREATE_NEW);
            return name;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store an uploaded file", e);
        }
    }

    @Override
    public Resource load(String storedName) {
        return new PathResource(pathOf(storedName));
    }

    @Override
    public void delete(String storedName) {
        try {
            Files.deleteIfExists(pathOf(storedName));
        } catch (IOException e) {
            log.warn("Could not delete stored file {}", storedName, e);
        }
    }

    private Path pathOf(String storedName) {
        if (!STORED_NAME.matcher(storedName).matches()) {
            throw new IllegalArgumentException("Not a stored file name: " + storedName);
        }
        return root.resolve(storedName);
    }
}
