package com.retry.platform.example.controller;

import com.retry.platform.client.dto.RetryTaskDTO;
import com.retry.platform.client.standalone.StandaloneRetryTaskMapper;
import com.retry.platform.example.service.InventoryBusinessService;
import com.retry.platform.example.service.RefundBusinessService;
import com.retry.platform.example.service.SettlementBusinessService;
import com.retry.platform.example.service.TwoTierBusinessService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Demo 业务控制器
 *
 * <p>提供 4 种真实接入场景的业务触发接口、SSE 实时日志推送，以及基于真实数据库
 * (retry_task / retry_history / failed_task) 的任务流转状态查询接口。
 */
@Slf4j
@RestController
@RequestMapping("/business")
@CrossOrigin
public class BusinessController {

    @Autowired
    private RefundBusinessService refundBusinessService;

    @Autowired
    private SettlementBusinessService settlementBusinessService;

    @Autowired
    private InventoryBusinessService inventoryBusinessService;

    @Autowired
    private TwoTierBusinessService twoTierBusinessService;

    @Autowired
    private MockExternalApiController mockExternalApiController;

    @Autowired(required = false)
    private StandaloneRetryTaskMapper standaloneRetryTaskMapper;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @Value("${app.admin-url:http://localhost:8081}")
    private String adminUrl;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();

    public static final Map<String, Map<String, Object>> TASK_RECORDS = new ConcurrentHashMap<>();

    @org.springframework.scheduling.annotation.Scheduled(cron = "0 15 * * * ?")
    public void cleanupExpiredDemoData() {
        if (jdbcTemplate == null) return;
        try {
            int d1 = jdbcTemplate.update("DELETE FROM retry_history WHERE create_time < DATE_SUB(NOW(), INTERVAL 24 HOUR)");
            int d2 = jdbcTemplate.update("DELETE FROM retry_task WHERE create_time < DATE_SUB(NOW(), INTERVAL 24 HOUR)");
            int d3 = jdbcTemplate.update("DELETE FROM failed_task WHERE fail_time < DATE_SUB(NOW(), INTERVAL 24 HOUR)");
            if (d1 + d2 + d3 > 0) {
                log.info("[DemoCleanup] 自动清理 24 小时前演示记录: history={}, task={}, failed={}", d1, d2, d3);
            }
        } catch (Exception e) {
            log.debug("[DemoCleanup] skipped: {}", e.getMessage());
        }
    }

    // ================================================================
    // 演示元信息与 SSE 实时日志推送
    // ================================================================

    @GetMapping("/meta")
    public Map<String, Object> getDemoMeta() {
        return com.retry.platform.example.util.MapUtil.of(
                "adminUrl", adminUrl,
                "serverTimeMs", System.currentTimeMillis()
        );
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribe() {
        String id = UUID.randomUUID().toString();
        SseEmitter emitter = new SseEmitter(10 * 60 * 1000L);
        emitters.put(id, emitter);
        emitter.onCompletion(() -> emitters.remove(id));
        emitter.onTimeout(() -> emitters.remove(id));
        emitter.onError(e -> emitters.remove(id));
        pushEvent("connect", "✅ 已连接 ElecCloud 服务端实时事件流，点击上方场景按钮即可观测真实执行链路...");
        return emitter;
    }

    // ================================================================
    // 场景触发接口（按 transId 独立隔离失败次数，支持并发安全策略定制）
    // ================================================================

    private int sanitizeMaxRetry(Integer maxRetry) {
        if (maxRetry == null) return 3;
        return Math.max(1, Math.min(5, maxRetry));
    }

    private String sanitizeIntervals(String intervals) {
        if (intervals == null || intervals.trim().isEmpty()) {
            return "5s,8s,12s";
        }
        String[] parts = intervals.split(",");
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String raw : parts) {
            if (count >= 5) break;
            String s = raw.trim().toLowerCase();
            if (s.isEmpty()) continue;
            int sec = 5;
            try {
                if (s.endsWith("s") && !s.endsWith("ms")) {
                    sec = Integer.parseInt(s.substring(0, s.length() - 1).trim());
                } else if (s.endsWith("ms")) {
                    sec = Math.max(2, Integer.parseInt(s.substring(0, s.length() - 2).trim()) / 1000);
                } else {
                    sec = Integer.parseInt(s);
                }
            } catch (NumberFormatException ignored) {
                sec = 5;
            }
            sec = Math.max(2, Math.min(20, sec));
            if (sb.length() > 0) sb.append(',');
            sb.append(sec).append('s');
            count++;
        }
        return sb.length() > 0 ? sb.toString() : "5s,8s,12s";
    }

