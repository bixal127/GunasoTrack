package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.attachment.AttachmentService;
import com.gunasotrack.complaint.attachment.AttachmentService.Download;
import com.gunasotrack.security.AppUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * Serves photos after a permission check. Open to everyone at URL level because the tracking page shows "after"
 * photos of resolved complaints; {@link AttachmentService#download} decides per photo.
 */
@Tag(name = "Attachments", description = "Complaint photos, checked per photo")
@RestController
public class AttachmentApiController {

    private final AttachmentService attachments;

    public AttachmentApiController(AttachmentService attachments) {
        this.attachments = attachments;
    }

    @Operation(summary = "Download a photo (public \"after\" photos of resolved complaints; others need access to the complaint)")
    @GetMapping("/api/v1/attachments/{id}")
    public ResponseEntity<Resource> download(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        Download file = attachments.download(id, user);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                // Browsers must not guess another type (for example HTML) from the bytes.
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(file.resource());
    }
}
