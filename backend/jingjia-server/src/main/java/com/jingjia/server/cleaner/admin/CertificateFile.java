package com.jingjia.server.cleaner.admin;

public record CertificateFile(String contentType, String fileName, byte[] bytes) {
}
