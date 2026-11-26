package com.fishport.web;

import com.fishport.domain.*;
import com.fishport.service.ColdStorageService;
import com.fishport.web.dto.ColdRequests;
import com.fishport.web.dto.ColdViews;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 冷库仓储：地磅签收批次 → 温区/库位 → 封签复核 → 库位移动 → 买家订单 → 付款 →
 * 逐车逐箱拣货 → 门岗放行 → 拒收待检/退货；停电转仓、温控冻结、时序推演。
 * 入库计划固定使用共库（SHARED）；独占方案仅由时序推演接口对比，仓管无需切换模式。
 */
@Tag(name = "冷库仓储", description = "温区库位、批次箱码、封签复核、订单付款、分车门岗、拒收退货、停电转仓、温控冻结")
@RestController
@RequestMapping("/api/cold")
public class ColdController {

    private final ColdStorageService cold;

    public ColdController(ColdStorageService cold) {
        this.cold = cold;
    }

    // ---------------- 库位 / 批次 / 封签 ----------------

    @Operation(summary = "库位占用一览（温区、容量、已占、可售箱数）")
    @GetMapping("/locations")
    public List<ColdViews.LocationView> locations() {
        return cold.locations();
    }

    @Operation(summary = "入库计划（共库自动选格；容量不足判不可行，不虚构备用冷库）")
    @PostMapping("/batches")
    public ColdBatch planBatch(@Valid @RequestBody ColdRequests.PlanBatchRequest req) {
        return cold.planBatch(req);
    }

    @Operation(summary = "实际入库：取得库位确认后逐箱生成箱码并留 INBOUND 移动单")
    @PostMapping("/batches/{batchNo}/inbound")
    public ColdBatch inbound(@PathVariable String batchNo,
                             @RequestBody(required = false) ColdRequests.InboundRequest req,
                             Authentication auth) {
        return cold.inbound(batchNo, req != null ? req.at() : null, auth.getName());
    }

    @Operation(summary = "封签复核完成（复核期内该批次箱不可拣，不影响同库位其他来源批次）")
    @PostMapping("/batches/{batchNo}/seal-review")
    public SealReview sealReview(@PathVariable String batchNo,
                                 @RequestBody(required = false) ColdRequests.SealReviewRequest req,
                                 Authentication auth) {
        return cold.completeSealReview(batchNo, req != null ? req.at() : null, auth.getName(),
                req != null ? req.remark() : null);
    }

    @Operation(summary = "退检合格后人工解冻批次")
    @PostMapping("/batches/{batchNo}/unfreeze")
    public ColdBatch unfreeze(@PathVariable String batchNo,
                              @RequestBody(required = false) ColdRequests.UnfreezeRequest req) {
        return cold.unfreeze(batchNo, req != null ? req.at() : null, req != null ? req.remark() : null);
    }

    @Operation(summary = "批次列表（含封签状态、可拣量、箱码）")
    @GetMapping("/batches")
    public List<ColdViews.BatchView> batches() {
        return cold.batches();
    }

    @Operation(summary = "批次详情")
    @GetMapping("/batches/{batchNo}")
    public ColdViews.BatchView batch(@PathVariable String batchNo) {
        return cold.batchView(batchNo);
    }

    @Operation(summary = "批次库位移动履历（只追加，原提货记录不改写）")
    @GetMapping("/batches/{batchNo}/moves")
    public List<LocationMove> moves(@PathVariable String batchNo) {
        return cold.movesOfBatch(batchNo);
    }

    // ---------------- 订单 / 付款 / 拣货 / 门岗 ----------------

    @Operation(summary = "建立买家订单（指定批次或 allowAnyBatch 同温区同物种任一批次）")
    @PostMapping("/orders")
    public BuyerOrder createOrder(@Valid @RequestBody ColdRequests.CreateOrderRequest req) {
        return cold.createOrder(req);
    }

    @Operation(summary = "订单列表")
    @GetMapping("/orders")
    public List<ColdViews.OrderView> orders() {
        return cold.orders();
    }

    @Operation(summary = "订单详情（余量、付款充足性、第二车资格、最新批次交付承诺）")
    @GetMapping("/orders/{orderNo}")
    public ColdViews.OrderView order(@PathVariable String orderNo) {
        return cold.orderView(orderNo);
    }

    @Operation(summary = "登记付款（门岗按累计净付款校验放行货值）")
    @PostMapping("/orders/{orderNo}/payments")
    public Payment pay(@PathVariable String orderNo,
                       @Valid @RequestBody ColdRequests.PaymentRequest req,
                       Authentication auth) {
        return cold.pay(orderNo, req.amount(), req.at(), auth.getName(), req.remark());
    }

