package com.resq;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PrivateMediaStorageService {
    private static final Set<String> ALLOWED_TYPES = Set.of(
        "image/jpeg", "image/png", "image/webp",
        "video/mp4", "video/webm", "video/quicktime",
        "video/3gpp", "video/3gpp2"
    );

    private final Path root;

    public PrivateMediaStorageService(
            @Value("${resq.private-upload-dir:private-uploads}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();

        try {
            Files.createDirectories(root);
        } catch (IOException error) {
            throw new IllegalStateException(
                "Cannot create private media directory", error
            );
        }
    }

    public Stored store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Evidence file is empty"
            );
        }

        String mime = file.getContentType() == null
            ? ""
            : file.getContentType().toLowerCase();

        if (!ALLOWED_TYPES.contains(mime)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Unsupported photo/video format"
            );
        }

        long maxBytes = mime.startsWith("image/")
            ? 5L * 1024 * 1024
            : 25L * 1024 * 1024;

        if (file.getSize() > maxBytes) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Evidence exceeds the allowed size"
            );
        }

        try {
            byte[] bytes = file.getBytes();
            String sha256 = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes)
            );

            String extension = switch (mime) {
                case "image/png" -> ".png";
                case "image/webp" -> ".webp";
                case "image/jpeg" -> ".jpg";
                case "video/mp4" -> ".mp4";
                case "video/webm" -> ".webm";
                case "video/quicktime" -> ".mov";
                case "video/3gpp" -> ".3gp";
                default -> ".3g2";
            };

            String key = UUID.randomUUID() + extension;
            Files.write(root.resolve(key), bytes);

            return new Stored(key, mime, bytes.length, sha256, bytes);
        } catch (Exception error) {
            throw new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Could not store private evidence"
            );
        }
    }

    public byte[] read(String key) {
        Path file = root.resolve(key).normalize();

        if (!file.getParent().equals(root) || !Files.isRegularFile(file)) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Evidence not found"
            );
        }

        try {
            return Files.readAllBytes(file);
        } catch (IOException error) {
            throw new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR, "Could not read evidence"
            );
        }
    }

    public record Stored(
        String key, String mime, long bytes, String sha256, byte[] content
    ) {}
}