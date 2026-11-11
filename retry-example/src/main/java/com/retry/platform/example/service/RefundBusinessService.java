package com.retry.platform.example.service;

import com.retry.platform.client.annotation.RetryableTask;
import com.retry.platform.example.hook.DemoRefundHook;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/**
 * 退款业务服务 —— 接入方式：注解模式（@RetryableTask）
 */
@Slf4j
@Service
public class RefundBusinessService {

    @Autowired
    private RestTemplate restTemplate;

    @Value("${app.self-url:http://localhost:8082}")
    private String selfUrl;

    @RetryableTask(
            sceneType      = 10,
            idempotentKey  = "#transId",
            maxRetryCount  = 3,
            retryIntervals = "5s,8s,12s",
            hookClass      = DemoRefundHook.class,
            throwException = true
    )
    public void refund(String transId, String orderId, Double amount) {
        log.info("[RefundBusiness] 调用支付宝退款接口: transId={}, orderId={}, amount={}", transId, orderId, amount);

        Map<String, Object> requestBody = com.retry.platform.example.util.MapUtil.of(
            "transId", transId,
            "orderId", orderId,
            "amount", amount,
            "currency", "CNY"
        );

        Map response = restTemplate.postForObject(
            selfUrl + "/mock-api/payment/refund",
            requestBody,
            Map.class
        );

        log.info("[RefundBusiness] 支付宝接口返回成功: transId={}, response={}", transId, response);
    }
}
