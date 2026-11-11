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
@Component("com.retry.platform.example.hook.SettlementRetryHook")
public class SettlementRetryHook implements RetryHook {

    public static final Map<String, String> localDb = new ConcurrentHashMap<>();

    @Override
    public com.retry.platform.client.hook.RetryStatus checkStatus(RetryContext context) {
        String transId = (String) context.getParams().get("transId");
        String status = localDb.getOrDefault(transId, "INIT");
        log.info("[SettlementHook] checkStatus: transId={}, localStatus={}", transId, status);
        try {
            return com.retry.platform.client.hook.RetryStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return com.retry.platform.client.hook.RetryStatus.INIT;
        }
    }

    @Override
    public QueryResult doQuery(RetryContext context) {
        String transId = (String) context.getParams().get("transId");
        log.info("[SettlementHook] doQuery: polling OTA approval system for transId={}, retryCount={}",
                transId, context.getRetryCount());

        if (context.getRetryCount() >= 2) {
            log.info("[SettlementHook] doQuery: OTA approved settlement for transId={}", transId);
            return QueryResult.success("OTA settlement approved, amount transferred");
        }

        log.warn("[SettlementHook] doQuery: settlement under review for transId={}", transId);
        return QueryResult.failure("Settlement pending approval");
    }

    @Override
    public void doCallback(RetryContext context, QueryResult result) {
        String transId = (String) context.getParams().get("transId");
        log.info("[SettlementHook] doCallback: settlement SUCCESS. transId={}", transId);
        localDb.put(transId, "SUCCESS");
        Map<String, Object> rec = BusinessController.TASK_RECORDS.get(transId);
        if (rec != null) rec.put("status", "SUCCESS");
    }
}
