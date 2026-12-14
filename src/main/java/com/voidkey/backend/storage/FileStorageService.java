package com.voidkey.backend.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    // Only formats we know how to handle safely. Anything else is rejected outright —
    // never trust a client-supplied extension or content-type for what to store on disk.
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".pdf", ".doc", ".docx"
    );
    private static final Set<String> IMAGE_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png");

    private final Path uploadRoot;
    private final long maxFileSizeBytes;

    public FileStorageService(@Value("${voidkey.storage.upload-dir}") String uploadDir,
                              @Value("${voidkey.storage.max-file-size-mb}") long maxFileSizeMb) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.maxFileSizeBytes = maxFileSizeMb * 1024 * 1024;
        try {
            Files.createDirectories(uploadRoot);
        } catch (IOException e) {
            throw new RuntimeException("Could not create upload directory: " + uploadRoot, e);
        }
    }

    public String store(Long formId, MultipartFile file, boolean stripImageMetadata) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("Cannot store an empty file");
        }
        if (file.getSize() > maxFileSizeBytes) {
            throw new IllegalArgumentException(
                    "File exceeds max size of " + (maxFileSizeBytes / (1024 * 1024)) + "MB");
        }

        String extension = extractExtension(file.getOriginalFilename());
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Unsupported file type: " + extension);
        }

        // Generated filename, never the client's original — this is what keeps a
        // filename like "harassment_report_from_priya.jpg" off disk entirely.
        String generatedName = UUID.randomUUID() + extension;

        Path formDir = uploadRoot.resolve(String.valueOf(formId));
        Path target = formDir.resolve(generatedName);

        try {
            Files.createDirectories(formDir);

            if (stripImageMetadata && IMAGE_EXTENSIONS.contains(extension)) {
                stripAndSave(file, target, extension);
            } else {
                file.transferTo(target);
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to store file", e);
        }

        return generatedName;
    }

    public Path resolve(Long formId, String fileKey) {
        // Reject any key containing path separators or ".." before resolving,
        // so a crafted key can never escape the per-form directory.
        if (fileKey.contains("/") || fileKey.contains("\\") || fileKey.contains("..")) {
            throw new IllegalArgumentException("Invalid file key");
        }
        Path formDir = uploadRoot.resolve(String.valueOf(formId)).normalize();
        Path target = formDir.resolve(fileKey).normalize();
        if (!target.startsWith(formDir) || !Files.exists(target)) {
            throw new IllegalArgumentException("File not found");
        }
        return target;
    }

    private void stripAndSave(MultipartFile file, Path target, String extension) throws IOException {
        // Re-encoding through BufferedImage drops EXIF/GPS metadata as a side effect —
        // this is what keeps a phone photo's embedded location out of an anonymous report.
        String formatName = extension.equals(".jpg") ? "jpeg" : extension.substring(1);
        try (InputStream in = file.getInputStream()) {
            BufferedImage image = ImageIO.read(in);
            if (image == null) {
                // Not a real, decodable image despite the extension — store as-is rather
                // than silently failing; the extension allowlist already limits the risk.
                file.transferTo(target);
                return;
            }
            ImageIO.write(image, formatName, target.toFile());
        }
    }

    private String extractExtension(String originalFilename) {
        if (originalFilename == null || !originalFilename.contains(".")) {
            return "";
        }
        return originalFilename.substring(originalFilename.lastIndexOf('.')).toLowerCase();
    }
}