    /**
     * 场景1：电商退款（注解模式 + 三阶段 Hook）
     */
    @PostMapping("/trigger/refund")
    public Map<String, Object> triggerRefund(@RequestParam(defaultValue = "2") int failTimes,
                                             @RequestParam(required = false) Integer maxRetry,
                                             @RequestParam(required = false) String intervals) {
        String transId = "RFD_" + shortUUID();
        String orderId = "ORD_" + shortUUID();
        int targetFail = Math.max(0, Math.min(failTimes, 99));
        int mr = sanitizeMaxRetry(maxRetry);
        String iv = sanitizeIntervals(intervals);
        mockExternalApiController.setFailTimesForTrans(transId, targetFail);

        pushLog("[" + transId + "] 🚀 [场景1·支付宝退款] 发起真实调用 (次数=" + mr + ", 间隔=" + iv + ", 预设失败 " + targetFail + " 次)");

        Map<String, Object> rec = rec("支付宝退款 · 注解模式", transId, 10, "CUSTOM (" + iv + ")", targetFail);
        rec.put("maxRetryCount", mr);
        putRecord(transId, rec);

        long start = System.currentTimeMillis();
        com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.set(
                new com.retry.platform.client.aspect.RetryableTaskAspect.StrategyOverride(mr, iv));
        try {
            refundBusinessService.refund(transId, orderId, 100.0);
            rec.put("status", "SUCCESS");
            rec.put("costMs", System.currentTimeMillis() - start);
            pushLog("[" + transId + "] ✅ 支付宝接口首次调用即成功");
        } catch (Exception e) {
            rec.put("status", "WAIT");
            rec.put("costMs", System.currentTimeMillis() - start);
            rec.put("lastError", e.getMessage());
            pushLog("[" + transId + "] ❌ 下游返回超时：" + e.getMessage());
            pushLog("[" + transId + "] 🎯 AOP 已拦截异常并提交至 ElecCloud，等待延时调度唤醒...");
        } finally {
            com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.remove();
        }

        return resp(transId, rec);
    }

    /**
     * 场景2：酒店结算（API 手动提交模式）
     */
    @PostMapping("/trigger/settlement")
    public Map<String, Object> triggerSettlement(@RequestParam(defaultValue = "2") int failTimes,
                                                 @RequestParam(required = false) Integer maxRetry,
                                                 @RequestParam(required = false) String intervals) {
        String transId = "STL_" + shortUUID();
        int targetFail = Math.max(0, Math.min(failTimes, 99));
        int mr = sanitizeMaxRetry(maxRetry);
        String iv = sanitizeIntervals(intervals);
        mockExternalApiController.setFailTimesForTrans(transId, targetFail);

        pushLog("[" + transId + "] 🚀 [场景2·酒店结算] 发起真实调用 (API 模式, 次数=" + mr + ", 间隔=" + iv + ", 预设失败 " + targetFail + " 次)");

        Map<String, Object> rec = rec("酒店结算 · API模式", transId, 11, "CUSTOM (" + iv + ")", targetFail);
        rec.put("maxRetryCount", mr);
        putRecord(transId, rec);

        long start = System.currentTimeMillis();
        com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.set(
                new com.retry.platform.client.aspect.RetryableTaskAspect.StrategyOverride(mr, iv));
        boolean success;
        try {
            success = settlementBusinessService.settle(transId, 5000.0, "HT_MARRIOTT");
        } finally {
            com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.remove();
        }
        rec.put("costMs", System.currentTimeMillis() - start);
        if (success) {
            rec.put("status", "SUCCESS");
            pushLog("[" + transId + "] ✅ OTA接口首次调用成功");
        } else {
            rec.put("status", "WAIT");
            rec.put("lastError", "OTA网关繁忙，已由 catch 块手动提交 RetryClient");
            pushLog("[" + transId + "] ❌ OTA网关繁忙 -> catch 块手动调用 retryClient.submit() 提交重试任务");
        }

        return resp(transId, rec);
    }

