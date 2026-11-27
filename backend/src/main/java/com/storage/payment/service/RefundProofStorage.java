package com.storage.payment.service;

import com.storage.media.LocalImageStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;

/**
 * Isolates refund bank-transfer receipt files in a dedicated subdirectory so
 * {@code WarehouseMediaService.cleanOrphans()} never deletes them and public
 * {@code /media/{id}} never exposes sensitive customer payout receipts.
 */
@Component
public class RefundProofStorage {

    private final LocalImageStorage storage;

    public RefundProofStorage(@Value("${app.media.storage-dir:./uploads}") String directory) {
        Path proofDir = Path.of(directory).toAbsolutePath().normalize().resolve("refund-proofs");
        this.storage = new LocalImageStorage(proofDir.toString());
    }

    public LocalImageStorage.Validated validate(MultipartFile file) {
        return storage.validate(file);
    }

    public String write(LocalImageStorage.Validated validated) {
        return storage.write(validated);
    }

    public Path path(String key) {
        return storage.path(key);
    }

    public void delete(String key) {
        storage.delete(key);
    }
}
