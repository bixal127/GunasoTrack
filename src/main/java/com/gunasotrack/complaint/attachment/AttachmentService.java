package com.gunasotrack.complaint.attachment;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.common.error.PayloadTooLargeException;
import com.gunasotrack.common.error.UnsupportedFileTypeException;
import com.gunasotrack.common.tx.AfterCommit;
import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.User;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Checks, stores and serves complaint photos. */
@Service
public class AttachmentService {

    public static final int MAX_FILES = 5;
    public static final long MAX_BYTES = 5L * 1024 * 1024;

    private final AttachmentRepository attachments;
    private final FileStorage storage;
    private final ComplaintAccessPolicy access;

    public AttachmentService(AttachmentRepository attachments, FileStorage storage, ComplaintAccessPolicy access) {
        this.attachments = attachments;
        this.storage = storage;
        this.access = access;
    }

    /**
     * Checks every file before anything is saved: at most 5, none empty, at most 5 MB each, and really a JPEG, PNG
     * or WebP image (judged by its content).
     */
    public List<Photo> check(List<MultipartFile> files) {
        List<MultipartFile> present = files == null ? List.of()
                : files.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (present.size() > MAX_FILES) {
            throw new BusinessException("You can attach at most " + MAX_FILES + " photos.");
        }
        List<Photo> photos = new ArrayList<>();
        for (MultipartFile file : present) {
            String name = displayName(file.getOriginalFilename());
            if (file.getSize() > MAX_BYTES) {
                throw new PayloadTooLargeException(name + " is larger than 5 MB.");
            }
            byte[] bytes = readAll(file);
            ImageType type = ImageType.detect(bytes).orElseThrow(() ->
                    new UnsupportedFileTypeException(name + " is not a JPEG, PNG or WebP image."));
            photos.add(new Photo(name, type, bytes));
        }
        return photos;
    }

    /** Saves checked photos for a complaint. If the transaction is rolled back, the files are removed again. */
    @Transactional
    public void store(Complaint complaint, User uploader, List<Photo> photos, AttachmentKind kind, Instant now) {
        for (Photo photo : photos) {
            String storedName = storage.save(photo.bytes(), photo.type().extension());
            AfterCommit.onRollback(() -> storage.delete(storedName));
            attachments.save(new Attachment(complaint, uploader, photo.name(), storedName, photo.type(),
                    photo.bytes().length, kind, now));
        }
    }

    /**
     * A photo for download. Allowed for anyone who may see the complaint; the public (no sign-in) may only see
     * "after" photos of a resolved or closed complaint, as shown on the tracking page. Otherwise: not found (D1).
     */
    @Transactional(readOnly = true)
    public Download download(Long id, AppUserDetails user) {
        Attachment attachment = attachments.findWithComplaint(id)
                .filter(a -> isPublic(a) || access.canView(user, a.getComplaint()))
                .orElseThrow(() -> new NotFoundException("Photo not found."));
        return new Download(storage.load(attachment.getStoredName()), attachment.getContentType(),
                attachment.getOriginalName());
    }

    public static boolean isPublic(Attachment attachment) {
        ComplaintStatus status = attachment.getComplaint().getStatus();
        return attachment.getKind() == AttachmentKind.AFTER
                && (status == ComplaintStatus.RESOLVED || status == ComplaintStatus.CLOSED);
    }

    /** The uploader's file name, only for display: no folders, at most 255 characters. */
    private static String displayName(String original) {
        if (original == null || original.isBlank()) {
            return "photo";
        }
        String name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static byte[] readAll(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read an uploaded file", e);
        }
    }

    public record Photo(String name, ImageType type, byte[] bytes) {
    }

    public record Download(Resource resource, String contentType, String fileName) {
    }
}