    /**
     * 场景3：WMS 库存同步（PRE_SUBMIT 防崩溃预提交模式）
     */
    @PostMapping("/trigger/inventory")
    public Map<String, Object> triggerInventory(@RequestParam(defaultValue = "2") int failTimes,
                                                @RequestParam(required = false) Integer maxRetry,
                                                @RequestParam(required = false) String intervals) {
        String transId = "INV_" + shortUUID();
        int targetFail = Math.max(0, Math.min(failTimes, 99));
        int mr = sanitizeMaxRetry(maxRetry);
        String iv = sanitizeIntervals(intervals);
        mockExternalApiController.setFailTimesForTrans(transId, targetFail);

        pushLog("[" + transId + "] 🚀 [场景3·WMS库存] 发起真实调用 (PRE_SUBMIT, 次数=" + mr + ", 间隔=" + iv + ", 预设失败 " + targetFail + " 次)");
        pushLog("[" + transId + "] 🔒 PRE_SUBMIT 机制：方法执行前已先行持久化任务，防进程崩溃丢单");

        Map<String, Object> rec = rec("WMS库存 · 预提交防崩溃", transId, 12, "PRE_SUBMIT (" + iv + ")", targetFail);
        rec.put("maxRetryCount", mr);
        putRecord(transId, rec);

        long start = System.currentTimeMillis();
        com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.set(
                new com.retry.platform.client.aspect.RetryableTaskAspect.StrategyOverride(mr, iv));
        try {
            inventoryBusinessService.syncInventory(transId, "SKU_12345", 10);
            rec.put("status", "SUCCESS");
            rec.put("costMs", System.currentTimeMillis() - start);
            pushLog("[" + transId + "] ✅ WMS接口首次调用成功，AOP 自动调用 markSuccess()");
        } catch (Exception e) {
            rec.put("status", "WAIT");
            rec.put("costMs", System.currentTimeMillis() - start);
            rec.put("lastError", e.getMessage());
            pushLog("[" + transId + "] ❌ WMS系统维护中：" + e.getMessage());
            pushLog("[" + transId + "] ⏳ 任务已转为 WAIT，等待延时调度器自动唤醒重试...");
        } finally {
            com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.remove();
        }

        return resp(transId, rec);
    }

    /**
     * 场景4：短信网关（两级协同混合重试：本地 200ms 快消 + 分布式平滑升级）
     */
    @PostMapping("/trigger/two-tier")
    public Map<String, Object> triggerTwoTier(@RequestParam(defaultValue = "1") int failTimes,
                                              @RequestParam(required = false) Integer maxRetry,
                                              @RequestParam(required = false) String intervals) {
        String msgId = "SMS_" + shortUUID();
        int targetFail = Math.max(0, Math.min(failTimes, 99));
        int mr = sanitizeMaxRetry(maxRetry);
        String iv = sanitizeIntervals(intervals);
        twoTierBusinessService.resetCounter(msgId);

        pushLog("[" + msgId + "] 🚀 [场景4·双层混合重试] 开始短信发送 (次数=" + mr + ", 间隔=" + iv + ", 设定下游失败 " + targetFail + " 次)");

        Map<String, Object> rec = rec("短信网关 · 两级协同", msgId, 10, "LOCAL(2x200ms) -> REMOTE(" + iv + ")", targetFail);
        rec.put("maxRetryCount", mr);
        putRecord(msgId, rec);

        long start = System.currentTimeMillis();
        com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.set(
                new com.retry.platform.client.aspect.RetryableTaskAspect.StrategyOverride(mr, iv));
        try {
            twoTierBusinessService.sendSms(msgId, "13800138000", "您的验证码是 8888", targetFail);
            long cost = System.currentTimeMillis() - start;
            int attempts = twoTierBusinessService.getAttempts(msgId);
            rec.put("status", "SUCCESS");
            rec.put("tier", "LOCAL_RECOVERED");
            rec.put("costMs", cost);
            rec.put("localAttempts", attempts);
            pushLog("[" + msgId + "] ⚡ [本地快速恢复] 当前线程第 " + attempts + " 次尝试即成功！总耗时 " + cost + "ms，零数据库写入！");
        } catch (Exception e) {
            long cost = System.currentTimeMillis() - start;
            int attempts = twoTierBusinessService.getAttempts(msgId);
            rec.put("status", "WAIT");
            rec.put("tier", "ESCALATED_TO_SERVER");
            rec.put("costMs", cost);
            rec.put("localAttempts", attempts);
            rec.put("lastError", e.getMessage());
            pushLog("[" + msgId + "] ⚠️ [本地重试耗尽] 本地共尝试 " + attempts + " 次失败 (耗时 " + cost + "ms)");
            pushLog("[" + msgId + "] 🎯 AOP 已平滑升级为分布式持久化任务并立即释放业务线程！");
        } finally {
            com.retry.platform.client.aspect.RetryableTaskAspect.STRATEGY_OVERRIDE.remove();
        }

        return resp(msgId, rec);
    }

