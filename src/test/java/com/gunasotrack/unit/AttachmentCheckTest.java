package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.PayloadTooLargeException;
import com.gunasotrack.common.error.UnsupportedFileTypeException;
import com.gunasotrack.complaint.attachment.AttachmentService;
import com.gunasotrack.complaint.attachment.AttachmentService.Photo;
import com.gunasotrack.complaint.attachment.ImageType;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The checks on uploaded photos, before anything is stored. */
class AttachmentCheckTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};

    private final AttachmentService service = new AttachmentService(null, null, null);

    private static MultipartFile file(String name, String contentType, byte[] bytes) {
        return new MockMultipartFile("photos", name, contentType, bytes);
    }

    @Test
    void aRealImageIsAcceptedAndItsTypeComesFromItsContent() {
        // Named .jpg and sent as JPEG, but the bytes are a PNG: the content decides.
        List<Photo> photos = service.check(List.of(file("C:\\Users\\me\\pipe.jpg", "image/jpeg", PNG)));

        assertThat(photos).singleElement().satisfies(photo -> {
            assertThat(photo.type()).isEqualTo(ImageType.PNG);
            assertThat(photo.name()).isEqualTo("pipe.jpg");   // folders from the uploader's machine removed
        });
    }

    @Test
    void aFileThatOnlyPretendsToBeAnImageIsRefused() {
        MultipartFile fake = file("photo.jpg", "image/jpeg", "<html><script>alert(1)</script>".getBytes());

        assertThatThrownBy(() -> service.check(List.of(fake)))
                .isInstanceOf(UnsupportedFileTypeException.class).hasMessageContaining("photo.jpg");
    }

    @Test
    void atMostFivePhotos() {
        List<MultipartFile> six = Collections.nCopies(6, file("a.png", "image/png", PNG));

        assertThatThrownBy(() -> service.check(six)).isInstanceOf(BusinessException.class);
    }

    @Test
    void atMostFiveMegabytesEach() {
        byte[] big = new byte[(int) AttachmentService.MAX_BYTES + 1];
        System.arraycopy(PNG, 0, big, 0, PNG.length);

        assertThatThrownBy(() -> service.check(List.of(file("big.png", "image/png", big))))
                .isInstanceOf(PayloadTooLargeException.class);
    }

    @Test
    void noPhotosIsFine() {
        assertThat(service.check(null)).isEmpty();
        assertThat(service.check(List.of(file("empty.png", "image/png", new byte[0])))).isEmpty();
    }
}
