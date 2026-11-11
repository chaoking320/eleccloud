package com.retry.platform.example.hook;

import com.retry.platform.client.hook.QueryResult;
import com.retry.platform.client.hook.RetryContext;
import com.retry.platform.client.hook.RetryHook;
import com.retry.platform.example.controller.BusinessController;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component("com.retry.platform.example.hook.InventoryRetryHook")
public class InventoryRetryHook implements RetryHook {

    public static final Map<String, String> localDb = new ConcurrentHashMap<>();

    @Override
    public com.retry.platform.client.hook.RetryStatus checkStatus(RetryContext context) {
        String transId = (String) context.getParams().get("transId");
        String status = localDb.getOrDefault(transId, "INIT");
        log.info("[InventoryHook] checkStatus: transId={}, localStatus={}", transId, status);
        try {
            return com.retry.platform.client.hook.RetryStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return com.retry.platform.client.hook.RetryStatus.INIT;
        }
    }

    @Override
    public QueryResult doQuery(RetryContext context) {
        String transId = (String) context.getParams().get("transId");
        String skuId = (String) context.getParams().get("skuId");
        Integer delta = (Integer) context.getParams().get("delta");
        log.info("[InventoryHook] doQuery: confirming warehouse deduction for transId={}, skuId={}, delta={}, retryCount={}",
                transId, skuId, delta, context.getRetryCount());

        if (context.getRetryCount() >= 0) {
            log.info("[InventoryHook] doQuery: warehouse confirmed deduction for transId={}", transId);
            return QueryResult.success("Inventory deducted by warehouse: transId=" + transId + ", skuId=" + skuId + ", delta=" + delta);
        }
        return QueryResult.failure("Warehouse confirmation pending");
    }

    @Override
    public void doCallback(RetryContext context, QueryResult result) {
        String transId = (String) context.getParams().get("transId");
        log.info("[InventoryHook] doCallback: inventory sync SUCCESS. transId={}", transId);
        localDb.put(transId, "SUCCESS");
        Map<String, Object> rec = BusinessController.TASK_RECORDS.get(transId);
        if (rec != null) rec.put("status", "SUCCESS");
    }
}
