package com.fishport.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 冷库模块只读视图（接口返回结构） */
public final class ColdViews {

    private ColdViews() {
    }

    /** 库位占用视图 */
    public record LocationView(String locationNo, String name, String zone, BigDecimal tempC,
                               BigDecimal capacityKg, BigDecimal usedKg, BigDecimal availableKg,
                               int boxCount, boolean unlimited) {
    }

    /** 箱码视图 */
    public record BoxView(String boxNo, String batchNo, String locationNo, BigDecimal weightKg,
                          String status, Long pickedOrderId) {
    }

    /** 批次视图：availableKg 为当前可拣（在库、未冻结、封签通过）重量 */
    public record BatchView(String batchNo, String vesselNo, String voyageNo, String speciesCode,
                            String zone, BigDecimal requiredTempC, String status,
                            boolean sealRequired, String sealStatus, LocalDateTime sealReadyAt,
                            BigDecimal totalKg, BigDecimal availableKg, BigDecimal pickedKg,
                            LocalDateTime inboundAt, LocalDateTime holdUntil,
                            List<BoxView> boxes) {
    }

    public record LineView(Long lineId, String batchNo, String speciesCode, String requiredZone,
                           boolean allowAnyBatch, BigDecimal quantityKg, BigDecimal unitPriceKg,
                           BigDecimal pickedKg, BigDecimal remainingKg, String status,
                           BigDecimal availableStockKg, String promise) {
    }

    public record PaymentView(Long id, String entryType, BigDecimal amount, LocalDateTime paidAt,
                              String remark) {
    }

    public record PickView(String pickNo, String orderNo, String carNo, String boxNo, String batchNo,
                           BigDecimal weightKg, LocalDateTime pickedAt, boolean gateReleased,
                           String actor) {
    }

    public record ReturnView(Long id, String pickNo, String boxNo, String locationNo,
                             BigDecimal refundAmount, String reason, LocalDateTime returnedAt) {
    }

    /** 订单视图：首车出库后 remainingKg / 第二车资格立即重算 */
    public record OrderView(String orderNo, String buyerCode, String buyerName, String status,
                            LocalDateTime readyAt, BigDecimal totalKg, BigDecimal pickedKg,
                            BigDecimal cancelledKg, BigDecimal remainingKg,
                            BigDecimal payableAmount, BigDecimal paidNet, boolean paymentSufficient,
                            boolean secondCarEligible, String promise,
                            List<LineView> lines, List<PaymentView> payments,
                            List<PickView> picks, List<ReturnView> returns) {
    }

    public record TaskView(String taskNo, String taskType, String status, String reason,
                           String batchNo, String fromLocationNo, String toLocationNo,
                           LocalDateTime deadlineAt, LocalDateTime completedAt,
                           boolean coldChainBreached, boolean feasible, String detail) {
    }

    public record TimelineStep(String at, String action, String detail) {
    }

    /** 同一输入下两种库位组织的时序推演结果 */
    public record TimelineModeResult(String mode, boolean feasible, String infeasibleReason,
                                     List<TimelineStep> steps,
                                     LocalDateTime buyerXReceivesAt, Integer vesselAWaitMin,
                                     String responsibilityNote) {
    }

    public record TimelineComparison(String implementedMode, LocalDateTime sceneStart,
                                     TimelineModeResult shared, TimelineModeResult exclusive) {
    }

    public record NotificationView(Long id, String type, String message, Long batchId, Long orderId,
                                   LocalDateTime createdAt) {
    }
}
