package com.photoshot.demo.cloud;

import com.photoshot.demo.config.AppProperties;
import com.photoshot.demo.plan.LlmProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 通义千问 Qwen-Image-Edit（DashScope multimodal-generation）客户端。
 * 请求体与返回结构按 qwen-image-3.0-pro 联调样例实现；不依赖厂商 SDK。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QwenImageClient {

    private final AppProperties properties;
    private final LlmProperties llmProperties;
    private final ObjectMapper objectMapper;

    private volatile HttpClient httpClient;

    public static class QwenException extends RuntimeException {
        private final boolean retryable;
        private final int status;

        public QwenException(String message, boolean retryable, int status) {
            super(message);
            this.retryable = retryable;
            this.status = status;
        }

        public boolean retryable() {
            return retryable;
        }

        public int status() {
            return status;
        }
    }

    public boolean configured() {
        return properties.getCloud().isEnabled() && apiKey() != null && model() != null && resolvedEndpoint() != null;
    }

    public String model() {
        String model = properties.getCloud().getQwen().getModel();
        return StringUtils.hasText(model) ? model.trim() : null;
    }

    public List<String> edit(String imageUrl, String prompt) {
        String endpoint = resolvedEndpoint();
        String key = apiKey();
        if (endpoint == null || key == null || model() == null) {
            throw new QwenException("云端图像模型未配置", false, 0);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model());
        Map<String, Object> input = new LinkedHashMap<>();
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        List<Map<String, Object>> content = new ArrayList<>();
        content.add(Map.of("image", imageUrl));
        content.add(Map.of("text", prompt));
        message.put("content", content);
        input.put("messages", List.of(message));
        payload.put("input", input);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("n", 1);
        parameters.put("prompt_extend", true);
        parameters.put("watermark", false);
        String size = properties.getCloud().getQwen().getSize();
        if (StringUtils.hasText(size)) {
            parameters.put("size", size.trim());
        }
        payload.put("parameters", parameters);

        AppProperties.Cloud cloud = properties.getCloud();
        long startedAt = System.currentTimeMillis();
        log.info("Qwen-Image-Edit 调用开始：model={}, promptChars={}", model(), prompt == null ? 0 : prompt.length());
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofMillis(Math.max(cloud.getRequestTimeoutMs(), 1000)))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client(cloud).send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 429) {
                throw new QwenException("云端图像模型限流（429）", true, status);
            }
            if (status >= 500) {
                throw new QwenException("云端图像模型服务异常（" + status + "）", true, status);
            }
            if (status < 200 || status >= 300) {
                throw new QwenException("云端图像模型拒绝请求（" + status + "）：" + briefError(response.body()),
                        false, status);
            }
            List<String> urls = parseImageUrls(response.body());
            log.info("Qwen-Image-Edit 调用成功：model={}, count={}, elapsedMs={}",
                    model(), urls.size(), System.currentTimeMillis() - startedAt);
            return urls;
        } catch (QwenException exception) {
            throw exception;
        } catch (HttpConnectTimeoutException exception) {
            log.warn("Qwen-Image-Edit 连接超时：model={}, elapsedMs={}", model(), System.currentTimeMillis() - startedAt);
            throw new QwenException("连接云端图像模型超时，请稍后重试", true, 0);
        } catch (HttpTimeoutException exception) {
            log.warn("Qwen-Image-Edit 生成超时：model={}, elapsedMs={}", model(), System.currentTimeMillis() - startedAt);
            throw new QwenException("云端图像生成超时（5 分钟），本次次数已退回，请手动重新上传后重试", false, 0);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new QwenException("云端图像生成被中断", false, 0);
        } catch (Exception exception) {
            log.warn("Qwen-Image-Edit 调用异常：model={}, elapsedMs={}, reason={}",
                    model(), System.currentTimeMillis() - startedAt, safeMessage(exception));
            throw new QwenException("云端图像模型调用失败：" + safeMessage(exception), true, 0);
        }
    }

    private List<String> parseImageUrls(String body) {
        JsonNode root;
        try {
            root = objectMapper.readTree(body == null ? "" : body);
        } catch (Exception exception) {
            throw new QwenException("云端图像模型返回格式异常", true, 200);
        }
        List<String> urls = new ArrayList<>();
        collectChoiceImages(root.path("output").path("choices"), urls);
        collectSimpleUrls(root.path("output").path("results"), urls);
        collectSimpleUrls(root.path("data"), urls);
        if (urls.isEmpty()) {
            throw new QwenException("云端图像模型未返回图片", true, 200);
        }
        return urls;
    }

    private void collectChoiceImages(JsonNode choices, List<String> urls) {
        if (!choices.isArray()) {
            return;
        }
        for (JsonNode choice : choices) {
            JsonNode content = choice.path("message").path("content");
            if (!content.isArray()) {
                continue;
            }
            for (JsonNode item : content) {
                String image = text(item.path("image"));
                if (!StringUtils.hasText(image)) {
                    image = text(item.path("url"));
                }
                if (isHttpUrl(image) && !urls.contains(image)) {
                    urls.add(image);
                }
            }
        }
    }

    private void collectSimpleUrls(JsonNode array, List<String> urls) {
        if (!array.isArray()) {
            return;
        }
        for (JsonNode item : array) {
            String image = text(item.path("url"));
            if (!StringUtils.hasText(image)) {
                image = text(item.path("image"));
            }
            if (isHttpUrl(image) && !urls.contains(image)) {
                urls.add(image);
            }
        }
    }

    private String apiKey() {
        AppProperties.Cloud.Qwen qwen = properties.getCloud().getQwen();
        if (StringUtils.hasText(qwen.getApiKey())) {
            return qwen.getApiKey().trim();
        }
        if (StringUtils.hasText(llmProperties.getApiKey())) {
            return llmProperties.getApiKey().trim();
        }
        return null;
    }

    private String resolvedEndpoint() {
        AppProperties.Cloud.Qwen qwen = properties.getCloud().getQwen();
        if (StringUtils.hasText(qwen.getApiUrl())) {
            return qwen.getApiUrl().trim();
        }
        String base = llmProperties.getBaseUrl();
        if (!StringUtils.hasText(base)) {
            return null;
        }
        String trimmed = base.trim().replaceAll("/+$", "");
        if (!trimmed.contains("aliyuncs.com")) {
            return null;
        }
        if (trimmed.contains("/compatible-mode/")) {
            int index = trimmed.indexOf("/compatible-mode/");
            return trimmed.substring(0, index) + "/api/v1/services/aigc/multimodal-generation/generation";
        }
        if (trimmed.endsWith("/api/v1")) {
            return trimmed + "/services/aigc/multimodal-generation/generation";
        }
        if (trimmed.endsWith("/api/v1/")) {
            return trimmed + "services/aigc/multimodal-generation/generation";
        }
        return trimmed + "/services/aigc/multimodal-generation/generation";
    }

    private HttpClient client(AppProperties.Cloud cloud) {
        HttpClient current = httpClient;
        if (current == null) {
            synchronized (this) {
                current = httpClient;
                if (current == null) {
                    current = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofMillis(Math.max(cloud.getConnectTimeoutMs(), 1000)))
                            .build();
                    httpClient = current;
                }
            }
        }
        return current;
    }

    private String briefError(String body) {
        if (!StringUtils.hasText(body)) {
            return "无错误详情";
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            String message = text(node.path("message"));
            String code = text(node.path("code"));
            String combined = (StringUtils.hasText(code) ? code + " " : "") + message;
            if (StringUtils.hasText(combined)) {
                return safeMessage(combined);
            }
        } catch (Exception ignored) {
            // 回落到原文截断
        }
        return safeMessage(body);
    }

    private String text(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? "" : node.asText("");
    }

    private boolean isHttpUrl(String value) {
        return value != null && (value.startsWith("https://") || value.startsWith("http://"));
    }

    private String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return safeMessage(message == null || message.isBlank() ? exception.getClass().getSimpleName() : message);
    }

    private String safeMessage(String value) {
        String normalized = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return normalized.length() <= 200 ? normalized : normalized.substring(0, 200);
    }
}
