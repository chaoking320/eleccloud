package com.retry.platform.example.service;

import com.retry.platform.client.annotation.RetryableTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/**
 * 库存同步业务服务 —— 接入方式：预提交模式（preSubmit = true）
 */
@Slf4j
@Service
public class InventoryBusinessService {

    @Autowired
    private RestTemplate restTemplate;

    @Value("${app.self-url:http://localhost:8082}")
    private String selfUrl;

    @RetryableTask(
            sceneType      = 12,
            idempotentKey  = "#transId",
            preSubmit      = true,
            maxRetryCount  = 3,
            retryIntervals = "5s,8s,12s",
            hookClass      = com.retry.platform.example.hook.InventoryRetryHook.class,
            throwException = true
    )
    public void syncInventory(String transId, String skuId, Integer delta) {
        log.info("[InventoryBusiness] 调用WMS库存同步接口: transId={}, sku={}, delta={}", transId, skuId, delta);

        Map<String, Object> requestBody = com.retry.platform.example.util.MapUtil.of(
            "transId", transId,
            "skuId", skuId,
            "delta", delta,
            "warehouseId", "WH_BEIJING_01"
        );

        Map response = restTemplate.postForObject(
            selfUrl + "/mock-api/warehouse/inventory/sync",
            requestBody,
            Map.class
        );

        log.info("[InventoryBusiness] WMS接口返回成功: transId={}, response={}", transId, response);
    }
}
