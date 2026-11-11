package com.retry.platform.admin.controller;

import com.retry.platform.server.entity.SceneConfig;
import com.retry.platform.server.service.SceneConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 场景配置管理控制器
 */
@RestController
@RequestMapping("/api/scene")
public class SceneConfigController {

    @Autowired
    private SceneConfigService sceneConfigService;

    @org.springframework.beans.factory.annotation.Value("${retry.admin.demo-readonly:false}")
    private boolean demoReadonly;

    /**
     * 获取场景配置列表
     */
    @GetMapping("/list")
    public Result<List<SceneConfig>> getSceneList() {
        try {
            List<SceneConfig> sceneList = sceneConfigService.getAllSceneConfigs();
            return Result.success(sceneList);
        } catch (Exception e) {
            return Result.error("获取场景列表失败: " + e.getMessage());
        }
    }

    /**
     * 获取场景配置详情
     */
    @GetMapping("/{id}")
    public Result<SceneConfig> getScene(@PathVariable Long id) {
        try {
            SceneConfig scene = sceneConfigService.getSceneConfigById(id);
            if (scene == null) {
                return Result.error("场景配置不存在");
            }
            return Result.success(scene);
        } catch (Exception e) {
            return Result.error("获取场景详情失败: " + e.getMessage());
        }
    }

    /**
     * 创建场景配置
     */
    @PostMapping
    public Result<Long> createScene(@RequestBody SceneConfig sceneConfig) {
        if (demoReadonly) {
            return Result.error("🔒 演示环境安全锁定：预设重试策略不可修改或删除，避免影响其他访客测试！");
        }
        try {
            // 验证场景类型是否已存在
            SceneConfig existingScene = sceneConfigService.getSceneConfigByType(sceneConfig.getSceneType());
            if (existingScene != null) {
                return Result.error("场景类型 " + sceneConfig.getSceneType() + " 已存在");
            }

            // 处理退避策略默认值
            if (sceneConfig.getBackoffStrategy() == null || sceneConfig.getBackoffStrategy().trim().isEmpty()) {
                sceneConfig.setBackoffStrategy("CUSTOM");
            }

            // 根据不同策略校验参数
            if ("CUSTOM".equalsIgnoreCase(sceneConfig.getBackoffStrategy())) {
                // 验证重试间隔配置
                if (!sceneConfigService.validateRetryIntervals(sceneConfig.getRetryIntervals())) {
                    return Result.error("自定义策略下，重试间隔配置格式错误，应为逗号分隔的数字");
                }
                // 设置最大重试次数为间隔数
                sceneConfig.setMaxRetryCount(parseRetryIntervals(sceneConfig.getRetryIntervals()).length);
            } else {
                // 验证 maxRetryCount 与 backoffBase
                if (sceneConfig.getMaxRetryCount() == null || sceneConfig.getMaxRetryCount() <= 0) {
                    return Result.error("非自定义策略下，最大重试次数必须大于0");
                }
                if (sceneConfig.getBackoffBase() == null || sceneConfig.getBackoffBase() <= 0) {
                    sceneConfig.setBackoffBase(1); // 默认基数1分钟
                }
            }

            Long id = sceneConfigService.createSceneConfig(sceneConfig);
            return Result.success(id);
        } catch (Exception e) {
            return Result.error("创建场景配置失败: " + e.getMessage());
        }
    }

    /**
     * 更新场景配置
     */
    @PutMapping("/{id}")
    public Result<Void> updateScene(@PathVariable Long id, @RequestBody SceneConfig sceneConfig) {
        if (demoReadonly) {
            return Result.error("🔒 演示环境安全锁定：预设重试策略不可修改或删除，避免影响其他访客测试！");
        }
        try {
            SceneConfig existingScene = sceneConfigService.getSceneConfigById(id);
            if (existingScene == null) {
                return Result.error("场景配置不存在");
            }

            // 如果仅仅是更新启用状态 (比如前端 Switch 切换，参数中 retryIntervals 为 null 且没传策略)
            if (sceneConfig.getRetryIntervals() == null && sceneConfig.getBackoffStrategy() == null && sceneConfig.getEnabled() != null) {
                boolean success = sceneConfigService.updateSceneEnabled(id, sceneConfig.checkEnabled());
                if (success) {
                    return Result.success();
                } else {
                    return Result.error("修改启用状态失败");
                }
            }

            // 处理退避策略默认值
            if (sceneConfig.getBackoffStrategy() == null || sceneConfig.getBackoffStrategy().trim().isEmpty()) {
                sceneConfig.setBackoffStrategy("CUSTOM");
            }

            sceneConfig.setId(id);

            // 根据不同策略校验参数
            if ("CUSTOM".equalsIgnoreCase(sceneConfig.getBackoffStrategy())) {
                if (!sceneConfigService.validateRetryIntervals(sceneConfig.getRetryIntervals())) {
                    return Result.error("自定义策略下，重试间隔配置格式错误，应为逗号分隔的数字");
                }
                sceneConfig.setMaxRetryCount(parseRetryIntervals(sceneConfig.getRetryIntervals()).length);
            } else {
                if (sceneConfig.getMaxRetryCount() == null || sceneConfig.getMaxRetryCount() <= 0) {
                    return Result.error("非自定义策略下，最大重试次数必须大于0");
                }
                if (sceneConfig.getBackoffBase() == null || sceneConfig.getBackoffBase() <= 0) {
                    sceneConfig.setBackoffBase(1);
                }
            }

            boolean success = sceneConfigService.updateSceneConfig(sceneConfig);
            if (success) {
                return Result.success();
            } else {
                return Result.error("更新场景配置失败");
            }
        } catch (Exception e) {
            return Result.error("更新场景配置失败: " + e.getMessage());
        }
    }

    /**
     * 删除场景配置
     */
    @DeleteMapping("/{id}")
    public Result<Void> deleteScene(@PathVariable Long id) {
        if (demoReadonly) {
            return Result.error("🔒 演示环境安全锁定：预设重试策略不可修改或删除，避免影响其他访客测试！");
        }
        try {
            SceneConfig existingScene = sceneConfigService.getSceneConfigById(id);
            if (existingScene == null) {
                return Result.error("场景配置不存在");
            }

            boolean success = sceneConfigService.deleteSceneConfig(id);
            if (success) {
                return Result.success();
            } else {
                return Result.error("删除场景配置失败");
            }
        } catch (Exception e) {
            return Result.error("删除场景配置失败: " + e.getMessage());
        }
    }

    /**
     * 解析重试间隔配置
     */
    private int[] parseRetryIntervals(String retryIntervals) {
        String[] intervals = retryIntervals.split(",");
        int[] result = new int[intervals.length];
        for (int i = 0; i < intervals.length; i++) {
            result[i] = Integer.parseInt(intervals[i].trim());
        }
        return result;
    }
}