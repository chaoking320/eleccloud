package com.retry.platform.example.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 模拟第三方外部服务 API
 *
 * <p>这些接口扮演"下游服务"的角色（支付宝、OTA平台、仓储系统等）。
 * 它们被 {@link BusinessController} 里的业务方法通过 HTTP 调用。
 *
 * <p>支持按 {@code transId} 独立设置预期失败次数，确保多用户并发演示时互不干扰。
 */
@Slf4j
@RestController
@RequestMapping("/mock-api")
public class MockExternalApiController {

    /**
     * 每个业务ID的调用次数计数器（key: transId, value: 调用次数）
     */
    private final Map<String, AtomicInteger> callCounters = new ConcurrentHashMap<>();

    /**
     * 每个业务ID独立的预期失败次数（按 transId 隔离，避免多用户并发触发时互相覆盖）
     */
    private final Map<String, Integer> transFailTimes = new ConcurrentHashMap<>();

    /**
     * 默认失败次数（未单独指定 transFailTimes 时生效）
     */
    private volatile int failTimes = 2;

    @org.springframework.beans.factory.annotation.Value("${retry.demo.lock-mock-config:false}")
    private boolean lockMockConfig;

    /**
     * 为单笔交易指定独立的目标失败次数（并发安全）
     */
    public void setFailTimesForTrans(String transId, int targetFailTimes) {
        if (transFailTimes.size() > 1000) {
            transFailTimes.clear();
            callCounters.clear();
        }
        transFailTimes.put(transId, Math.max(0, targetFailTimes));
    }

    public int getFailTimesForTrans(String transId) {
        return transFailTimes.getOrDefault(transId, failTimes);
    }

    public int getCallCount(String transId) {
        AtomicInteger c = callCounters.get(transId);
        return c != null ? c.get() : 0;
    }