    // ================================================================
    // 真实数据库状态查询接口（直接查询 retry_task / retry_history / failed_task）
    // ================================================================

    @GetMapping("/task-detail")
    public Map<String, Object> getTaskDetail(@RequestParam String transId,
                                             @RequestParam(defaultValue = "10") int sceneType) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("transId", transId);
        result.put("sceneType", sceneType);
        result.put("serverTimeMs", System.currentTimeMillis());

        try {
            Map<String, Object> localRec = TASK_RECORDS.get(transId);
            if (localRec != null) {
                result.put("meta", new LinkedHashMap<>(localRec));
            }

            int apiCalls = mockExternalApiController.getCallCount(transId);
            int localAttempts = twoTierBusinessService.getAttempts(transId);
            result.put("externalCallCount", apiCalls > 0 ? apiCalls : localAttempts);

            boolean foundInDb = false;
            String taskId = null;

            // 1. 优先通过 StandaloneRetryTaskMapper 查询真实数据库任务
            if (standaloneRetryTaskMapper != null) {
                try {
                    RetryTaskDTO dto = standaloneRetryTaskMapper.selectBySceneAndIdempotentKey(sceneType, transId);
                    if (dto != null) {
                        foundInDb = true;
                        taskId = dto.getTaskId();
                        result.put("taskId", dto.getTaskId());
                        result.put("taskStatus", dto.getTaskStatus());
                        result.put("submitMode", dto.getSubmitMode());
                        result.put("retryCount", dto.getRetryCount());
                        result.put("maxRetryCount", dto.getMaxRetryCount());
                        result.put("nextRetryTime", dto.getNextRetryTime());
                        result.put("backoffStrategy", dto.getBackoffStrategy());
                        result.put("retryIntervals", dto.getRetryIntervals());
                        result.put("createTime", dto.getCreateTime() != null ? dto.getCreateTime().toString() : null);
                        result.put("updateTime", dto.getUpdateTime() != null ? dto.getUpdateTime().toString() : null);
                    }
                } catch (Exception e) {
                    log.warn("StandaloneRetryTaskMapper query error: {}", e.getMessage());
                }
            }

            // 2. 使用 JdbcTemplate 查询 retry_task / failed_task / retry_history
            if (jdbcTemplate != null) {
                try {
                    if (!foundInDb) {
                        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                                "SELECT task_id, task_status, submit_mode, retry_count, max_retry_count, next_retry_time, " +
                                        "backoff_strategy, retry_intervals, error_msg, create_time, update_time " +
                                        "FROM retry_task WHERE scene_type = ? AND idempotent_key = ? LIMIT 1",
                                sceneType, transId);
                        if (!rows.isEmpty()) {
                            Map<String, Object> row = rows.get(0);
                            foundInDb = true;
                            taskId = String.valueOf(row.get("task_id"));
                            result.put("taskId", taskId);
                            result.put("taskStatus", row.get("task_status"));
                            result.put("submitMode", row.get("submit_mode"));
                            result.put("retryCount", row.get("retry_count"));
                            result.put("maxRetryCount", row.get("max_retry_count"));
                            result.put("nextRetryTime", row.get("next_retry_time"));
                            result.put("backoffStrategy", row.get("backoff_strategy"));
                            result.put("retryIntervals", row.get("retry_intervals"));
                            result.put("errorMsg", row.get("error_msg"));
                            result.put("createTime", row.get("create_time") != null ? String.valueOf(row.get("create_time")) : null);
                            result.put("updateTime", row.get("update_time") != null ? String.valueOf(row.get("update_time")) : null);
                        }
                    } else if (taskId != null) {
                        List<Map<String, Object>> errRows = jdbcTemplate.queryForList(
                                "SELECT error_msg FROM retry_task WHERE task_id = ? LIMIT 1", taskId);
                        if (!errRows.isEmpty() && errRows.get(0).get("error_msg") != null) {
                            result.put("errorMsg", errRows.get(0).get("error_msg"));
                        }
                    }

                    if (!foundInDb) {
                        List<Map<String, Object>> failedRows = jdbcTemplate.queryForList(
                                "SELECT task_id, retry_count, fail_reason, create_time, fail_time " +
                                        "FROM failed_task WHERE scene_type = ? AND idempotent_key = ? LIMIT 1",
                                sceneType, transId);
                        if (!failedRows.isEmpty()) {
                            Map<String, Object> f = failedRows.get(0);
                            foundInDb = true;
                            taskId = String.valueOf(f.get("task_id"));
                            result.put("taskId", taskId);
                            result.put("taskStatus", "FAILED");
                            result.put("retryCount", f.get("retry_count"));
                            result.put("errorMsg", f.get("fail_reason"));
                            result.put("inFailedTable", true);
                        }
                    }

                    if (taskId != null) {
                        List<Map<String, Object>> histories = jdbcTemplate.queryForList(
                                "SELECT retry_count, execute_time, execute_result, error_message, cost_time " +
                                        "FROM retry_history WHERE task_id = ? ORDER BY id ASC",
                                taskId);
                        for (Map<String, Object> h : histories) {
                            if (h.get("execute_time") != null) {
                                h.put("execute_time", String.valueOf(h.get("execute_time")));
                            }
                        }
                        result.put("histories", histories);
                    }
                } catch (Exception e) {
                    log.warn("JdbcTemplate query retry tables skipped/error: {}", e.getMessage());
                }
            }

