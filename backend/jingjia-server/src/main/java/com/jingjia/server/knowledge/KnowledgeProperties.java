package com.jingjia.server.knowledge;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

@ConfigurationProperties("jingjia.knowledge")
public class KnowledgeProperties {

    private Path storagePath = Path.of("./data/knowledge");

    public Path getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(Path storagePath) {
        this.storagePath = storagePath;
    }
}
