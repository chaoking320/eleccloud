package com.retry.platform.client.dto;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 重试任务DTO
 */
@Data
public class RetryTaskDTO implements Serializable {
    
    private static final long serialVersionUID = 1L;
    
    /**
     * 任务ID
     */
    private String taskId;
    
    /**
     * 场景类型
     */
    private Integer sceneType;
    
    /**
     * 幂等键值
     */
    private String idempotentKey;
    
    /**
     * 方法类名
     */
    private String methodClass;
    
    /**
     * 方法名
     */
    private String methodName;
    
    /**
     * 方法参数JSON
     */
    private String methodParams;
    
    /**
     * 任务状态
     */
    private String taskStatus;

    /**
     * 提交模式: POST_FAIL-失败后提交(默认), PRE_SUBMIT-执行前预注册
     */
    private String submitMode;
    
    /**
     * 重试次数
     */
    private Integer retryCount;
    
    /**
     * 最大重试次数
     */
    private Integer maxRetryCount;
    
    /**
     * 下次重试时间戳
     */
    private Long nextRetryTime;
    
    /**
     * 钩子全路径类名
     */
    private String hookClass;

    /**
     * 退避策略
     */
    private String backoffStrategy;

    /**
     * 退避基数
     */
    private Integer backoffBase;

    /**
     * 重试间隔列表(逗号分隔，CUSTOM模式使用)
     */
    private String retryIntervals;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    
    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 方法参数类型列表（逗号分隔的全限定类名）
     * 与 RetryTaskRequest.methodParamTypes 一一对应，从 DB 中读取后传递给 LocalRetryExecutor。
     */
    private String methodParamTypes;

    /**
     * 最近一次执行失败的错误信息（rollbackToPending 时写入，便于问题排查）
     */
    private String errorMsg;

    /**
     * 客户端专属延时消费队列名
     */
    private String queueName;

    /**
     * 分布式链路追踪 ID
     */
    private String traceId;

    /**
     * 随机退避抖动系数（0.0 ~ 0.9）
     */
    private Double jitterFactor;

    /**
     * 最大重试总时长（秒，0 表示不限制）
     */
    private Integer maxRetryDuration;
}
