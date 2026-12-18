package com.jingjia.server.config;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Flyway 启动前置校验：种子 SQL 使用 ${seedPasswordHash} 占位符，
 * 环境变量 SEED_PASSWORD_HASH 为空时快速失败，避免把空密码哈希写进种子账号。
 */
@Configuration
public class FlywayMigrationConfig {

    @Bean
    public FlywayMigrationStrategy requireSeedPasswordHash(Environment environment) {
        return flyway -> {
            String hash = environment.getProperty("spring.flyway.placeholders.seedPasswordHash");
            if (hash == null || hash.isBlank()) {
                hash = environment.getProperty("SEED_PASSWORD_HASH");
            }
            if (hash == null || hash.isBlank()) {
                throw new IllegalStateException(
                        "SEED_PASSWORD_HASH 为空：请先运行 backend/deploy/New-DemoEnv.ps1 生成 .env 并注入环境变量（BCrypt cost 10 的演示账号密码哈希）后再启动。");
            }
            flyway.migrate();
        };
    }
}
