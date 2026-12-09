package com.photoshot.demo.payment.service;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import com.wechat.pay.java.core.Config;
import com.wechat.pay.java.core.notification.NotificationConfig;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.Amount;
import com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest;
import com.wechat.pay.java.service.payments.jsapi.model.Payer;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayWithRequestPaymentResponse;
import com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByOutTradeNoRequest;
import com.wechat.pay.java.service.payments.model.Transaction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 微信支付 API v3 的薄封装：
 *  - mock 模式完全不联网；
 *  - 真实模式才实例化 SDK 客户端，避免本地开发被证书/网络卡住。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WxPayGateway {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private final AppProperties properties;
    private final ObjectProvider<Config> sdkConfig;
    private final ObjectMapper objectMapper;

    private volatile JsapiServiceExtension jsapiService;
    private volatile NotificationParser notificationParser;

    public boolean isMock() {
        AppProperties.WxPay wx = properties.getWxpay();
        return wx.isMock() || !wx.isEnabled();
    }

    public PrepayWithRequestPaymentResponse prepay(String orderNo, String description, int totalFen,
                                                   String openid, LocalDateTime expireAt) {
        PrepayRequest request = new PrepayRequest();
        request.setAppid(properties.getWxpay().getAppId());
        request.setMchid(properties.getWxpay().getMchId());
        request.setDescription(description.length() > 127 ? description.substring(0, 127) : description);
        request.setOutTradeNo(orderNo);
        request.setNotifyUrl(properties.getWxpay().getNotifyUrl());
        request.setTimeExpire(expireAt.atZone(ZONE).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        Amount amount = new Amount();
        amount.setTotal(totalFen);
        amount.setCurrency("CNY");
        request.setAmount(amount);
        Payer payer = new Payer();
        payer.setOpenid(openid);
        request.setPayer(payer);
        return service().prepayWithRequestPayment(request);
    }

    public Transaction parseNotification(String serial, String nonce, String signature,
                                         String timestamp, String body) {
        RequestParam requestParam = new RequestParam.Builder()
                .serialNumber(serial)
                .nonce(nonce)
                .signature(signature)
                .timestamp(timestamp)
                .body(body)
                .build();
        return parser().parse(requestParam, Transaction.class);
    }

    public Transaction query(String orderNo) {
        QueryOrderByOutTradeNoRequest request = new QueryOrderByOutTradeNoRequest();
        request.setMchid(properties.getWxpay().getMchId());
        request.setOutTradeNo(orderNo);
        return service().queryOrderByOutTradeNo(request);
    }

    public void close(String orderNo) {
        CloseOrderRequest request = new CloseOrderRequest();
        request.setMchid(properties.getWxpay().getMchId());
        request.setOutTradeNo(orderNo);
        service().closeOrder(request);
    }

    /** wx.login 的 code 换 openid（服务端调用，AppSecret 不出后端）。 */
    public WxSession exchangeCode(String code) {
        AppProperties.WxPay wx = properties.getWxpay();
        if (wx.getAppId() == null || wx.getAppId().isBlank()
                || wx.getAppSecret() == null || wx.getAppSecret().isBlank()) {
            throw BizException.of(ErrorCodes.WX_PAY_CONFIG_INVALID, "未配置小程序 AppID / AppSecret");
        }
        String url = "https://api.weixin.qq.com/sns/jscode2session?appid="
                + URLEncoder.encode(wx.getAppId(), StandardCharsets.UTF_8)
                + "&secret=" + URLEncoder.encode(wx.getAppSecret(), StandardCharsets.UTF_8)
                + "&js_code=" + URLEncoder.encode(code, StandardCharsets.UTF_8)
                + "&grant_type=authorization_code";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode node = objectMapper.readTree(response.body());
            int errcode = node.path("errcode").asInt(0);
            if (errcode != 0) {
                log.warn("jscode2session 失败：errcode={} errmsg={}", errcode, node.path("errmsg").asString(""));
                throw BizException.of(ErrorCodes.WX_PAY_FAIL, "微信登录凭证无效，请重新进入小程序");
            }
            String openid = node.path("openid").asString("");
            if (openid.isBlank()) {
                throw BizException.of(ErrorCodes.WX_PAY_FAIL, "微信未返回 openid");
            }
            return new WxSession(openid, node.path("unionid").asString(null));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("jscode2session 调用失败：{}", e.getMessage());
            throw BizException.of(ErrorCodes.WX_PAY_FAIL, "微信登录服务暂时不可用");
        }
    }

    private JsapiServiceExtension service() {
        JsapiServiceExtension current = jsapiService;
        if (current == null) {
            synchronized (this) {
                if (jsapiService == null) {
                    Config config = sdkConfig.getIfAvailable();
                    if (config == null) {
                        throw BizException.of(ErrorCodes.WX_PAY_CONFIG_INVALID, "微信支付未启用");
                    }
                    jsapiService = new JsapiServiceExtension.Builder().config(config).build();
                }
                current = jsapiService;
            }
        }
        return current;
    }

    private NotificationParser parser() {
        NotificationParser current = notificationParser;
        if (current == null) {
            synchronized (this) {
                if (notificationParser == null) {
                    Config config = sdkConfig.getIfAvailable();
                    if (!(config instanceof NotificationConfig notificationConfig)) {
                        throw BizException.of(ErrorCodes.WX_PAY_CONFIG_INVALID, "微信支付回调验签未配置");
                    }
                    notificationParser = new NotificationParser(notificationConfig);
                }
                current = notificationParser;
            }
        }
        return current;
    }

    public record WxSession(String openid, String unionid) {
    }
}