    private void simulateNetworkLatency(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ================================================================
    // 支付/退款 API（模拟支付宝/微信支付接口）
    // ================================================================

    @PostMapping("/payment/refund")
    public Map<String, Object> refund(@RequestBody Map<String, Object> req) {
        simulateNetworkLatency(750);
        String transId = String.valueOf(req.get("transId"));
        int callCount = callCounters.computeIfAbsent(transId, k -> new AtomicInteger(0))
                                    .incrementAndGet();
        int targetFail = getFailTimesForTrans(transId);

        log.info("[MockPaymentAPI] refund called: transId={}, callCount={}, targetFail={}", transId, callCount, targetFail);

        if (callCount <= targetFail) {
            log.warn("[MockPaymentAPI] ❌ Simulating timeout/failure for transId={} (call #{}/{})",
                    transId, callCount, targetFail);
            throw new RuntimeException("支付宝网关连接超时（模拟），transId=" + transId);
        }

        log.info("[MockPaymentAPI] ✅ Refund accepted for transId={} (recovered after {} failures)",
                transId, targetFail);
        return com.retry.platform.example.util.MapUtil.of(
            "code", "SUCCESS",
            "transId", transId,
            "message", "退款申请已受理，预计T+1到账",
            "callCount", callCount
        );
    }

    @GetMapping("/payment/refund/status")
    public Map<String, Object> queryRefundStatus(@RequestParam String transId) {
        simulateNetworkLatency(550);
        int callCount = callCounters.getOrDefault(transId, new AtomicInteger(0)).get();
        int targetFail = getFailTimesForTrans(transId);
        boolean success = callCount > targetFail;
        return com.retry.platform.example.util.MapUtil.of(
            "transId", transId,
            "status", success ? "SUCCESS" : "PROCESSING",
            "callCount", callCount
        );
    }

    // ================================================================
    // OTA 结算 API（模拟美团/携程酒店结算接口）
    // ================================================================

    @PostMapping("/hotel/settlement")
    public Map<String, Object> settlement(@RequestBody Map<String, Object> req) {
        simulateNetworkLatency(750);
        String transId = String.valueOf(req.get("transId"));
        int callCount = callCounters.computeIfAbsent(transId, k -> new AtomicInteger(0))
                                    .incrementAndGet();
        int targetFail = getFailTimesForTrans(transId);

        log.info("[MockOtaAPI] settlement called: transId={}, callCount={}, targetFail={}", transId, callCount, targetFail);

        if (callCount <= targetFail) {
            log.warn("[MockOtaAPI] ❌ OTA gateway busy for transId={} (call #{}/{})",
                    transId, callCount, targetFail);
            throw new RuntimeException("OTA网关繁忙，请稍后重试，transId=" + transId);
        }

        log.info("[MockOtaAPI] ✅ Settlement submitted for transId={}", transId);
        return com.retry.platform.example.util.MapUtil.of(
            "code", "ACCEPTED",
            "transId", transId,
            "message", "结算申请已提交，等待OTA平台审批",
            "estimatedTime", "T+2工作日"
        );
    }

    @GetMapping("/hotel/settlement/status")
    public Map<String, Object> querySettlementStatus(@RequestParam String transId) {
        int callCount = callCounters.getOrDefault(transId, new AtomicInteger(0)).get();
        int targetFail = getFailTimesForTrans(transId);
        boolean approved = callCount > targetFail + 1;
        return com.retry.platform.example.util.MapUtil.of(
            "transId", transId,
            "approvalStatus", approved ? "APPROVED" : "PENDING",
            "callCount", callCount
        );
    }

    // ================================================================
    // 仓储库存 API（模拟WMS仓库管理系统接口）
    // ================================================================

    @PostMapping("/warehouse/inventory/sync")
    public Map<String, Object> syncInventory(@RequestBody Map<String, Object> req) {
        simulateNetworkLatency(750);
        String transId = String.valueOf(req.get("transId"));
        String skuId   = String.valueOf(req.get("skuId"));
        int callCount = callCounters.computeIfAbsent(transId, k -> new AtomicInteger(0))
                                    .incrementAndGet();
        int targetFail = getFailTimesForTrans(transId);

        log.info("[MockWmsAPI] inventory sync called: transId={}, sku={}, callCount={}, targetFail={}",
                transId, skuId, callCount, targetFail);

        if (callCount <= targetFail) {
            log.warn("[MockWmsAPI] ❌ WMS system maintenance for transId={} (call #{}/{})",
                    transId, callCount, targetFail);
            throw new RuntimeException("WMS系统维护中，库存同步失败，transId=" + transId);
        }

        log.info("[MockWmsAPI] ✅ Inventory synced for transId={}, sku={}", transId, skuId);
        return com.retry.platform.example.util.MapUtil.of(
            "code", "SUCCESS",
            "transId", transId,
            "skuId", skuId,
            "message", "库存同步成功"
        );
    }

    // ================================================================
    // 配置接口（动态调整默认失败次数）
    // ================================================================

    @GetMapping("/config")
    public Map<String, Object> getConfig() {
        return com.retry.platform.example.util.MapUtil.of(
            "failTimes", failTimes,
            "description", "默认前 failTimes 次调用会模拟失败，之后自动恢复"
        );
    }

    @PostMapping("/config")
    public Map<String, Object> setConfig(@RequestParam int failTimes) {
        if (lockMockConfig) {
            return com.retry.platform.example.util.MapUtil.of("success", false, "message", "演示环境已锁定全局 mock 配置");
        }
        this.failTimes = failTimes;
        log.info("[MockAPI] Config updated: failTimes={}", failTimes);
        return com.retry.platform.example.util.MapUtil.of("success", true, "failTimes", failTimes);
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        if (lockMockConfig) {
            return com.retry.platform.example.util.MapUtil.of("success", false, "message", "演示环境已锁定全局重置接口");
        }
        callCounters.clear();
        transFailTimes.clear();
        log.info("[MockAPI] All call counters reset");
        return com.retry.platform.example.util.MapUtil.of("success", true, "message", "外部API调用计数已重置");
    }

    // ================================================================
    // 公开演示靶子接口（供 LightPulse 状态机自动登录与 Token 拨测演示）
    // ================================================================
    private final Map<String, Long> demoAuthTokens = new ConcurrentHashMap<>();

    @PostMapping("/demo-auth/login")
    public Map<String, Object> demoAuthLogin(@RequestBody(required = false) Map<String, String> body) {
        String user = body != null ? body.get("username") : null;
        String pass = body != null ? body.get("password") : null;
        if (!"demo".equals(user) || !"demo123".equals(pass)) {
            return com.retry.platform.example.util.MapUtil.of("code", 401, "message", "演示账号固定为 demo / demo123");
        }
        if (demoAuthTokens.size() > 200) demoAuthTokens.clear();
        String token = "lp-demo-" + java.util.UUID.randomUUID().toString().substring(0, 12);
        demoAuthTokens.put(token, System.currentTimeMillis() + 300_000L);
        return com.retry.platform.example.util.MapUtil.of(
            "code", 200,
            "result", com.retry.platform.example.util.MapUtil.of("accessToken", token, "expiresIn", 300)
        );
    }

    @GetMapping("/demo-auth/orders")
    public org.springframework.http.ResponseEntity<Map<String, Object>> demoAuthOrders(
            @RequestHeader(value = "accessToken", required = false) String token) {
        Long exp = token != null ? demoAuthTokens.get(token) : null;
        if (exp == null || System.currentTimeMillis() > exp) {
            return org.springframework.http.ResponseEntity.status(401).body(
                com.retry.platform.example.util.MapUtil.of("code", 401, "message", "accessToken 缺失或已过期，需自动续签")
            );
        }
        return org.springframework.http.ResponseEntity.ok(
            com.retry.platform.example.util.MapUtil.of("code", 200, "status", "HEALTHY", "activeOrders", 12)
        );
    }
}