            result.put("inDb", foundInDb);
            result.put("adminUrl", adminUrl);
        } catch (Exception ex) {
            log.error("getTaskDetail unexpected error: transId={}", transId, ex);
            result.put("inDb", false);
            result.put("queryError", ex.getMessage());
        }
        return result;
    }

    @GetMapping("/tasks")
    public Map<String, Object> getTasks() {
        return com.retry.platform.example.util.MapUtil.of("tasks", TASK_RECORDS);
    }

    // ================================================================
    // 工具方法
    // ================================================================

    private void putRecord(String transId, Map<String, Object> rec) {
        if (TASK_RECORDS.size() > 500) {
            TASK_RECORDS.clear();
        }
        TASK_RECORDS.put(transId, rec);
    }

    private void pushLog(String msg) {
        String line = "[" + LocalTime.now().format(FMT) + "] " + msg;
        log.info("[Demo] {}", line);
        pushEvent("log", line);
    }

    private void pushEvent(String type, String data) {
        List<String> dead = new ArrayList<>();
        for (Map.Entry<String, SseEmitter> e : emitters.entrySet()) {
            try {
                e.getValue().send(SseEmitter.event().name(type).data(data));
            } catch (IOException ex) {
                dead.add(e.getKey());
            }
        }
        dead.forEach(emitters::remove);
    }

    private Map<String, Object> rec(String scene, String transId, int sceneType, String strategy, int targetFail) {
        Map<String, Object> r = new ConcurrentHashMap<>();
        r.put("scene", scene);
        r.put("sceneType", sceneType);
        r.put("transId", transId);
        r.put("strategy", strategy);
        r.put("targetFail", targetFail);
        r.put("status", "TRIGGERED");
        r.put("time", LocalTime.now().format(FMT));
        r.put("createdAtMs", System.currentTimeMillis());
        return r;
    }

    private Map<String, Object> resp(String transId, Map<String, Object> rec) {
        Map<String, Object> r = new LinkedHashMap<>(rec);
        r.put("adminUrl", adminUrl);
        return r;
    }

    private String shortUUID() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
