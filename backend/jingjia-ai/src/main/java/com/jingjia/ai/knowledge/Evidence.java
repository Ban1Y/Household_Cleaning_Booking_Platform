package com.jingjia.ai.knowledge;

public record Evidence(
        String documentKey,
        String version,
        String chunkKey,
        String sourceLocator,
        String title,
        String text) {
}
