package com.jingjia.server.knowledge;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("jingjia.vector")
public class VectorProperties {

    private boolean enabled;
    private String host = "127.0.0.1";
    private int port = 6379;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }
}
