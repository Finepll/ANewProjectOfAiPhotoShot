package com.photoshot.demo.cloud;

import com.photoshot.demo.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 云端文件生命周期清理：
 * 1) 结果超过 30 天自动删除并写删除审计；
 * 2) 补偿删除因异常残留的原图；
 * 3) 处理服务重启后遗留的僵尸任务并退回额度。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CloudRetentionService {

    private final AppProperties properties;
    private final CloudTaskDao dao;
    private final CloudTaskService cloudTaskService;

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOrphansOnStartup() {
        try {
            List<CloudTaskDao.CloudTaskRow> rows = dao.listStaleActive(LocalDateTime.now().plusSeconds(1), 500);
            int recovered = 0;
            for (CloudTaskDao.CloudTaskRow row : rows) {
                try {
                    cloudTaskService.recoverStaleTask(row);
                    recovered++;
                } catch (RuntimeException exception) {
                    log.warn("启动时遗留云端任务恢复失败：taskNo={}", row.taskNo());
                }
            }
            int cleaned = cleanupPendingInputs();
            if (recovered > 0 || cleaned > 0) {
                log.info("启动自愈完成：recovered={}, cleanedInputs={}", recovered, cleaned);
            }
        } catch (RuntimeException exception) {
            log.warn("启动遗留云端任务自愈异常：{}", exception.getMessage());
        }
    }

    @Scheduled(initialDelayString = "${app.cloud.cleanup-initial-delay-ms:60000}",
            fixedDelayString = "${app.cloud.cleanup-interval-ms:3600000}")
    public void scheduledCleanup() {
        try {
            cleanupAll();
        } catch (RuntimeException exception) {
            log.error("云端文件清理任务异常：{}", exception.getMessage());
        }
    }

    public int cleanupAll() {
        int deleted = cleanupExpiredResults() + cleanupPendingInputs();
        recoverStaleTasks();
        return deleted;
    }

    public int cleanupExpiredResults() {
        LocalDateTime now = LocalDateTime.now();
        List<CloudTaskDao.CloudTaskRow> rows = dao.listExpiredResults(now, 100);
        int deleted = 0;
        for (CloudTaskDao.CloudTaskRow row : rows) {
            try {
                cloudTaskService.deleteObjectAndRecord(row.taskNo(), "RESULT", row.resultObjectKey(),
                        row.resultFingerprint(), "AUTO");
                deleted++;
            } catch (RuntimeException exception) {
                log.warn("过期结果清理失败，稍后重试：taskNo={}", row.taskNo());
            }
        }
        if (deleted > 0) {
            log.info("云端结果过期清理完成：deleted={}", deleted);
        }
        return deleted;
    }

    public int cleanupPendingInputs() {
        List<CloudTaskDao.CloudTaskRow> rows = dao.listPendingInputDeletions(100);
        int deleted = 0;
        for (CloudTaskDao.CloudTaskRow row : rows) {
            try {
                cloudTaskService.deleteObjectAndRecord(row.taskNo(), "INPUT", row.inputObjectKey(),
                        row.inputFingerprint(), "AUTO");
                deleted++;
            } catch (RuntimeException exception) {
                log.warn("残留原图清理失败，稍后重试：taskNo={}", row.taskNo());
            }
        }
        return deleted;
    }

    public int recoverStaleTasks() {
        int staleMinutes = Math.max(1, properties.getCloud().getStaleTaskMinutes());
        List<CloudTaskDao.CloudTaskRow> rows = dao.listStaleActive(
                LocalDateTime.now().minusMinutes(staleMinutes), 100);
        int recovered = 0;
        for (CloudTaskDao.CloudTaskRow row : rows) {
            try {
                cloudTaskService.recoverStaleTask(row);
                recovered++;
            } catch (RuntimeException exception) {
                log.warn("僵尸云端任务恢复失败：taskNo={}", row.taskNo());
            }
        }
        if (recovered > 0) {
            log.info("僵尸云端任务已标记失败并退回额度：count={}", recovered);
        }
        return recovered;
    }
}
