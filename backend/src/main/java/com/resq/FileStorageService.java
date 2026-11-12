package com.resq;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FileStorageService {
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> VIDEO_TYPES = Set.of(
            "video/mp4", "video/webm", "video/quicktime", "video/3gpp", "video/3gpp2");
    private static final long MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final long MAX_VIDEO_BYTES = 25 * 1024 * 1024;
    private static final String REPORT_MEDIA_PREFIX = "/uploads/reports/";
    private static final Map<String, String> REPORT_MEDIA_TYPES = Map.of(
            ".jpg", "image/jpeg",
            ".png", "image/png",
            ".webp", "image/webp",
            ".mp4", "video/mp4",
            ".webm", "video/webm",
            ".mov", "video/quicktime",
            ".3gp", "video/3gpp",
            ".3g2", "video/3gpp2");

    private final Path root;

    public FileStorageService(@Value("${resq.upload.dir:uploads}") String uploadDir) {
        this.root = Path.of(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root.resolve("reports"));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create upload directory", e);
        }
    }

    public String storeReportMedia(MultipartFile file) {
        if (file == null || file.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Evidence file is empty");
        String type = file.getContentType();
        boolean image = type != null && IMAGE_TYPES.contains(type);
        boolean video = type != null && VIDEO_TYPES.contains(type);
        if (!image && !video)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a JPEG, PNG, or WebP photo, or MP4, WebM, MOV, or 3GPP video");
        long maxBytes = image ? MAX_IMAGE_BYTES : MAX_VIDEO_BYTES;
        if (file.getSize() > maxBytes)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, image
                    ? "Photo must be under 5 MB" : "Video must be under 25 MB");
        String ext = switch (type) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            case "image/jpeg" -> ".jpg";
            case "video/mp4" -> ".mp4";
            case "video/webm" -> ".webm";
            case "video/quicktime" -> ".mov";
            case "video/3gpp" -> ".3gp";
            case "video/3gpp2" -> ".3g2";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported evidence file type");
        };
        String name = UUID.randomUUID() + ext;
        Path dest = root.resolve("reports").resolve(name);
        try {
            Files.copy(file.getInputStream(), dest, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save evidence file");
        }
        return "/uploads/reports/" + name;
    }

    public StoredReportMedia readReportMedia(String storedPath) {
        if (storedPath == null || !storedPath.startsWith(REPORT_MEDIA_PREFIX)) {
            throw reportMediaNotFound();
        }

        String filename = storedPath.substring(REPORT_MEDIA_PREFIX.length());
        int extensionIndex = filename.lastIndexOf('.');
        if (!filename.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.[a-z0-9]+")
                || extensionIndex < 0) {
            throw reportMediaNotFound();
        }

        String mimeType = REPORT_MEDIA_TYPES.get(filename.substring(extensionIndex));
        if (mimeType == null) {
            throw reportMediaNotFound();
        }

        try {
            Path realRoot = root.toRealPath();
            Path realReports = root.resolve("reports").toRealPath();
            if (!realReports.startsWith(realRoot)) {
                throw reportMediaNotFound();
            }

            Path file = realReports.resolve(filename).normalize();
            if (!file.getParent().equals(realReports)) {
                throw reportMediaNotFound();
            }

            Path realFile = file.toRealPath();
            if (!realFile.getParent().equals(realReports)
                    || !Files.isRegularFile(realFile, LinkOption.NOFOLLOW_LINKS)) {
                throw reportMediaNotFound();
            }

            return new StoredReportMedia(Files.readAllBytes(realFile), mimeType);
        } catch (java.nio.file.NoSuchFileException error) {
            throw reportMediaNotFound();
        } catch (IOException error) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Could not read evidence file");
        }
    }

    private ResponseStatusException reportMediaNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found");
    }

    public record StoredReportMedia(byte[] content, String mimeType) {}
}
