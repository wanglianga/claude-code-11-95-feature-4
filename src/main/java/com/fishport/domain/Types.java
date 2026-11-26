package com.fishport.domain;

/** 领域枚举汇总 */
public final class Types {

    private Types() {
    }

    /** 许可申请状态 */
    public enum ApplicationStatus { PENDING, APPROVED, REJECTED }

    /** 许可证状态 */
    public enum PermitStatus { ACTIVE, CLOSED }

    /** 航次状态机：获批 -> 离港 -> 返港 -> 卸货 -> (复称) -> 结案 */
    public enum VoyageState { APPROVED, DEPARTED, RETURNED, UNLOADING, REWEIGHING, CLOSED }

    /** 卸货记录状态 */
    public enum UnloadStatus { DECLARED, WEIGHED, DISPUTED, REWEIGHED, SIGNED }

    /** 额度账流水类型：保留 / 扣减 / 释放 / 调整 */
    public enum LedgerType { RESERVE, DEDUCT, RELEASE, ADJUST }

    /** 预约模式：固定时段 / 滚动叫号 */
    public enum ApptMode { FIXED, ROLLING }

    /** 预约状态 */
    public enum ApptStatus { BOOKED, SCHEDULED, CHECKED_IN, RESCHEDULED, DONE, CANCELLED }

    /** 争议类型：重量争议 / 混装来源不清 / 许可证过期 */
    public enum DisputeType { WEIGHT_DISPUTE, MIXED_LOAD, PERMIT_EXPIRED }

    public enum DisputeStatus { OPEN, RESOLVED }

    /** 通知类型：排定 / 改期 / 队列变化 / 叫号 */
    public enum NotificationType { SCHEDULED, RESCHEDULED, QUEUE_CHANGED, CALLED }

    public enum ReceiptStatus { REPORTED, ACKED }

    /** 航次事件类型（用于历史回放） */
    public enum VoyageEventType {
        PERMIT_ISSUED, DEPART, ARRIVE, UNLOAD_DECLARED, WEIGH_TICKET, REWEIGH_TICKET,
        SIGN, DISPUTE_RAISED, DISPUTE_RESOLVED, NOTE_ADDED, CLOSE
    }

    /** 监管回执事件类型 */
    public enum ReceiptEventType { PERMIT_ISSUED, VOYAGE_DEPARTED, VOYAGE_RETURNED, VOYAGE_CLOSED }

    // ---------------- 冷库仓储 ----------------

    /** 温区：冷藏 2℃ / 冷冻 -18℃ / 待检区 */
    public enum Zone { CHILL, FROZEN, QUARANTINE }

    /** 库位组织方式：独占（按卸货批次独占整格）/ 共库（同等级货共用、按箱码拣选） */
    public enum LocationMode { EXCLUSIVE, SHARED }

    /** 批次状态：计划入库 / 在库可售 / 冻结（温度超限或待复核） */
    public enum BatchStatus { PLANNED, IN_STORAGE, FROZEN }

    /** 箱状态：在库 / 已拣货 / 拒收待检 / 已退货 */
    public enum BoxStatus { IN_STORAGE, PICKED, REJECTED, RETURNED }

    /** 封签复核状态 */
    public enum SealStatus { PENDING, PASSED, FAILED }

    /** 库位移动原因 */
    public enum MoveReason { INBOUND, MANUAL, POWER_OUTAGE, TEMPERATURE, QUARANTINE, RETURN }

    /** 订单状态 */
    public enum OrderStatus { CREATED, PARTIALLY_PICKED, PICKED, PARTIALLY_CANCELLED, CANCELLED }

    /** 订单行状态 */
    public enum OrderLineStatus { PLANNED, PICKED, CANCELLED }

    /** 付款流水类型 */
    public enum PaymentType { PAYMENT, REFUND }

    /** 门岗放行状态 */
    public enum GateStatus { PENDING, RELEASED }

    /** 仓内任务类型：转仓 / 退检 */
    public enum TaskType { TRANSFER, RETURN_INSPECTION }

    /** 仓内任务状态 */
    public enum TaskStatus { OPEN, DONE, CANCELLED }

    /** 冷库通知类型 */
    public enum ColdNotificationType {
        BATCH_PLANNED, BATCH_INBOUND, SEAL_PASSED, BATCH_FROZEN, BATCH_UNFROZEN,
        ORDER_CREATED, ORDER_PICKED, ORDER_CANCELLED, PAYMENT, GATE_RELEASED,
        REJECTED, RETURNED, TASK_OPENED, TASK_DONE, LOCATION_MOVED
    }
}
