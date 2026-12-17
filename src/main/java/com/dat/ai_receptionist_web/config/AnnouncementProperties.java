package com.dat.ai_receptionist_web.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Cấu hình Manual Announcement (prefix app.announcement). Mặc định khớp độ dài cột database. */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.announcement")
public class AnnouncementProperties {
    private int maxTitleLength = 150;
    private int maxBodyLength = 1000;
    private int maxTargets = 50;
    private int maxPageSize = 100;
    /** Số announcement tối đa một người gửi được tạo trong rateLimitWindowMinutes. */
    private int rateLimitPerWindow = 20;
    private int rateLimitWindowMinutes = 10;
    private boolean workerEnabled = true;
    private long workerPollDelayMs = 5000;
    private int workerBatchSize = 200;
    private int leaseSeconds = 120;
    private int maxAttempts = 5;
    private int backoffBaseSeconds = 30;
    private int backoffMaxSeconds = 1800;
}
