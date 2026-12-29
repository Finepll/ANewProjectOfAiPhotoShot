package com.photoshot.demo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 业务配置（对应 application.yml 的 app.* ）
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Phone phone = new Phone();
    private Sms sms = new Sms();
    private Mail mail = new Mail();
    private User user = new User();
    private Admin admin = new Admin();
    private WxPay wxpay = new WxPay();
    private Cors cors = new Cors();
    private Oss oss = new Oss();
    private Matting matting = new Matting();
    private Cloud cloud = new Cloud();

    @Data
    public static class Jwt {
        private String secret;
        private long userTtlMinutes = 10080;
        private long adminTtlMinutes = 720;
    }

    @Data
    public static class Phone {
        /** 手机号哈希密钥：手机号只存 HMAC-SHA256(号码 + 密钥) */
        private String hashSecret;
        private Mask mask = new Mask();

        @Data
        public static class Mask {
            private int keepHead = 3;
            private int keepTail = 4;
        }
    }

    @Data
    public static class Sms {
        /** true=开发/演示：验证码固定且随响应回传；正式环境必须为 false 并接真实短信通道 */
        private boolean devMode = true;
        private String devCode = "888888";
        private int expireSeconds = 300;
        private int resendSeconds = 60;
        /** 同一号码单日下发上限（防刷） */
        private int dailyLimit = 10;
    }

    @Data
    public static class Mail {
        /** smtp=真实发信；log=只记日志不联网（测试/无网环境） */
        private String provider = "log";
        private String host = "smtp.qq.com";
        /** 465=SSL 直连；587=STARTTLS */
        private int port = 465;
        private boolean ssl = true;
        private String username;
        /** SMTP 授权码（不是登录密码），生产从环境变量注入，不进代码库 */
        private String password;
        /** 发件地址，一般与 username 相同 */
        private String from;
        private String fromName = "AI照相馆";
        /** 邮箱验证码有效期（邮件有延迟，比短信长） */
        private int expireMinutes = 10;
        private int resendSeconds = 60;
        private int dailyLimit = 10;
        /** true=固定验证码且随响应回传（仅本地调试）；与 provider 相互独立 */
        private boolean devMode = false;
        private String devCode = "888888";
        /** 邮箱哈希密钥：为空则回退到 app.phone.hash-secret */
        private String hashSecret;
    }

    @Data
    public static class User {
        /** 首次登录（自动注册）赠送的云增强次数 */
        private int registerGiftQuota = 5;
        private String defaultAgreementVersion = "V3.4";
    }

    @Data
    public static class Admin {
        private Login login = new Login();
        /** 分配制账号：系统不提供自助注册，账号由该配置引导创建后由超管分配 */
        private List<BootstrapAccount> bootstrapAccounts = new ArrayList<>();

        @Data
        public static class Login {
            private int failLimit = 5;
            private int lockMinutes = 30;
        }

        @Data
        public static class BootstrapAccount {
            private String username;
            private String password;
            private String realName = "";
            private String phoneMasked = "";
            private String emailMasked = "";
            private String roleCode = "OPS";
            private boolean mustChangePassword = true;
        }
    }

    /** 微信支付 API v3（F-PAY-02）。mock=true 时完全不调用微信，仅用于本地联调。 */
    @Data
    public static class WxPay {
        /** 是否启用真实 SDK；正式环境置 true */
        private boolean enabled = false;
        /** 本地联调用：下单后由 /api/pay/wechat/mock-success 模拟支付成功 */
        private boolean mock = true;
        private String appId;
        private String appSecret;
        private String mchId;
        /** APIv3 密钥（32 位），用于回调报文解密 */
        private String apiV3Key;
        /** 商户 API 证书序列号 */
        private String merchantSerialNumber;
        /** 商户私钥 apiclient_key.pem 路径 */
        private String privateKeyPath;
        /** 微信支付公钥 pem 路径；为空则走平台证书自动下载 */
        private String publicKeyPath;
        /** 微信支付公钥 ID；使用公钥模式时必填 */
        private String publicKeyId;
        /** 支付结果回调地址，必须是公网 HTTPS */
        private String notifyUrl = "http://localhost:3000/api/pay/wechat/notify";
        /** 订单标题前缀 */
        private String descriptionPrefix = "AI照相馆";
        /** 订单超时分钟数 */
        private int expireMinutes = 30;
    }

    @Data
    public static class Cors {
        private String allowedOrigins = "http://localhost:5173,http://127.0.0.1:5173";
    }

    /**
     * OSS 公共素材存储。AccessKey 只从环境变量注入，禁止写入仓库。
     * 图片对象上传成功后必须在 app_oss_object 中写入 URL 留痕。
     */
    @Data
    public static class Oss {
        private boolean enabled = true;
        private String endpoint = "https://oss-cn-hangzhou.aliyuncs.com";
        private String accessKeyId;
        private String accessKeySecret;
        private String bucket = "photoshot-assets";
        private String publicBaseUrl = "https://photoshot-assets.oss-cn-hangzhou.aliyuncs.com";
        private long maxFileBytes = 10L * 1024 * 1024;
    }

    /**
     * 本地 Python 抠图微服务。仅做 HTTP 代理，不落库、不写 OSS。
     */
    @Data
    public static class Matting {
        private String baseUrl = "http://127.0.0.1:5001";
        private long maxFileBytes = 10L * 1024 * 1024;
        private long maxResponseBytes = 16L * 1024 * 1024;
        private int connectTimeoutMs = 2000;
        private int requestTimeoutMs = 30000;
        private int healthTimeoutMs = 1500;
        private int maxConcurrent = 2;
        private String engine = "u2net_human_seg";
    }

    /**
     * 云端生成（Qwen-Image-Edit）。原图与结果统一进入私有 OSS 桶：
     * 原图在任务结束后立即删除并写删除审计；结果保留 retention-days 天后自动清理。
     */
    @Data
    public static class Cloud {
        private boolean enabled = true;
        private String endpoint;
        private String accessKeyId;
        private String accessKeySecret;
        private String privateBucket = "ai-photo-shot";
        private String inputPrefix = "cloud/input";
        private String resultPrefix = "cloud/result";
        private int resultRetentionDays = 30;
        private int maxConcurrent = 4;
        private int queueCapacity = 20;
        private int maxActivePerUser = 2;
        private long maxFileBytes = 10L * 1024 * 1024;
        private long maxResultBytes = 20L * 1024 * 1024;
        private int qwenUrlExpireSeconds = 600;
        private int resultUrlExpireSeconds = 3600;
        private int maxRetries = 2;
        private long retryBackoffMs = 800;
        private long requestTimeoutMs = 180000;
        private long connectTimeoutMs = 10000;
        private long downloadTimeoutMs = 60000;
        private long cleanupIntervalMs = 3600000;
        private long cleanupInitialDelayMs = 60000;
        private int staleTaskMinutes = 120;
        private Qwen qwen = new Qwen();

        @Data
        public static class Qwen {
            /** 完整接口地址；留空时自动从 llm.base-url 的工作空间地址推导 DashScope 路径 */
            private String apiUrl;
            /** 留空时复用 llm.api-key */
            private String apiKey;
            private String model = "qwen-image-3.0-pro";
            /** 留空则由模型决定输出尺寸 */
            private String size = "";
        }
    }
}
