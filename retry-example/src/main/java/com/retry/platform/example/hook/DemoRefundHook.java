package com.retry.platform.example.hook;

import com.retry.platform.client.hook.QueryResult;
import com.retry.platform.client.hook.RetryContext;
import com.retry.platform.client.hook.RetryHook;
import com.retry.platform.example.controller.BusinessController;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component("com.retry.platform.example.hook.DemoRefundHook")
public class DemoRefundHook implements RetryHook {

    @Autowired
    private RestTemplate restTemplate;

    @Value("${app.self-url:http://localhost:8082}")
    private String selfUrl;

    public static final Map<String, String> localDb = new ConcurrentHashMap<>();

    @Override
    public com.retry.platform.client.hook.RetryStatus checkStatus(RetryContext context) {
        String transId = resolveTransId(context);
        if (transId == null) {
            return com.retry.platform.client.hook.RetryStatus.INIT;
        }
        String status = localDb.getOrDefault(transId, "INIT");
        log.info("[DemoRefundHook] checkStatus: transId={}, status={}", transId, status);
        try {
            return com.retry.platform.client.hook.RetryStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return com.retry.platform.client.hook.RetryStatus.INIT;
        }
    }

    @Override
    public QueryResult doQuery(RetryContext context) {
        String transId = resolveTransId(context);
        if (transId == null) {
            return QueryResult.failure("missing transId");
        }
        log.info("[DemoRefundHook] doQuery: 查询支付宝退款状态, transId={}", transId);

        try {
            Map result = restTemplate.getForObject(
                selfUrl + "/mock-api/payment/refund/status?transId=" + transId,
                Map.class
            );
            String apiStatus = result != null ? String.valueOf(result.get("status")) : "UNKNOWN";
            log.info("[DemoRefundHook] doQuery result: transId={}, apiStatus={}", transId, apiStatus);

            if ("SUCCESS".equals(apiStatus)) {
                localDb.put(transId, "SUCCESS");
                updateDemoRecord(transId, "SUCCESS");
                return QueryResult.success("支付宝退款已成功到账");
            }
            return QueryResult.failure("支付宝处理中，等待下次查询");
        } catch (Exception e) {
            log.warn("[DemoRefundHook] doQuery failed: {}", e.getMessage());
            return QueryResult.failure("查询失败：" + e.getMessage());
        }
    }

    @Override
    public void doCallback(RetryContext context, QueryResult result) {
        String transId = resolveTransId(context);
        if (transId == null) return;
        log.info("[DemoRefundHook] doCallback: 退款成功，更新本地状态 SUCCESS. transId={}", transId);
        localDb.put(transId, "SUCCESS");
        updateDemoRecord(transId, "SUCCESS");
    }

    private String resolveTransId(RetryContext context) {
        if (context == null || context.getParams() == null) return null;
        Object val = context.getParams().get("transId");
        if (val == null) val = context.getParams().get("msgId");
        return val != null ? String.valueOf(val) : null;
    }

    private void updateDemoRecord(String transId, String status) {
        if (transId == null) return;
        Map<String, Object> rec = BusinessController.TASK_RECORDS.get(transId);
        if (rec != null) rec.put("status", status);
    }
}
