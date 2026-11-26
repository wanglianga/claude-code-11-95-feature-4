package com.fishport.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 冷库模块请求 DTO */
public final class ColdRequests {

    private ColdRequests() {
    }

    /** 入库计划：来源航次可选（挂靠地磅签收后的卸货记录）；共库模式由系统按温区容量选格 */
    public record PlanBatchRequest(
            String voyageNo,
            String vesselNo,
            @NotBlank String speciesCode,
            @NotBlank String zone,
            @NotNull @Positive BigDecimal totalKg,
            @Positive int boxCount,
            Boolean sealRequired,
            Integer sealReviewMin,
            LocalDateTime holdUntil,
            String locationNo) {
    }

    public record InboundRequest(LocalDateTime at) {
    }

    public record SealReviewRequest(LocalDateTime at, String remark) {
    }

    public record UnfreezeRequest(LocalDateTime at, String remark) {
    }

    public record OrderLineRequest(
            String batchNo,
            @NotBlank String speciesCode,
            @NotBlank String requiredZone,
            Boolean allowAnyBatch,
            @NotNull @Positive BigDecimal quantityKg,
            @NotNull BigDecimal unitPriceKg) {
    }

    public record CreateOrderRequest(
            @NotBlank String buyerCode,
            @NotBlank String buyerName,
            LocalDateTime readyAt,
            @NotNull List<OrderLineRequest> lines) {
    }

    public record PaymentRequest(@NotNull @Positive BigDecimal amount, LocalDateTime at, String remark) {
    }

    /** 逐车逐箱拣货：boxNos 为空时由系统按订单行资格自动选箱 */
    public record PickRequest(
            @NotBlank String carNo,
            List<String> boxNos,
            LocalDateTime at) {
    }

    public record RejectRequest(@NotNull List<@NotBlank String> boxNos, LocalDateTime at, String reason) {
    }

    public record GateReleaseRequest(LocalDateTime at, String remark) {
    }

    public record ReturnRequest(@NotBlank String pickNo, LocalDateTime at, String reason) {
    }

    public record CancelRequest(Long lineId, BigDecimal kg, LocalDateTime at, String reason) {
    }

    public record MoveBoxRequest(@NotBlank String boxNo, @NotBlank String toLocationNo,
                                 LocalDateTime at, String reason) {
    }

    /** 停电：对指定库位生成转仓任务，deadlineMin 为冷链时限 */
    public record PowerOutageRequest(@NotBlank String locationNo, @Positive int deadlineMin,
                                     LocalDateTime at) {
    }

    public record CompleteTaskRequest(LocalDateTime at) {
    }

    /** 温度上报：超限即冻结对应批次并生成退检任务，其他批次不受影响 */
    public record TempReadingRequest(
            String locationNo,
            String batchNo,
            @NotNull BigDecimal readingC,
            @NotNull BigDecimal limitC,
            @Positive int deadlineMin,
            LocalDateTime at,
            String note) {
    }

    public record TimelineBatchInput(
            @NotBlank String key,
            String vesselNo,
            @NotBlank String speciesCode,
            @NotBlank String zone,
            @NotNull @Positive BigDecimal totalKg,
            Boolean sealRequired,
            Integer sealReviewMin,
            LocalDateTime holdUntil,
            String readyAt,
            String buyer) {
    }

    /** 两方案时序推演输入（不落库）：窗口起点、装车分钟、清场分钟 */
    public record TimelineCompareRequest(
            @NotNull LocalDateTime windowStart,
            @Positive int loadMin,
            @Positive int cleanupMin,
            @NotNull List<TimelineBatchInput> batches) {
    }
}
