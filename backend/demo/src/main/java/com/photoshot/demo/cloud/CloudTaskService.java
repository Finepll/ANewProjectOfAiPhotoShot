package com.photoshot.demo.cloud;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import com.photoshot.demo.user.dao.PrivacyDao;
import com.photoshot.demo.user.entity.PrivacySetting;
import com.photoshot.demo.user.service.QuotaService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 云端生成任务：提交 → 排队 → 私有 OSS 临时上传原图 → Qwen-Image-Edit → 结果转存私有桶。
 * 合规口径：原图任务结束立即删除并写删除审计；结果保留 30 天后由定时任务清理。
 */
@Slf4j
@Service
public class CloudTaskService {

    public static final int STATUS_QUEUED = 0;
    public static final int STATUS_PROCESSING = 1;
    public static final int STATUS_SUCCESS = 2;
    public static final int STATUS_FAILED = 3;
    public static final int STATUS_CANCELLED = 4;

    private static final Set<String> SUPPORTED_CAPABILITIES =
            Set.of("GEN_BACKGROUND", "TRY_ON", "STYLE_TRANSFER", "SUPER_RES", "IMAGE_EDIT");
    private static final DateTimeFormatter TASK_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String DEFAULT_AUTH_SCOPE =
            "本次授权上传 1 张图片用于云端生成，任务结束后立即删除原图，结果在私有存储保留 30 天。";

    private final AppProperties properties;
    private final CloudTaskDao dao;
    private final PrivacyDao privacyDao;
    private final QuotaService quotaService;
    private final PrivateObjectStorage storage;
    private final QwenImageClient qwenClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    private ThreadPoolExecutor executor;
    private volatile HttpClient downloadClient;