    @Operation(summary = "逐车逐箱拣货（boxNos 为空自动选箱；封签复核中/冻结批次箱拒绝拣货）")
    @PostMapping("/orders/{orderNo}/picks")
    public List<OutboundPick> pick(@PathVariable String orderNo,
                                   @Valid @RequestBody ColdRequests.PickRequest req,
                                   Authentication auth) {
        return cold.pick(orderNo, req.carNo(), req.boxNos(), req.at(), auth.getName());
    }

    @Operation(summary = "拒收箱进待检区并保留来源；原拣货记录不改写，订单剩余量重开")
    @PostMapping("/orders/{orderNo}/rejects")
    public List<ColdBox> reject(@PathVariable String orderNo,
                                @Valid @RequestBody ColdRequests.RejectRequest req,
                                Authentication auth) {
        return cold.reject(orderNo, req.boxNos(), req.at(), auth.getName(), req.reason());
    }

    @Operation(summary = "门岗放行车辆（校验付款足额与本车拣货箱）")
    @PostMapping("/orders/{orderNo}/cars/{carNo}/gate-release")
    public GateRelease gateRelease(@PathVariable String orderNo, @PathVariable String carNo,
                                   @RequestBody(required = false) ColdRequests.GateReleaseRequest req,
                                   Authentication auth) {
        return cold.gateRelease(orderNo, carNo, req != null ? req.at() : null, auth.getName(),
                req != null ? req.remark() : null);
    }

    @Operation(summary = "退货：已出库箱退回待检区并退款，原提货记录保留")
    @PostMapping("/returns")
    public OrderReturn returnBox(@Valid @RequestBody ColdRequests.ReturnRequest req, Authentication auth) {
        return cold.returnBox(req.pickNo(), req.at(), auth.getName(), req.reason());
    }

    @Operation(summary = "订单（部分）取消：仅作用于尚未拣货的剩余量")
    @PostMapping("/orders/{orderNo}/cancel")
    public BuyerOrder cancel(@PathVariable String orderNo,
                             @Valid @RequestBody ColdRequests.CancelRequest req) {
        return cold.cancel(orderNo, req.lineId(), req.kg(), req.at(), req.reason());
    }

    @Operation(summary = "人工库位移动（如待检合格回库，回库箱恢复可售）")
    @PostMapping("/box-moves")
    public LocationMove moveBox(@Valid @RequestBody ColdRequests.MoveBoxRequest req, Authentication auth) {
        return cold.moveBox(req, auth.getName());
    }

    // ---------------- 停电 / 温控 / 任务 ----------------

    @Operation(summary = "停电上报：对库位在库批次生成带冷链时限的转仓任务，无兼容库位则判不可行")
    @PostMapping("/power-outage")
    public List<WarehouseTask> powerOutage(@Valid @RequestBody ColdRequests.PowerOutageRequest req) {
        return cold.powerOutage(req.locationNo(), req.deadlineMin(), req.at(), "SYSTEM");
    }

    @Operation(summary = "仓内任务列表（转仓/退检，含冷链时限与违约标记）")
    @GetMapping("/tasks")
    public List<ColdViews.TaskView> tasks() {
        return cold.tasks();
    }

    @Operation(summary = "完成转仓/退检任务：逐箱留移动单，超出 deadline 标记冷链违约")
    @PostMapping("/tasks/{taskNo}/complete")
    public WarehouseTask completeTask(@PathVariable String taskNo,
                                      @RequestBody(required = false) ColdRequests.CompleteTaskRequest req,
                                      Authentication auth) {
        return cold.completeTask(taskNo, req != null ? req.at() : null, auth.getName());
    }

    @Operation(summary = "温度上报：超限只冻结对应批次并生成退检任务，其他来源批次继续可售")
    @PostMapping("/temp-readings")
    public TempReading tempReading(@Valid @RequestBody ColdRequests.TempReadingRequest req) {
        return cold.tempReading(req);
    }

    @Operation(summary = "冷库通知（批次/订单/任务/门岗事件）")
    @GetMapping("/notifications")
    public List<ColdViews.NotificationView> notifications() {
        return cold.notifications();
    }

    // ---------------- 两方案时序推演 ----------------

    @Operation(summary = "同一输入下共库（实现方案）与独占（验证方案）时序推演对比，不落库")
    @PostMapping("/timeline/compare")
    public ColdViews.TimelineComparison compare(@Valid @RequestBody ColdRequests.TimelineCompareRequest req) {
        return cold.compare(req);
    }
}
