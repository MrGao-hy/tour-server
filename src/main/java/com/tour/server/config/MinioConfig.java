package com.tour.server.config;

import io.minio.MinioClient;
import io.minio.SetBucketLifecycleArgs;
import io.minio.messages.Expiration;
import io.minio.messages.LifecycleConfiguration;
import io.minio.messages.LifecycleRule;
import io.minio.messages.RuleFilter;
import io.minio.messages.Status;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.ZonedDateTime;
import java.util.List;

@Slf4j
@Configuration
public class MinioConfig {

    @Bean
    public MinioClient minioClient(
            @Value("${storage.minio.endpoint}") String endpoint,
            @Value("${storage.minio.access-key}") String accessKey,
            @Value("${storage.minio.secret-key}") String secretKey) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }

    /**
     * 启动时为 bucket 配置 tmp/ 前缀对象 7 天过期：
     * 分片上传 init 后放弃/断电残留的临时分片由 MinIO 自动回收，应用侧无需定时任务。
     * 注意：PutBucketLifecycle 为整桶替换规则，将来新增其他规则需合并进本列表。
     */
    @Bean
    public ApplicationRunner tmpChunksLifecycleRule(MinioClient minioClient,
                                                    @Value("${storage.minio.bucket}") String bucket) {
        return args -> {
            LifecycleRule rule = new LifecycleRule(Status.ENABLED, null,
                    new Expiration((ZonedDateTime) null, 7, null),
                    new RuleFilter("tmp/"), "expire-tmp-chunks", null, null, null);
            try {
                minioClient.setBucketLifecycle(SetBucketLifecycleArgs.builder()
                        .bucket(bucket)
                        .config(new LifecycleConfiguration(List.of(rule)))
                        .build());
                log.info("MinIO 生命周期规则已生效: tmp/ 前缀对象 7 天过期");
            } catch (Exception e) {
                // MinIO 未就绪/权限异常不应阻断应用启动，仅告警
                log.warn("设置 MinIO 生命周期规则失败(不阻断启动): bucket={}", bucket, e);
            }
        };
    }
}
