package com.jingjia.server.cleaner;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;

/** 证书文件存储：服务器生成 UUID 文件名，真实路径永不下发。 */
@Component
public class CertificateStorage {

    public static final long MAX_BYTES = 5242880L;

    private final Path root;

    public CertificateStorage(@Value("${jingjia.certificates.storage-path:./data/certificates}") String storagePath) {
        this.root = Path.of(storagePath).toAbsolutePath().normalize();
    }

    public String store(byte[] bytes) {
        try {
            Files.createDirectories(root);
            String name = UUID.randomUUID().toString();
            Path target = root.resolve(name);
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return name;
        } catch (IOException e) {
            throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
        }
    }

    public Optional<Path> resolve(String storedName) {
        if (storedName == null || storedName.isBlank()) {
            return Optional.empty();
        }
        try {
            Path path = root.resolve(storedName).normalize();
            if (!path.startsWith(root) || path.equals(root)) {
                return Optional.empty();
            }
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return Optional.empty();
            }
            return Optional.of(path);
        } catch (InvalidPathException | SecurityException e) {
            return Optional.empty();
        }
    }

    public byte[] read(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    public void deleteQuietly(String storedName) {
        resolve(storedName).ifPresent(path -> {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // 清理失败不影响主流程
            }
        });
    }
}
