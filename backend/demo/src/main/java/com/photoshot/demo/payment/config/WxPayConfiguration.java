package com.photoshot.demo.payment.config;

import com.photoshot.demo.config.AppProperties;
import com.wechat.pay.java.core.Config;
import com.wechat.pay.java.core.RSAAutoCertificateConfig;
import com.wechat.pay.java.core.RSAPublicKeyConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 微信支付 API v3 SDK 配置。
 *
 * 只有 app.wxpay.enabled=true 且 app.wxpay.mock=false 时才创建真实客户端；
 * 本地开发默认 mock=true，不读取任何证书，也不会联网。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class WxPayConfiguration {

    private final AppProperties properties;

    @Bean
    @ConditionalOnExpression("${app.wxpay.enabled:false} && !${app.wxpay.mock:true}")
    public Config wxPaySdkConfig() {
        AppProperties.WxPay wx = properties.getWxpay();
        requireText(wx.getAppId(), "app.wxpay.app-id");
        requireText(wx.getMchId(), "app.wxpay.mch-id");
        requireText(wx.getApiV3Key(), "app.wxpay.api-v3-key");
        requireText(wx.getMerchantSerialNumber(), "app.wxpay.merchant-serial-number");
        requireText(wx.getPrivateKeyPath(), "app.wxpay.private-key-path");
        requireFile(wx.getPrivateKeyPath(), "商户私钥");
        if (wx.getApiV3Key().length() != 32) {
            throw new IllegalStateException("app.wxpay.api-v3-key 必须是 32 位");
        }

        Config config;
        if (wx.getPublicKeyPath() != null && !wx.getPublicKeyPath().isBlank()) {
            requireFile(wx.getPublicKeyPath(), "微信支付公钥");
            requireText(wx.getPublicKeyId(), "app.wxpay.public-key-id");
            config = new RSAPublicKeyConfig.Builder()
                    .merchantId(wx.getMchId())
                    .privateKeyFromPath(wx.getPrivateKeyPath())
                    .merchantSerialNumber(wx.getMerchantSerialNumber())
                    .apiV3Key(wx.getApiV3Key())
                    .publicKeyFromPath(wx.getPublicKeyPath())
                    .publicKeyId(wx.getPublicKeyId())
                    .build();
            log.info("微信支付已启用：公钥模式，mchId={}", wx.getMchId());
        } else {
            config = new RSAAutoCertificateConfig.Builder()
                    .merchantId(wx.getMchId())
                    .privateKeyFromPath(wx.getPrivateKeyPath())
                    .merchantSerialNumber(wx.getMerchantSerialNumber())
                    .apiV3Key(wx.getApiV3Key())
                    .build();
            log.info("微信支付已启用：平台证书自动模式，mchId={}", wx.getMchId());
        }
        return config;
    }

    private void requireText(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少微信支付配置：" + key);
        }
    }

    private void requireFile(String path, String label) {
        if (!Files.isRegularFile(Path.of(path))) {
            throw new IllegalStateException(label + "文件不存在：" + path);
        }
    }
}
