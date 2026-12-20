package com.finflow.identity.customer.application;

import com.finflow.identity.exception.ApiException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Stores KYC files on a local volume ({@code DOCUMENT_STORAGE_DIR}). Validates size, declared content
 * type and magic bytes, computes a SHA-256 checksum while streaming, and uses server-generated names
 * ({@code <userId>/<uuid>.<ext>}) so client filenames can never cause path traversal.
 * Simulated document vault: no encryption at rest or malware scanning.
 */
@Slf4j
@Component
public class DocumentStorage {

    private static final Map<String, String> EXTENSIONS = Map.of(
            "application/pdf", "pdf",
            "image/jpeg", "jpg",
            "image/png", "png"
    );

    private final Path root;
    private final long maxSizeBytes;
    private final List<String> allowedContentTypes;

    public DocumentStorage(
            @Value("${identity.documents.storage-dir}") String storageDir,
            @Value("${identity.documents.max-size-bytes:5242880}") long maxSizeBytes,
            @Value("${identity.documents.allowed-content-types:application/pdf,image/jpeg,image/png}") String allowedContentTypes
    ) {
        this.root = Path.of(storageDir).toAbsolutePath().normalize();
        this.maxSizeBytes = maxSizeBytes;
        this.allowedContentTypes = Arrays.stream(allowedContentTypes.split(","))
                .map(type -> type.trim().toLowerCase(Locale.ROOT))
                .filter(type -> !type.isEmpty())
                .toList();
    }

    @PostConstruct
    void createRoot() throws IOException {
        Files.createDirectories(root);
        log.info("KYC document storage ready at {}", root);
    }

    public record StoredDocument(String storageKey, String contentType, long sizeBytes, String sha256) {
    }

    public StoredDocument store(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("DOCUMENT_EMPTY", "Uploaded file is empty");
        }
        if (file.getSize() > maxSizeBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "DOCUMENT_TOO_LARGE",
                    "Document exceeds the maximum size of " + maxSizeBytes + " bytes");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!allowedContentTypes.contains(contentType) || !EXTENSIONS.containsKey(contentType)) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "DOCUMENT_TYPE_NOT_ALLOWED",
                    "Allowed document types: " + String.join(", ", allowedContentTypes));
        }

        String storageKey = userId + "/" + UUID.randomUUID() + "." + EXTENSIONS.get(contentType);
        Path target = resolve(storageKey);
        Path temp = null;
        try {
            Files.createDirectories(target.getParent());
            temp = Files.createTempFile(target.getParent(), "upload-", ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] header;
            long size;
            try (InputStream in = new DigestInputStream(file.getInputStream(), digest);
                 OutputStream out = Files.newOutputStream(temp)) {
                header = in.readNBytes(8);
                out.write(header);
                size = header.length + in.transferTo(out);
            }
            if (size > maxSizeBytes) {
                throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "DOCUMENT_TOO_LARGE",
                        "Document exceeds the maximum size of " + maxSizeBytes + " bytes");
            }
            if (!magicMatches(contentType, header)) {
                throw ApiException.badRequest("DOCUMENT_CONTENT_MISMATCH", "File content does not match its declared type");
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            temp = null;
            return new StoredDocument(storageKey, contentType, size, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException e) {
            throw ApiException.serviceUnavailable("DOCUMENT_STORAGE_UNAVAILABLE", "Document storage is unavailable");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        } finally {
            if (temp != null) {
                deleteQuietly(temp);
            }
        }
    }

    public Resource load(String storageKey) {
        Path path = resolve(storageKey);
        if (!Files.isRegularFile(path)) {
            throw ApiException.notFound("DOCUMENT_NOT_FOUND", "Document file not found");
        }
        return new PathResource(path);
    }

    /** Compensation when the metadata transaction fails after the file was written. */
    public void delete(String storageKey) {
        deleteQuietly(resolve(storageKey));
    }

    private Path resolve(String storageKey) {
        Path path = root.resolve(storageKey).normalize();
        if (!path.startsWith(root)) {
            throw ApiException.badRequest("INVALID_STORAGE_KEY", "Invalid document key");
        }
        return path;
    }

    private static boolean magicMatches(String contentType, byte[] header) {
        return switch (contentType) {
            case "application/pdf" -> startsWith(header, new byte[]{'%', 'P', 'D', 'F'});
            case "image/jpeg" -> startsWith(header, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
            case "image/png" -> startsWith(header, new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
            default -> false;
        };
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Orphan files are harmless; metadata is the source of truth.
        }
    }
}