    public CloudTaskService(AppProperties properties, CloudTaskDao dao, PrivacyDao privacyDao,
                            QuotaService quotaService, PrivateObjectStorage storage,
                            QwenImageClient qwenClient, ObjectMapper objectMapper,
                            PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.dao = dao;
        this.privacyDao = privacyDao;
        this.quotaService = quotaService;
        this.storage = storage;
        this.qwenClient = qwenClient;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @PostConstruct
    public void initializeExecutor() {
        int concurrency = Math.max(1, properties.getCloud().getMaxConcurrent());
        int capacity = Math.max(1, properties.getCloud().getQueueCapacity());
        AtomicInteger sequence = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "cloud-gen-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        executor = new ThreadPoolExecutor(concurrency, concurrency, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(capacity), factory, new ThreadPoolExecutor.AbortPolicy());
        log.info("云端生成线程池已启动：maxConcurrent={}, queueCapacity={}", concurrency, capacity);
    }

    @PreDestroy
    public void shutdownExecutor() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /* ==================== 提交 ==================== */

    public Map<String, Object> create(long userId, MultipartFile file, String capabilityRaw, String userPrompt,
                                      String paramsJsonRaw, String authScopeRaw, boolean authorized) {
        AppProperties.Cloud cloud = properties.getCloud();
        if (!cloud.isEnabled() || !qwenClient.configured() || !storage.configured()) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_CONFIGURED,
                    "云端生成暂不可用，请检查私有 OSS 与 Qwen-Image-Edit 配置");
        }
        if (!authorized) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_AUTHORIZED,
                    "本次云端生成需要你明确授权上传 1 张图片后才能继续");
        }
        PrivacySetting privacy = privacyDao.findOrCreate(userId, LocalDateTime.now());
        if (!Integer.valueOf(1).equals(privacy.getCloudAllowed())) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_AUTHORIZED,
                    "请先在“我的-隐私看板”开启云端生成授权，再进行本次逐次确认");
        }
        if (dao.countActiveByUser(userId) >= Math.max(1, cloud.getMaxActivePerUser())) {
            throw BizException.of(ErrorCodes.CLOUD_TASK_BUSY, "你已有处理中的云端任务，请等待完成后再提交");
        }

        UploadedImage image = validateImage(file, cloud.getMaxFileBytes());
        String capability = normalizeCapability(capabilityRaw);
        String paramsJson = truncate(StringUtils.hasText(paramsJsonRaw) ? paramsJsonRaw.trim() : "{}", 4000);
        String prompt = buildPrompt(capability, userPrompt, paramsJson);
        String authScope = truncate(StringUtils.hasText(authScopeRaw) ? authScopeRaw.trim() : DEFAULT_AUTH_SCOPE, 200);
        String taskNo = nextTaskNo();
        String quotaFlowNo = "cloud:deduct:" + taskNo;
        LocalDateTime now = LocalDateTime.now();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                dao.insert(taskNo, userId, capability, "STANDARD", authScope, now, prompt, paramsJson,
                        qwenClient.model(), quotaFlowNo, now);
                if (dao.countActiveByUser(userId) > Math.max(1, cloud.getMaxActivePerUser())) {
                    throw BizException.of(ErrorCodes.CLOUD_TASK_BUSY, "你已有处理中的云端任务，请等待完成后再提交");
                }
                quotaService.change(userId, -1, QuotaService.TYPE_CLOUD_DEDUCT, quotaFlowNo, taskNo, null,
                        "system", "云端生成扣减 1 次", "可用生成次数不足，请先获取额度");
            });
        } catch (BizException exception) {
            throw exception;
        }

        byte[] bytes = image.bytes();
        String contentType = image.contentType();
        String extension = image.extension();
        try {
            executor.execute(() -> runTask(taskNo, userId, bytes, contentType, extension, prompt));
        } catch (RejectedExecutionException exception) {
            markFailedAndRollback(taskNo, userId, "CLOUD_TASK_BUSY", "云端生成队列已满，请稍后再试");
            throw BizException.of(ErrorCodes.CLOUD_TASK_BUSY, "云端生成任务较多，请稍后再试");
        }

        CloudTaskDao.CloudTaskRow row = dao.findByTaskNo(taskNo);
        return toView(row);
    }

    /* ==================== 查询与取消 ==================== */

    public Map<String, Object> getTask(long userId, String taskNo) {
        CloudTaskDao.CloudTaskRow row = dao.findByTaskNoAndUser(taskNo, userId);
        if (row == null) {
            throw BizException.of(ErrorCodes.CLOUD_TASK_NOT_FOUND, "云端任务不存在");
        }
        return toView(row);
    }

    public List<Map<String, Object>> listTasks(long userId, int limit) {
        return dao.listByUser(userId, limit).stream().map(this::toView).toList();
    }

    public ResultFile downloadResult(long userId, String taskNo) {
        CloudTaskDao.CloudTaskRow row = dao.findByTaskNoAndUser(taskNo, userId);
        if (row == null) {
            throw BizException.of(ErrorCodes.CLOUD_TASK_NOT_FOUND, "云端任务不存在");
        }
        if (!isResultAvailable(row)) {
            throw BizException.of(ErrorCodes.CLOUD_TASK_STATE_INVALID, "结果已过期或已被清理");
        }
        String contentType = StringUtils.hasText(row.resultContentType())
                ? row.resultContentType() : "application/octet-stream";
        byte[] bytes = storage.getObject(row.resultObjectKey());
        return new ResultFile(bytes, contentType, taskNo + "-result" + extensionOf(row.resultObjectKey()));
    }

    public record ResultFile(byte[] bytes, String contentType, String fileName) {
    }

    public Map<String, Object> cancel(long userId, String taskNo) {
        CloudTaskDao.CloudTaskRow row = dao.findByTaskNoAndUser(taskNo, userId);
        if (row == null) {
            throw BizException.of(ErrorCodes.CLOUD_TASK_NOT_FOUND, "云端任务不存在");
        }
        if (row.status() != STATUS_QUEUED && row.status() != STATUS_PROCESSING) {
            throw BizException.of(ErrorCodes.CLOUD_TASK_STATE_INVALID, "任务已结束，无法取消");
        }
        LocalDateTime now = LocalDateTime.now();
        int costMs = (int) Math.max(0, Duration.between(row.createdAt(), now).toMillis());
        if (dao.markCancelled(taskNo, userId, costMs, now)) {
            rollbackQuota(userId, taskNo);
        } else {
            CloudTaskDao.CloudTaskRow latest = dao.findByTaskNoAndUser(taskNo, userId);
            if (latest == null) {
                throw BizException.of(ErrorCodes.CLOUD_TASK_NOT_FOUND, "云端任务不存在");
            }
            if (latest.status() != STATUS_CANCELLED) {
                throw BizException.of(ErrorCodes.CLOUD_TASK_STATE_INVALID, "任务已结束，无法取消");
            }
        }
        return toView(dao.findByTaskNoAndUser(taskNo, userId));
    }

    /* ==================== 执行 ==================== */

    private void runTask(String taskNo, long userId, byte[] bytes, String contentType, String extension,
                         String prompt) {
        long startedAt = System.currentTimeMillis();
        if (!dao.markProcessing(taskNo, LocalDateTime.now())) {
            return;
        }
        String inputKey = null;
        String inputHash = sha256(bytes);
        try {
            PrivateObjectStorage.StoredObject input = storage.putInput(taskNo, bytes, contentType, extension, userId);
            inputKey = input.key();
            dao.markInputUploaded(taskNo, input.bucket(), input.key(), input.sha256(), LocalDateTime.now());
            privacyDao.increaseUpCount(userId, LocalDateTime.now());

            String inputUrl = storage.signedGetUrl(inputKey, properties.getCloud().getQwenUrlExpireSeconds());
            List<String> resultUrls = generateWithRetry(taskNo, inputUrl, prompt);
            if (!isCancelled(taskNo)) {
                byte[] resultBytes = downloadResult(resultUrls.get(0));
                DetectedImage resultType = detectImageType(resultBytes);
                if (resultType == null) {
                    throw new CloudFailure("INVALID_RESULT", "云端模型返回的图片格式不受支持");
                }
                if (!isCancelled(taskNo)) {
                    PrivateObjectStorage.StoredObject result = storage.putResult(taskNo, resultBytes,
                            resultType.contentType(), resultType.extension(), userId);
                    LocalDateTime expiresAt = LocalDateTime.now()
                            .plusDays(Math.max(1, properties.getCloud().getResultRetentionDays()));
                    int costMs = (int) (System.currentTimeMillis() - startedAt);
                    boolean saved = dao.markSuccess(taskNo, result.bucket(), result.key(), result.sha256(),
                            result.contentType(), result.size(), expiresAt, costMs, qwenClient.model(),
                            LocalDateTime.now());
                    if (!saved) {
                        deleteObjectAndRecord(taskNo, "RESULT", result.key(), result.sha256(), "AUTO");
                    }
                }
            }
        } catch (TaskCancelledException exception) {
            log.info("云端任务已取消，停止后续处理：taskNo={}", taskNo);
        } catch (CloudFailure exception) {
            markFailedAndRollback(taskNo, userId, exception.code, exception.getMessage());
        } catch (QwenImageClient.QwenException exception) {
            String code = exception.status() == 429 ? "QWEN_RATE_LIMITED" : "QWEN_FAILED";
            markFailedAndRollback(taskNo, userId, code, exception.getMessage());
        } catch (BizException exception) {
            markFailedAndRollback(taskNo, userId, "CLOUD_STORAGE_ERROR", exception.getMessage());
        } catch (Exception exception) {
            log.error("云端生成任务执行异常：taskNo={}, reason={}", taskNo, exception.getClass().getSimpleName());
            markFailedAndRollback(taskNo, userId, "INTERNAL_ERROR", "云端生成失败，请稍后重试");
        } finally {
            cleanupInput(taskNo, inputKey, inputHash);
        }
    }

    private List<String> generateWithRetry(String taskNo, String imageUrl, String prompt) {
        int maxRetries = Math.max(0, properties.getCloud().getMaxRetries());
        long backoff = Math.max(0, properties.getCloud().getRetryBackoffMs());
        for (int attempt = 0; ; attempt++) {
            if (!isProcessing(taskNo)) {
                throw new TaskCancelledException();
            }
            try {
                return qwenClient.edit(imageUrl, prompt);
            } catch (QwenImageClient.QwenException exception) {
                if (!exception.retryable() || attempt >= maxRetries) {
                    throw exception;
                }
                dao.incrementRetry(taskNo, LocalDateTime.now());
                log.warn("云端生成调用失败，准备重试：taskNo={}, attempt={}, status={}, reason={}",
                        taskNo, attempt + 1, exception.status(), exception.getMessage());
                sleepQuietly(backoff * (1L << Math.min(attempt, 5)));
            }
        }
    }

    private byte[] downloadResult(String url) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            throw new CloudFailure("INVALID_RESULT_URL", "云端返回的结果地址无效");
        }
        AppProperties.Cloud cloud = properties.getCloud();
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(cloud.getDownloadTimeoutMs(), 1000)))
                    .GET()
                    .build();
        } catch (IllegalArgumentException exception) {
            throw new CloudFailure("INVALID_RESULT_URL", "云端返回的结果地址无效");
        }
        try {
            HttpResponse<InputStream> response = downloadClient(cloud)
                    .send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream input = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new CloudFailure("RESULT_DOWNLOAD_FAILED",
                            "下载云端结果失败（" + response.statusCode() + "）");
                }
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > cloud.getMaxResultBytes()) {
                        throw new CloudFailure("RESULT_TOO_LARGE", "云端结果图片超过大小限制");
                    }
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        } catch (CloudFailure exception) {
            throw exception;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CloudFailure("INTERRUPTED", "云端结果下载被中断");
        } catch (IOException | RuntimeException exception) {
            throw new CloudFailure("RESULT_DOWNLOAD_FAILED", "下载云端结果失败，请稍后重试");
        }
    }

    private boolean isProcessing(String taskNo) {
        CloudTaskDao.CloudTaskRow row = dao.findByTaskNo(taskNo);
        return row != null && row.status() == STATUS_PROCESSING;
    }

    private boolean isCancelled(String taskNo) {
        CloudTaskDao.CloudTaskRow row = dao.findByTaskNo(taskNo);
        return row == null || row.status() == STATUS_CANCELLED || row.status() == STATUS_FAILED;
    }

    private void markFailedAndRollback(String taskNo, long userId, String errorCode, String message) {
        CloudTaskDao.CloudTaskRow row = dao.findByTaskNo(taskNo);
        int retryCount = row == null ? 0 : row.retryCount();
        int costMs = (int) Math.max(0, row == null ? 0
                : Duration.between(row.createdAt(), LocalDateTime.now()).toMillis());
        boolean updated = dao.markFailed(taskNo, errorCode, message, retryCount, costMs, LocalDateTime.now());
        if (updated) {
            rollbackQuota(userId, taskNo);
        }
        log.warn("云端任务失败：taskNo={}, errorCode={}", taskNo, errorCode);
    }

    private void rollbackQuota(long userId, String taskNo) {
        try {
            quotaService.change(userId, 1, QuotaService.TYPE_CLOUD_ROLLBACK, "cloud:rollback:" + taskNo,
                    taskNo, null, "system", "云端生成失败或取消，退回 1 次", null);
        } catch (RuntimeException exception) {
            log.error("云端额度回滚失败：taskNo={}, reason={}", taskNo, exception.getMessage());
        }
    }

    private void cleanupInput(String taskNo, String inputKey, String inputHash) {
        if (!StringUtils.hasText(inputKey)) {
            return;
        }
        try {
            deleteObjectAndRecord(taskNo, "INPUT", inputKey, inputHash, "AUTO");
        } catch (RuntimeException exception) {
            log.warn("原图即时删除未完成，等待清理任务重试：taskNo={}", taskNo);
        }
    }

    /** 服务重启或中断遗留的僵尸任务：标记失败并退回额度。 */
    public void recoverStaleTask(CloudTaskDao.CloudTaskRow row) {
        LocalDateTime now = LocalDateTime.now();
        int costMs = (int) Math.max(0, Duration.between(row.createdAt(), now).toMillis());
        boolean updated = dao.markFailed(row.taskNo(), "TASK_INTERRUPTED",
                "服务重启或任务中断，请重新提交", row.retryCount(), costMs, now);
        if (updated) {
            rollbackQuota(row.userId(), row.taskNo());
        }
    }

    /** 删除私有对象并在同一事务内更新任务状态、写入删除审计。 */
    public void deleteObjectAndRecord(String taskNo, String objectKind, String objectKey, String fingerprint,
                                      String deleteMode) {
        storage.delete(objectKey);
        LocalDateTime now = LocalDateTime.now();
        String auditHash = auditHash(taskNo, objectKind, objectKey, fingerprint, now);
        transactionTemplate.executeWithoutResult(status -> {
            if ("INPUT".equals(objectKind)) {
                dao.markInputDeleted(taskNo, now);
            } else if ("RESULT".equals(objectKind)) {
                dao.markResultDeleted(taskNo, now);
            }
            dao.insertDeletionAudit(taskNo, objectKind, objectKey,
                    StringUtils.hasText(fingerprint) ? fingerprint : "", now,
                    deleteMode == null ? "AUTO" : deleteMode, "system", auditHash);
        });
    }

    /* ==================== 视图 ==================== */

    public Map<String, Object> toView(CloudTaskDao.CloudTaskRow row) {
        Map<String, Object> view = new LinkedHashMap<>();
        if (row == null) {
            return view;
        }
        view.put("taskNo", row.taskNo());
        view.put("capability", row.capability());
        view.put("model", row.modelName());
        view.put("status", row.status());
        view.put("statusText", statusText(row.status()));
        view.put("authorizedAt", row.authorizedAt());
        view.put("inputDeleted", row.inputDeleted());
        view.put("retryCount", row.retryCount());
        view.put("costMs", row.costMs());
        view.put("createdAt", row.createdAt());
        view.put("updatedAt", row.updatedAt());
        view.put("errorCode", row.errorCode());
        view.put("errorMessage", row.errorMessage());
        boolean available = isResultAvailable(row);
        view.put("resultAvailable", available);
        if (available) {
            try {
                view.put("resultUrl", storage.signedGetUrl(row.resultObjectKey(),
                        properties.getCloud().getResultUrlExpireSeconds()));
                view.put("resultExpiresAt", row.resultExpiresAt());
            } catch (RuntimeException exception) {
                view.put("resultAvailable", false);
                view.put("errorMessage", "生成查看地址失败，请稍后刷新");
            }
        }
        return view;
    }

    private String statusText(int status) {
        return switch (status) {
            case STATUS_QUEUED -> "排队中";
            case STATUS_PROCESSING -> "生成中（约 1–3 分钟）";
            case STATUS_SUCCESS -> "已完成";
            case STATUS_FAILED -> "失败";
            case STATUS_CANCELLED -> "已取消";
            default -> "未知";
        };
    }

    private boolean isResultAvailable(CloudTaskDao.CloudTaskRow row) {
        return row.status() == STATUS_SUCCESS
                && StringUtils.hasText(row.resultObjectKey())
                && !row.resultDeleted()
                && row.resultExpiresAt() != null
                && row.resultExpiresAt().isAfter(LocalDateTime.now());
    }

    private String extensionOf(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            return "";
        }
        int dot = objectKey.lastIndexOf('.');
        if (dot < 0) {
            return "";
        }
        String extension = objectKey.substring(dot).toLowerCase(Locale.ROOT);
        return extension.matches("\\.[a-z0-9]{1,5}") ? extension : "";
    }

    /* ==================== 校验与提示词 ==================== */

    private UploadedImage validateImage(MultipartFile file, long maxBytes) {
        if (file == null || file.isEmpty()) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "请选择要上行的照片");
        }
        if (file.getSize() > maxBytes) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "图片不能超过 10MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException exception) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "图片读取失败，请重新选择");
        }
        DetectedImage image = detectImageType(bytes);
        if (image == null) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "仅支持 JPG、PNG、WebP 图片");
        }
        return new UploadedImage(bytes, image.contentType(), image.extension());
    }

    private String normalizeCapability(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "IMAGE_EDIT";
        }
        String capability = raw.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_CAPABILITIES.contains(capability)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "暂不支持该云端生成能力");
        }
        return capability;
    }

    private String buildPrompt(String capability, String userPrompt, String paramsJson) {
        String scene = findParam(paramsJson, "scene");
        String style = findParam(paramsJson, "style");
        String outfit = findParam(paramsJson, "outfitId", "outfit");
        String description = findParam(paramsJson, "description", "bgDesc", "sceneDesc");

        String instruction;
        switch (capability) {
            case "GEN_BACKGROUND" -> {
                String sceneText = switch (scene == null ? "" : scene.toUpperCase(Locale.ROOT)) {
                    case "OUTDOOR" -> "将背景替换为自然通透的户外实景背景，光线与人物融合自然";
                    case "OFFICE" -> "将背景替换为简洁现代的办公环境";
                    case "PURE" -> "将背景替换为干净均匀的纯色背景";
                    case "STUDIO" -> "将背景替换为专业影棚纯色背景，保留自然棚拍光效";
                    default -> "根据描述替换照片背景";
                };
                instruction = sceneText + (StringUtils.hasText(description) ? "，场景细节：" + description : "");
            }
            case "STYLE_TRANSFER" -> {
                String styleText = switch (style == null ? "" : style.toUpperCase(Locale.ROOT)) {
                    case "ANIME" -> "将整张照片转换为精致的动漫风格";
                    case "COMIC" -> "将整张照片转换为美式漫画风格";
                    case "ILLUSTRATION" -> "将整张照片转换为细腻的插画风格";
                    default -> "将整张照片转换为用户指定的艺术风格";
                };
                instruction = styleText + "，同时保留人物的五官辨识度与发型轮廓";
            }
            case "TRY_ON" -> {
                String outfitText = StringUtils.hasText(outfit) ? "更换为服装编号/款式：" + outfit : "更换为得体正装";
                instruction = "为人物" + outfitText + "，衣服贴合身形，保留人物面部、发型与姿势";
            }
            case "SUPER_RES" -> instruction = "在保持人物五官、构图和原有背景不变的前提下提升画质、清晰度与细节质感";
            default -> instruction = StringUtils.hasText(userPrompt) ? userPrompt.trim() : "根据描述优化这张人像照片";
        }
        StringBuilder builder = new StringBuilder("请编辑这张人像照片：").append(instruction);
        if (!"IMAGE_EDIT".equals(capability) && StringUtils.hasText(userPrompt)) {
            builder.append("；用户补充要求：").append(truncate(userPrompt.trim(), 200));
        } else if ("IMAGE_EDIT".equals(capability) && StringUtils.hasText(scene)) {
            builder.append("；场景：").append(scene);
        }
        if ("IMAGE_EDIT".equals(capability)) {
            builder.append("。请尽量保持人物面部特征一致与自然真实，允许按要求调整姿势、动作、构图、服装、道具或场景，可以从半身照扩展为全身照，不受原图取景范围限制；不要添加文字、水印或边框，只输出一张完整的照片。");
        } else {
            builder.append("。请保持人物五官、发型、肤色与姿态一致，不改变人物身份；不要添加文字、水印或边框，只输出一张完整的照片。");
        }
        return truncate(builder.toString(), 1000);
    }

    private String findParam(String paramsJson, String... keys) {
        if (!StringUtils.hasText(paramsJson)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(paramsJson);
            for (String key : keys) {
                String found = findText(root, key);
                if (StringUtils.hasText(found)) {
                    return truncate(found.trim(), 120);
                }
            }
        } catch (Exception ignored) {
            // 参数不是合法 JSON 时忽略，按能力兜底提示词生成
        }
        return null;
    }

    private String findText(JsonNode node, String key) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isObject()) {
            JsonNode direct = node.path(key);
            if (!direct.isMissingNode() && !direct.isNull() && direct.isValueNode()) {
                return direct.asText("");
            }
            for (JsonNode child : node) {
                String found = findText(child, key);
                if (StringUtils.hasText(found)) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String found = findText(child, key);
                if (StringUtils.hasText(found)) {
                    return found;
                }
            }
        }
        return null;
    }

    private String nextTaskNo() {
        return "cl_" + LocalDateTime.now().format(TASK_TIME) + "_"
                + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x100000, 0xFFFFFF));
    }

    /* ==================== 工具 ==================== */

    private HttpClient downloadClient(AppProperties.Cloud cloud) {
        HttpClient current = downloadClient;
        if (current == null) {
            synchronized (this) {
                current = downloadClient;
                if (current == null) {
                    current = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofMillis(Math.max(cloud.getConnectTimeoutMs(), 1000)))
                            .build();
                    downloadClient = current;
                }
            }
        }
        return current;
    }

    private void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TaskCancelledException();
        }
    }

    private DetectedImage detectImageType(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return new DetectedImage("image/jpeg", "jpg");
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return new DetectedImage("image/png", "png");
        }
        if (bytes.length >= 12
                && new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                && new String(bytes, 8, 4, StandardCharsets.US_ASCII).equals("WEBP")) {
            return new DetectedImage("image/webp", "webp");
        }
        return null;
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JVM 不支持 SHA-256", exception);
        }
    }

    private String auditHash(String taskNo, String objectKind, String objectKey, String fingerprint,
                             LocalDateTime deletedAt) {
        String seed = taskNo + "|" + objectKind + "|" + objectKey + "|"
                + (fingerprint == null ? "" : fingerprint) + "|" + deletedAt;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(seed.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JVM 不支持 SHA-256", exception);
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private record UploadedImage(byte[] bytes, String contentType, String extension) {
    }

    private record DetectedImage(String contentType, String extension) {
    }

    private static final class CloudFailure extends RuntimeException {
        private final String code;

        private CloudFailure(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    private static final class TaskCancelledException extends RuntimeException {
    }
}
