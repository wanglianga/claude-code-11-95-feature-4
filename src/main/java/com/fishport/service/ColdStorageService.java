package com.fishport.service;

import com.fishport.domain.*;
import com.fishport.repo.*;
import com.fishport.web.dto.ColdRequests;
import com.fishport.web.dto.ColdViews;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 冷库仓储核心服务：地磅签收批次 → 温区匹配 → 共库入库（实现方选定 SHARED）→ 封签复核 →
 * 库位移动留痕 → 买家订单 → 付款 → 逐车逐箱拣货 → 门岗放行 → 拒收待检/退货；
 * 停电转仓、订单部分取消、温度超限冻结均只追加记录，不改写原提货记录。
 * 独占（EXCLUSIVE）方案不落库，由时序推演接口按同一输入重算并列出时序代价。
 */
@Service
public class ColdStorageService {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final ColdLocationRepository locationRepo;
    private final ColdBatchRepository batchRepo;
    private final ColdBoxRepository boxRepo;
    private final SealReviewRepository sealRepo;
    private final LocationMoveRepository moveRepo;
    private final BuyerOrderRepository orderRepo;
    private final BuyerOrderLineRepository lineRepo;
    private final PaymentRepository paymentRepo;
    private final OutboundPickRepository pickRepo;
    private final GateReleaseRepository gateRepo;
    private final OrderReturnRepository returnRepo;
    private final WarehouseTaskRepository taskRepo;
    private final TempReadingRepository readingRepo;
    private final ColdNotificationRepository notifyRepo;
    private final VoyageRepository voyageRepo;
    private final VesselRepository vesselRepo;

    public ColdStorageService(ColdLocationRepository locationRepo, ColdBatchRepository batchRepo,
                              ColdBoxRepository boxRepo, SealReviewRepository sealRepo,
                              LocationMoveRepository moveRepo, BuyerOrderRepository orderRepo,
                              BuyerOrderLineRepository lineRepo, PaymentRepository paymentRepo,
                              OutboundPickRepository pickRepo, GateReleaseRepository gateRepo,
                              OrderReturnRepository returnRepo, WarehouseTaskRepository taskRepo,
                              TempReadingRepository readingRepo, ColdNotificationRepository notifyRepo,
                              VoyageRepository voyageRepo, VesselRepository vesselRepo) {
        this.locationRepo = locationRepo;
        this.batchRepo = batchRepo;
        this.boxRepo = boxRepo;
        this.sealRepo = sealRepo;
        this.moveRepo = moveRepo;
        this.orderRepo = orderRepo;
        this.lineRepo = lineRepo;
        this.paymentRepo = paymentRepo;
        this.pickRepo = pickRepo;
        this.gateRepo = gateRepo;
        this.returnRepo = returnRepo;
        this.taskRepo = taskRepo;
        this.readingRepo = readingRepo;
        this.notifyRepo = notifyRepo;
        this.voyageRepo = voyageRepo;
        this.vesselRepo = vesselRepo;
    }

    // ================= 入库计划与入库 =================

    /** 入库计划：共库模式按温区容量自动选格；容量不足直接判不可行，不虚构备用冷库 */
    @Transactional
    public ColdBatch planBatch(ColdRequests.PlanBatchRequest req) {
        Types.Zone zone;
        try {
            zone = Types.Zone.valueOf(req.zone());
        } catch (RuntimeException e) {
            throw BizException.badRequest("未知温区: " + req.zone());
        }
        if (zone == Types.Zone.QUARANTINE) {
            throw BizException.badRequest("待检区不能作为入库目标温区");
        }
        Long voyageId = null;
        String vesselNo = req.vesselNo();
        if (req.voyageNo() != null && !req.voyageNo().isBlank()) {
            Voyage voyage = voyageRepo.findByVoyageNo(req.voyageNo())
                    .orElseThrow(() -> BizException.notFound("航次不存在: " + req.voyageNo()));
            voyageId = voyage.getId();
            if (vesselNo == null || vesselNo.isBlank()) {
                vesselNo = vesselRepo.findById(voyage.getVesselId()).map(Vessel::getVesselNo).orElse(null);
            }
        }
        int boxCount = req.boxCount() > 0 ? req.boxCount() : 1;
        boolean sealRequired = req.sealRequired() == null || req.sealRequired();
        int sealMin = req.sealReviewMin() != null ? req.sealReviewMin() : 0;
        if (sealRequired && sealMin == 0) {
            sealMin = 30; // 需封签复核默认 30 分钟
        }

        List<ColdLocation> candidates = locationRepo.lockByIds(
                locationRepo.findByZoneAndActiveTrue(zone).stream().map(ColdLocation::getId).toList());
        ColdLocation target;
        if (req.locationNo() != null && !req.locationNo().isBlank()) {
            target = locationRepo.findByLocationNo(req.locationNo())
                    .orElseThrow(() -> BizException.notFound("库位不存在: " + req.locationNo()));
            if (target.getZone() != zone) {
                throw BizException.unprocessable("ZONE_MISMATCH",
                        "库位 " + target.getLocationNo() + " 温区 " + target.getZone() + " 不满足批次要求 " + zone);
            }
            ensureCapacity(target, req.totalKg(), null);
        } else {
            target = candidates.stream()
                    .filter(l -> fits(l, req.totalKg(), null))
                    .min(Comparator.comparing(ColdLocation::getId))
                    .orElseThrow(() -> BizException.unprocessable("COLD_STORAGE_FULL",
                            "温区 " + zone + " 无可用库位容纳 " + req.totalKg() + "kg，不存在备用冷库，入库计划不可行"));
        }

        ColdBatch batch = new ColdBatch();
        batch.setBatchNo("B-" + shortId());
        batch.setVoyageId(voyageId);
        batch.setVesselNo(vesselNo);
        batch.setSpeciesCode(req.speciesCode());
        batch.setZone(zone);
        batch.setRequiredTempC(target.getTempC());
        batch.setTotalKg(req.totalKg());
        batch.setBoxCount(boxCount);
        batch.setSealRequired(sealRequired);
        batch.setSealReviewMin(sealMin);
        batch.setHoldUntil(req.holdUntil());
        batch.setStatus(Types.BatchStatus.PLANNED);
        batch.setPlannedLocationId(target.getId());
        batchRepo.save(batch);

        SealReview review = new SealReview();
        review.setBatchId(batch.getId());
        review.setRequired(sealRequired);
        review.setRequestedAt(LocalDateTime.now());
        review.setStatus(sealRequired ? Types.SealStatus.PENDING : Types.SealStatus.PASSED);
        if (!sealRequired) {
            review.setCompletedAt(LocalDateTime.now());
            review.setReviewer("SYSTEM");
            review.setRemark("无需封签复核，入库即通过");
        }
        sealRepo.save(review);
        notify(Types.ColdNotificationType.BATCH_PLANNED,
                "批次 " + batch.getBatchNo() + "（" + vesselNo + " " + req.speciesCode() + " " + req.totalKg()
                        + "kg）已排定共库库位 " + target.getLocationNo() + (sealRequired ? "，需封签复核 " + sealMin + " 分钟" : ""),
                batch.getId(), null);
        return batch;
    }

    /** 实际入库：只有取得库位确认后才卸货；逐箱生成箱码并追加 INBOUND 移动单 */
    @Transactional
    public ColdBatch inbound(String batchNo, LocalDateTime at, String actor) {
        ColdBatch batch = batchRepo.lockByBatchNo(batchNo)
                .orElseThrow(() -> BizException.notFound("批次不存在: " + batchNo));
        if (batch.getStatus() != Types.BatchStatus.PLANNED) {
            throw BizException.conflict("BAD_STATE", "批次状态 " + batch.getStatus() + " 不得入库");
        }
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        ColdLocation target = locationRepo.lockByIds(List.of(batch.getPlannedLocationId())).get(0);
        ensureCapacity(target, batch.getTotalKg(), null);

        BigDecimal perBox = batch.getTotalKg().divide(BigDecimal.valueOf(batch.getBoxCount()), 2, RoundingMode.HALF_UP);
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < batch.getBoxCount(); i++) {
            BigDecimal weight = (i == batch.getBoxCount() - 1)
                    ? batch.getTotalKg().subtract(allocated) : perBox;
            allocated = allocated.add(weight);
            ColdBox box = new ColdBox();
            box.setBoxNo(batch.getBatchNo() + "-B" + String.format("%02d", i + 1));
            box.setBatchId(batch.getId());
            box.setLocationId(target.getId());
            box.setWeightKg(weight);
            box.setStatus(Types.BoxStatus.IN_STORAGE);
            boxRepo.save(box);
            recordMove(box, null, target.getId(), Types.MoveReason.INBOUND, null, now, actor);
        }
        batch.setStatus(Types.BatchStatus.IN_STORAGE);
        batch.setInboundAt(now);
        batchRepo.save(batch);

        SealReview review = sealRepo.findByBatchId(batch.getId()).orElseThrow();
        if (!review.getRequired()) {
            review.setStatus(Types.SealStatus.PASSED);
            review.setCompletedAt(now);
            review.setReviewer("SYSTEM");
            sealRepo.save(review);
        }
        notify(Types.ColdNotificationType.BATCH_INBOUND,
                "批次 " + batch.getBatchNo() + " 于 " + now.format(HM) + " 入库 " + target.getLocationNo()
                        + "，共 " + batch.getBoxCount() + " 箱 " + batch.getTotalKg() + "kg",
                batch.getId(), null);
        return batch;
    }

    /** 封签复核完成：复核期内该批次箱不可被共享库位策略拣出 */
    @Transactional
    public SealReview completeSealReview(String batchNo, LocalDateTime at, String actor, String remark) {
        ColdBatch batch = batchRepo.lockByBatchNo(batchNo)
                .orElseThrow(() -> BizException.notFound("批次不存在: " + batchNo));
        SealReview review = sealRepo.findByBatchId(batch.getId())
                .orElseThrow(() -> BizException.unprocessable("SEAL_NOT_REQUIRED", "批次无封签复核记录"));
        if (!review.getRequired()) {
            return review;
        }
        if (review.getStatus() != Types.SealStatus.PENDING) {
            return review; // 幂等
        }
        review.setStatus(Types.SealStatus.PASSED);
        review.setCompletedAt(at != null ? at : LocalDateTime.now());
        review.setReviewer(actor);
        review.setRemark(remark);
        sealRepo.save(review);
        notify(Types.ColdNotificationType.SEAL_PASSED,
                "批次 " + batchNo + " 封签复核通过，箱码转为可拣（仅本批次，不影响同库位其他来源批次）",
                batch.getId(), null);
        return review;
    }

    /** 温度超限处置后人工解冻（退检合格） */
    @Transactional
    public ColdBatch unfreeze(String batchNo, LocalDateTime at, String remark) {
        ColdBatch batch = batchRepo.lockByBatchNo(batchNo)
                .orElseThrow(() -> BizException.notFound("批次不存在: " + batchNo));
        if (batch.getStatus() != Types.BatchStatus.FROZEN) {
            throw BizException.conflict("BAD_STATE", "批次状态 " + batch.getStatus() + " 无需解冻");
        }
        batch.setStatus(Types.BatchStatus.IN_STORAGE);
        batchRepo.save(batch);
        notify(Types.ColdNotificationType.BATCH_UNFROZEN,
                "批次 " + batchNo + " 解除冻结恢复可售：" + (remark != null ? remark : "退检合格"),
                batch.getId(), null);
        return batch;
    }

    // ================= 买家订单与付款 =================

    @Transactional
    public BuyerOrder createOrder(ColdRequests.CreateOrderRequest req) {
        BuyerOrder order = new BuyerOrder();
        order.setOrderNo("ORD-" + shortId());
        order.setBuyerCode(req.buyerCode());
        order.setBuyerName(req.buyerName());
        order.setReadyAt(req.readyAt());
        BigDecimal total = BigDecimal.ZERO;
        orderRepo.save(order);
        for (ColdRequests.OrderLineRequest lr : req.lines()) {
            Types.Zone zone;
            try {
                zone = Types.Zone.valueOf(lr.requiredZone());
            } catch (RuntimeException e) {
                throw BizException.badRequest("未知温区: " + lr.requiredZone());
            }
            BuyerOrderLine line = new BuyerOrderLine();
            line.setOrderId(order.getId());
            line.setSpeciesCode(lr.speciesCode());
            line.setRequiredZone(zone);
            line.setQuantityKg(lr.quantityKg());
            line.setUnitPriceKg(lr.unitPriceKg() != null ? lr.unitPriceKg() : BigDecimal.ZERO);
            boolean any = Boolean.TRUE.equals(lr.allowAnyBatch());
            line.setAllowAnyBatch(any);
            if (lr.batchNo() != null && !lr.batchNo().isBlank()) {
                ColdBatch b = batchRepo.findByBatchNo(lr.batchNo())
                        .orElseThrow(() -> BizException.notFound("批次不存在: " + lr.batchNo()));
                if (b.getZone() != zone || !b.getSpeciesCode().equals(lr.speciesCode())) {
                    throw BizException.unprocessable("LINE_MISMATCH",
                            "批次 " + lr.batchNo() + " 与订单行温区/物种不匹配");
                }
                line.setBatchId(b.getId());
                line.setAllowAnyBatch(false);
            } else if (!any) {
                throw BizException.badRequest("订单行必须指定 batchNo 或显式 allowAnyBatch=true");
            }
            lineRepo.save(line);
            total = total.add(lr.quantityKg());
        }
        order.setTotalKg(total);
        orderRepo.save(order);
        notify(Types.ColdNotificationType.ORDER_CREATED,
                "买家 " + req.buyerCode() + " 订单 " + order.getOrderNo() + " 已建立，合计 " + total + "kg",
                null, order.getId());
        return order;
    }

    @Transactional
    public Payment pay(String orderNo, BigDecimal amount, LocalDateTime at, String actor, String remark) {
        BuyerOrder order = lockOrder(orderNo);
        if (amount == null || amount.signum() <= 0) {
            throw BizException.badRequest("付款金额必须为正");
        }
        Payment p = new Payment();
        p.setOrderId(order.getId());
        p.setEntryType(Types.PaymentType.PAYMENT);
        p.setAmount(amount);
        p.setPaidAt(at != null ? at : LocalDateTime.now());
        p.setActor(actor);
        p.setRemark(remark);
        paymentRepo.save(p);
        notify(Types.ColdNotificationType.PAYMENT,
                "订单 " + orderNo + " 收款 " + amount + " 元（" + (remark != null ? remark : "货款") + "）",
                null, order.getId());
        return p;
    }

    // ================= 逐车逐箱拣货 =================

    @Transactional
    public List<OutboundPick> pick(String orderNo, String carNo, List<String> boxNos,
                                   LocalDateTime at, String actor) {
        BuyerOrder order = lockOrder(orderNo);
        if (order.getStatus() == Types.OrderStatus.CANCELLED) {
            throw BizException.conflict("ORDER_CANCELLED", "订单已取消，不能拣货");
        }
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        if (order.getReadyAt() != null && now.isBefore(order.getReadyAt())) {
            throw BizException.conflict("NOT_READY",
                    "买家最早提货时刻 " + order.getReadyAt().format(HM) + "，当前 " + now.format(HM) + " 不能拣货");
        }
        List<BuyerOrderLine> lines = lineRepo.findByOrderId(order.getId());
        List<OutboundPick> result = new ArrayList<>();

        if (boxNos != null && !boxNos.isEmpty()) {
            for (String boxNo : boxNos) {
                ColdBox box = boxRepo.findByBoxNo(boxNo)
                        .orElseThrow(() -> BizException.notFound("箱码不存在: " + boxNo));
                ColdBatch batch = batchRepo.lockById(box.getBatchId()).orElseThrow();
                requirePickable(batch);
                if (box.getStatus() != Types.BoxStatus.IN_STORAGE) {
                    throw BizException.conflict("BOX_NOT_AVAILABLE",
                            "箱 " + boxNo + " 状态 " + box.getStatus() + "，不能拣货");
                }
                BuyerOrderLine line = matchLine(lines, batch);
                requireLineOpen(line);
                result.add(doPick(order, line, box, batch, carNo, now, actor));
            }
        } else {
            for (BuyerOrderLine line : lines.stream().sorted(Comparator.comparing(BuyerOrderLine::getId)).toList()) {
                if (line.getStatus() != Types.OrderLineStatus.PLANNED) {
                    continue;
                }
                BigDecimal remaining = line.getQuantityKg().subtract(line.getPickedKg());
                List<ColdBox> candidates = candidateBoxes(line).stream()
                        .sorted(Comparator.comparing(ColdBox::getId)).toList();
                BigDecimal filled = BigDecimal.ZERO;
                for (ColdBox box : candidates) {
                    if (filled.compareTo(remaining) >= 0) {
                        break;
                    }
                    ColdBatch batch = batchRepo.lockById(box.getBatchId()).orElseThrow();
                    // 共库自动选箱：封签复核中/冻结的来源批次整批跳过，转选其他可售批次（A 待复核不连累 B）
                    if (!pickable(batch)) {
                        continue;
                    }
                    result.add(doPick(order, line, box, batch, carNo, now, actor));
                    filled = filled.add(box.getWeightKg());
                }
                if (filled.signum() == 0) {
                    ColdBatch first = candidates.isEmpty() ? null
                            : batchRepo.findById(candidates.get(0).getBatchId()).orElse(null);
                    if (first != null && first.getStatus() == Types.BatchStatus.FROZEN) {
                        throw BizException.conflict("BATCH_FROZEN",
                                "订单行 " + line.getId() + " 指定/匹配批次 " + first.getBatchNo() + " 已冻结，不能拣货");
                    }
                    if (first != null && sealRepo.findByBatchId(first.getId())
                            .filter(r -> r.getRequired() && r.getStatus() == Types.SealStatus.PENDING).isPresent()) {
                        throw BizException.conflict("SEAL_REVIEW_PENDING",
                                "订单行 " + line.getId() + " 匹配批次 " + first.getBatchNo() + " 封签复核中，不能拣货");
                    }
                    throw BizException.conflict("NO_PICKABLE_STOCK",
                            "订单行 " + line.getId() + " 当前无封签通过且未冻结的可拣箱");
                }
            }
        }
        refreshOrderStatus(order);
        if (!result.isEmpty()) {
            notify(Types.ColdNotificationType.ORDER_PICKED,
                    "订单 " + orderNo + " 车辆 " + carNo + " 拣货 " + result.size() + " 箱，冷库余量与后续车辆资格已重算",
                    null, order.getId());
        }
        return result;
    }

    private OutboundPick doPick(BuyerOrder order, BuyerOrderLine line, ColdBox box, ColdBatch batch,
                                String carNo, LocalDateTime at, String actor) {
        OutboundPick pick = new OutboundPick();
        pick.setPickNo("PICK-" + shortId());
        pick.setOrderId(order.getId());
        pick.setLineId(line.getId());
        pick.setBoxId(box.getId());
        pick.setBatchId(batch.getId());
        pick.setCarNo(carNo);
        pick.setPickedAt(at);
        pick.setActor(actor);
        pickRepo.save(pick);

        box.setStatus(Types.BoxStatus.PICKED);
        box.setPickedOrderId(order.getId());
        boxRepo.save(box);

        line.setPickedKg(line.getPickedKg().add(box.getWeightKg()));
        if (line.getPickedKg().compareTo(line.getQuantityKg()) >= 0) {
            line.setStatus(Types.OrderLineStatus.PICKED);
        }
        lineRepo.save(line);

        order.setPickedKg(order.getPickedKg().add(box.getWeightKg()));
        orderRepo.save(order);
        return pick;
    }

    /** 拒收：箱进待检区并保留来源；原拣货行保持不变，订单行剩余量重新放开 */
    @Transactional
    public List<ColdBox> reject(String orderNo, List<String> boxNos, LocalDateTime at, String actor, String reason) {
        BuyerOrder order = lockOrder(orderNo);
        ColdLocation quarantine = locationRepo.findByZoneAndActiveTrue(Types.Zone.QUARANTINE).stream()
                .findFirst().orElseThrow(() -> BizException.unprocessable("NO_QUARANTINE", "待检区未配置"));
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        List<ColdBox> result = new ArrayList<>();
        for (String boxNo : boxNos) {
            ColdBox box = boxRepo.findByBoxNo(boxNo)
                    .orElseThrow(() -> BizException.notFound("箱码不存在: " + boxNo));
            if (!order.getId().equals(box.getPickedOrderId()) || box.getStatus() != Types.BoxStatus.PICKED) {
                throw BizException.conflict("BOX_NOT_REJECTABLE",
                        "箱 " + boxNo + " 不属于本订单在途拣货，不能拒收");
            }
            // 已经门岗放行出库的箱必须走退货，不能再拒收
            boolean released = pickRepo.findByOrderIdOrderByPickedAtAsc(order.getId()).stream()
                    .anyMatch(p -> p.getBoxId().equals(box.getId()) && p.getGateReleaseId() != null);
            if (released) {
                throw BizException.conflict("ALREADY_GATE_RELEASED",
                        "箱 " + boxNo + " 已经门岗出库，拒收不适用，请走退货 /api/cold/returns");
            }
            ColdBatch batch = batchRepo.findById(box.getBatchId()).orElseThrow();
            Long from = box.getLocationId();
            box.setStatus(Types.BoxStatus.REJECTED);
            box.setLocationId(quarantine.getId());
            boxRepo.save(box);
            recordMove(box, from, quarantine.getId(), Types.MoveReason.QUARANTINE, null, now, actor);

            // 原 outbound_picks 不改写；拒收量不计成交付，订单行剩余量重新放开
            BuyerOrderLine line = pickLineOf(box, order.getId());
            line.setPickedKg(line.getPickedKg().subtract(box.getWeightKg()));
            if (line.getStatus() == Types.OrderLineStatus.PICKED && line.getPickedKg().compareTo(line.getQuantityKg()) < 0) {
                line.setStatus(Types.OrderLineStatus.PLANNED);
            }
            lineRepo.save(line);
            order.setPickedKg(order.getPickedKg().subtract(box.getWeightKg()));
            orderRepo.save(order);

            notify(Types.ColdNotificationType.REJECTED,
                    "箱 " + boxNo + "（来源批次 " + batch.getBatchNo() + " 船 " + batch.getVesselNo()
                            + "）拒收进待检区，来源保留：" + (reason != null ? reason : ""),
                    batch.getId(), order.getId());
            result.add(box);
        }
        refreshOrderStatus(order);
        return result;
    }

    // ================= 门岗放行与退货 =================

    @Transactional
    public GateRelease gateRelease(String orderNo, String carNo, LocalDateTime at, String actor, String remark) {
        BuyerOrder order = lockOrder(orderNo);
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        List<OutboundPick> carPicks = pickRepo.findByOrderIdAndCarNo(order.getId(), carNo).stream()
                .filter(p -> p.getGateReleaseId() == null).toList();
        if (carPicks.isEmpty()) {
            throw BizException.conflict("NO_PICK", "车辆 " + carNo + " 没有待放行的拣货箱");
        }
        BigDecimal carValue = carPicks.stream()
                .map(p -> boxRepo.findById(p.getBoxId()).orElseThrow().getWeightKg()
                        .multiply(lineRepo.findById(p.getLineId()).orElseThrow().getUnitPriceKg()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal releasedValue = pickRepo.findByOrderIdOrderByPickedAtAsc(order.getId()).stream()
                .filter(p -> p.getGateReleaseId() != null)
                .map(p -> boxRepo.findById(p.getBoxId()).orElseThrow().getWeightKg()
                        .multiply(lineRepo.findById(p.getLineId()).orElseThrow().getUnitPriceKg()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paidNet = paidNet(order.getId());
        if (paidNet.compareTo(releasedValue.add(carValue)) < 0) {
            throw BizException.conflict("PAYMENT_INSUFFICIENT",
                    "付款不足：累计净付 " + paidNet + "，已放行货值 " + releasedValue + "，本车货值 " + carValue);
        }
        GateRelease release = new GateRelease();
        release.setReleaseNo("GATE-" + shortId());
        release.setOrderId(order.getId());
        release.setCarNo(carNo);
        release.setStatus(Types.GateStatus.RELEASED);
        release.setReleasedAt(now);
        release.setActor(actor);
        release.setRemark(remark);
        gateRepo.save(release);
        for (OutboundPick p : carPicks) {
            p.setGateReleaseId(release.getId());
            pickRepo.save(p);
        }
        notify(Types.ColdNotificationType.GATE_RELEASED,
                "门岗放行 " + release.getReleaseNo() + "：订单 " + orderNo + " 车辆 " + carNo
                        + " 携 " + carPicks.size() + " 箱出库，货值 " + carValue + " 元",
                null, order.getId());
        return release;
    }

    /** 退货：已出库箱退回待检区，原提货记录不变，生成退款 */
    @Transactional
    public OrderReturn returnBox(String pickNo, LocalDateTime at, String actor, String reason) {
        OutboundPick pick = pickRepo.findByPickNo(pickNo)
                .orElseThrow(() -> BizException.notFound("拣货记录不存在: " + pickNo));
        if (pick.getGateReleaseId() == null) {
            throw BizException.conflict("NOT_RELEASED", "箱尚未经门岗出库，不能走退货（请用拒收）");
        }
        ColdBox box = boxRepo.lockById(pick.getBoxId()).orElseThrow();
        ColdLocation quarantine = locationRepo.findByZoneAndActiveTrue(Types.Zone.QUARANTINE).stream()
                .findFirst().orElseThrow(() -> BizException.unprocessable("NO_QUARANTINE", "待检区未配置"));
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        Long from = box.getLocationId();
        box.setStatus(Types.BoxStatus.RETURNED);
        box.setLocationId(quarantine.getId());
        boxRepo.save(box);
        recordMove(box, from, quarantine.getId(), Types.MoveReason.RETURN, null, now, actor);

        BuyerOrderLine line = lineRepo.findById(pick.getLineId()).orElseThrow();
        BigDecimal refund = box.getWeightKg().multiply(line.getUnitPriceKg());
        Payment refundEntry = new Payment();
        refundEntry.setOrderId(pick.getOrderId());
        refundEntry.setEntryType(Types.PaymentType.REFUND);
        refundEntry.setAmount(refund);
        refundEntry.setPaidAt(now);
        refundEntry.setActor(actor);
        refundEntry.setRemark("箱 " + box.getBoxNo() + " 退货退款");
        paymentRepo.save(refundEntry);

        OrderReturn ret = new OrderReturn();
        ret.setOrderId(pick.getOrderId());
        ret.setPickId(pick.getId());
        ret.setBoxId(box.getId());
        ret.setLocationId(quarantine.getId());
        ret.setRefundAmount(refund);
        ret.setReason(reason);
        ret.setReturnedAt(now);
        ret.setActor(actor);
        returnRepo.save(ret);
        notify(Types.ColdNotificationType.RETURNED,
                "箱 " + box.getBoxNo() + " 退货进待检区，退款 " + refund + " 元，原提货记录 " + pick.getPickNo() + " 保留不变",
                pick.getBatchId(), pick.getOrderId());
        return ret;
    }

    /** 订单（部分）取消：只对尚未拣货的剩余量生效 */
    @Transactional
    public BuyerOrder cancel(String orderNo, Long lineId, BigDecimal kg, LocalDateTime at, String reason) {
        BuyerOrder order = lockOrder(orderNo);
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        List<BuyerOrderLine> targets = lineRepo.findByOrderId(order.getId()).stream()
                .filter(l -> lineId == null || lineId.equals(l.getId()))
                .filter(l -> l.getStatus() == Types.OrderLineStatus.PLANNED).toList();
        if (targets.isEmpty()) {
            throw BizException.conflict("NOTHING_TO_CANCEL", "没有可取消的待拣货订单行");
        }
        BigDecimal budget = kg;
        for (BuyerOrderLine line : targets) {
            BigDecimal remaining = line.getQuantityKg().subtract(line.getPickedKg());
            BigDecimal cancel = (budget == null) ? remaining : budget.min(remaining);
            if (cancel.signum() <= 0) {
                continue;
            }
            line.setQuantityKg(line.getQuantityKg().subtract(cancel));
            order.setCancelledKg(order.getCancelledKg().add(cancel));
            if (line.getQuantityKg().compareTo(line.getPickedKg()) == 0) {
                line.setStatus(Types.OrderLineStatus.CANCELLED);
            }
            lineRepo.save(line);
            if (budget != null) {
                budget = budget.subtract(cancel);
                if (budget.signum() == 0) {
                    break;
                }
            }
        }
        refreshOrderStatus(order);
        notify(Types.ColdNotificationType.ORDER_CANCELLED,
                "订单 " + orderNo + " 取消 " + (kg != null ? kg : "全部剩余") + "kg：" + (reason != null ? reason : ""),
                null, order.getId());
        return order;
    }

    /** 人工库位移动（如待检合格回库）：回库箱恢复 IN_STORAGE 才可售 */
    @Transactional
    public LocationMove moveBox(ColdRequests.MoveBoxRequest req, String actor) {
        ColdBox box = boxRepo.findByBoxNo(req.boxNo())
                .orElseThrow(() -> BizException.notFound("箱码不存在: " + req.boxNo()));
        ColdLocation to = locationRepo.findByLocationNo(req.toLocationNo())
                .orElseThrow(() -> BizException.notFound("库位不存在: " + req.toLocationNo()));
        LocalDateTime now = req.at() != null ? req.at() : LocalDateTime.now();
        Long from = box.getLocationId();
        if (to.getZone() != Types.Zone.QUARANTINE) {
            ensureCapacity(to, box.getWeightKg(), box.getId());
            box.setStatus(Types.BoxStatus.IN_STORAGE);
        }
        box.setLocationId(to.getId());
        boxRepo.save(box);
        Types.MoveReason reason;
        try {
            reason = req.reason() != null ? Types.MoveReason.valueOf(req.reason()) : Types.MoveReason.MANUAL;
        } catch (RuntimeException e) {
            reason = Types.MoveReason.MANUAL;
        }
        return recordMove(box, from, to.getId(), reason, null, now, actor);
    }

    // ================= 停电转仓与温度监测 =================

    /** 停电：对库位内在库批次逐批生成转仓任务；无兼容目的地时任务标记不可行，不虚构备用冷库 */
    @Transactional
    public List<WarehouseTask> powerOutage(String locationNo, int deadlineMin, LocalDateTime at, String actor) {
        ColdLocation location = locationRepo.findByLocationNo(locationNo)
                .orElseThrow(() -> BizException.notFound("库位不存在: " + locationNo));
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        Set<Long> batchIds = boxRepo.findByLocationId(location.getId()).stream()
                .filter(b -> b.getStatus() == Types.BoxStatus.IN_STORAGE)
                .map(ColdBox::getBatchId).collect(java.util.stream.Collectors.toSet());
        List<WarehouseTask> tasks = new ArrayList<>();
        for (Long batchId : batchIds) {
            ColdBatch batch = batchRepo.findById(batchId).orElseThrow();
            BigDecimal batchKgHere = boxRepo.findByLocationId(location.getId()).stream()
                    .filter(b -> b.getBatchId().equals(batchId) && b.getStatus() == Types.BoxStatus.IN_STORAGE)
                    .map(ColdBox::getWeightKg).reduce(BigDecimal.ZERO, BigDecimal::add);
            ColdLocation spare = findSpare(location.getZone(), batchKgHere, location.getId());
            WarehouseTask task = new WarehouseTask();
            task.setTaskNo("TASK-" + shortId());
            task.setTaskType(Types.TaskType.TRANSFER);
            task.setStatus(Types.TaskStatus.OPEN);
            task.setReason("POWER_OUTAGE");
            task.setBatchId(batchId);
            task.setFromLocationId(location.getId());
            task.setToLocationId(spare != null ? spare.getId() : null);
            task.setDeadlineAt(now.plusMinutes(deadlineMin));
            task.setDetail(spare != null
                    ? "停电转仓目的地 " + spare.getLocationNo() + "，须在冷链时限内完成"
                    : "无同温区兼容备用库位容纳 " + batchKgHere + "kg，独占/转仓均不可行，禁止虚构备用冷库");
            taskRepo.save(task);
            tasks.add(task);
            notify(Types.ColdNotificationType.TASK_OPENED,
                    "停电转仓任务 " + task.getTaskNo() + "：批次 " + batch.getBatchNo() + " 离开 " + locationNo
                            + "，时限 " + task.getDeadlineAt().format(HM) + (spare == null ? "（当前无可行目的地）" : ""),
                    batchId, null);
        }
        return tasks;
    }

    @Transactional
    public WarehouseTask completeTask(String taskNo, LocalDateTime at, String actor) {
        WarehouseTask task = taskRepo.findByTaskNo(taskNo)
                .orElseThrow(() -> BizException.notFound("任务不存在: " + taskNo));
        if (task.getStatus() != Types.TaskStatus.OPEN) {
            throw BizException.conflict("TASK_NOT_OPEN", "任务状态 " + task.getStatus());
        }
        LocalDateTime now = at != null ? at : LocalDateTime.now();
        Long toId = task.getToLocationId();
        if (toId == null) {
            ColdLocation from = locationRepo.findById(task.getFromLocationId()).orElseThrow();
            BigDecimal kg = boxRepo.findByLocationId(from.getId()).stream()
                    .filter(b -> b.getBatchId().equals(task.getBatchId()) && b.getStatus() == Types.BoxStatus.IN_STORAGE)
                    .map(ColdBox::getWeightKg).reduce(BigDecimal.ZERO, BigDecimal::add);
            // 必须排除停电/故障源库位，不能把同一格当作转仓目的地
            ColdLocation spare = findSpare(from.getZone(), kg, from.getId());
            if (spare == null) {
                throw BizException.conflict("NO_SPARE_CAPACITY",
                        "仍无同温区兼容库位，转仓不可行，不能虚构备用冷库");
            }
            toId = spare.getId();
            task.setToLocationId(toId);
        }
        ColdLocation to = locationRepo.findById(toId).orElseThrow();
        List<ColdBox> boxes = boxRepo.findByLocationId(task.getFromLocationId()).stream()
                .filter(b -> b.getBatchId().equals(task.getBatchId()) && b.getStatus() == Types.BoxStatus.IN_STORAGE)
                .toList();
        for (ColdBox box : boxes) {
            ensureCapacity(to, box.getWeightKg(), box.getId());
            Long from = box.getLocationId();
            box.setLocationId(to.getId());
            boxRepo.save(box);
            recordMove(box, from, to.getId(),
                    task.getTaskType() == Types.TaskType.RETURN_INSPECTION ? Types.MoveReason.TEMPERATURE
                            : Types.MoveReason.POWER_OUTAGE, task.getId(), now, actor);
        }
        task.setStatus(Types.TaskStatus.DONE);
        task.setCompletedAt(now);
        if (task.getDeadlineAt() != null && now.isAfter(task.getDeadlineAt())) {
            task.setColdChainBreached(true);
        }
        taskRepo.save(task);
        notify(Types.ColdNotificationType.TASK_DONE,
                "任务 " + taskNo + " 完成：" + boxes.size() + " 箱移至 " + to.getLocationNo()
                        + (Boolean.TRUE.equals(task.getColdChainBreached()) ? "；冷链时限已超出！" : "；冷链时限内完成"),
                task.getBatchId(), null);
        return task;
    }

    /** 温度上报：超限只冻结对应批次并生成退检任务，同库位其他来源批次继续可售 */
    @Transactional
    public TempReading tempReading(ColdRequests.TempReadingRequest req) {
        LocalDateTime now = req.at() != null ? req.at() : LocalDateTime.now();
        boolean exceeded = req.readingC().compareTo(req.limitC()) > 0;
        Long locationId = req.locationNo() != null
                ? locationRepo.findByLocationNo(req.locationNo()).map(ColdLocation::getId).orElse(null) : null;
        TempReading reading = new TempReading();
        reading.setLocationId(locationId);
        reading.setReadingC(req.readingC());
        reading.setLimitC(req.limitC());
        reading.setExceeded(exceeded);
        reading.setOccurredAt(now);
        reading.setNote(req.note());

        List<ColdBatch> targets = new ArrayList<>();
        if (req.batchNo() != null && !req.batchNo().isBlank()) {
            targets.add(batchRepo.lockByBatchNo(req.batchNo())
                    .orElseThrow(() -> BizException.notFound("批次不存在: " + req.batchNo())));
        } else if (locationId != null) {
            Set<Long> ids = boxRepo.findByLocationId(locationId).stream()
                    .filter(b -> b.getStatus() == Types.BoxStatus.IN_STORAGE).map(ColdBox::getBatchId)
                    .collect(java.util.stream.Collectors.toSet());
            ids.forEach(id -> targets.add(batchRepo.lockById(id).orElseThrow()));
        }
        if (!targets.isEmpty()) {
            reading.setBatchId(targets.get(0).getId());
        }
        readingRepo.save(reading);
        if (!exceeded) {
            return reading;
        }
        ColdLocation quarantine = locationRepo.findByZoneAndActiveTrue(Types.Zone.QUARANTINE).stream()
                .findFirst().orElseThrow(() -> BizException.unprocessable("NO_QUARANTINE", "待检区未配置"));
        for (ColdBatch batch : targets) {
            if (batch.getStatus() == Types.BatchStatus.FROZEN) {
                continue;
            }
            batch.setStatus(Types.BatchStatus.FROZEN);
            batchRepo.save(batch);
            Long fromId = boxRepo.findByBatchId(batch.getId()).stream()
                    .filter(b -> b.getStatus() == Types.BoxStatus.IN_STORAGE).findFirst()
                    .map(ColdBox::getLocationId).orElse(locationId);
            WarehouseTask task = new WarehouseTask();
            task.setTaskNo("TASK-" + shortId());
            task.setTaskType(Types.TaskType.RETURN_INSPECTION);
            task.setStatus(Types.TaskStatus.OPEN);
            task.setReason("TEMPERATURE");
            task.setBatchId(batch.getId());
            task.setFromLocationId(fromId);
            task.setToLocationId(quarantine.getId());
            task.setDeadlineAt(now.plusMinutes(req.deadlineMin()));
            task.setDetail("温度 " + req.readingC() + "℃ 超过限值 " + req.limitC() + "℃，冻结批次并退检");
            taskRepo.save(task);
            notify(Types.ColdNotificationType.BATCH_FROZEN,
                    "批次 " + batch.getBatchNo() + " 温度超限已冻结，生成退检任务 " + task.getTaskNo()
                            + "；其他来源批次仍可售，买家交付承诺已更新",
                    batch.getId(), null);
        }
        return reading;
    }

    // ================= 查询视图 =================

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<ColdViews.LocationView> locations() {
        return locationRepo.findByActiveTrue().stream().sorted(Comparator.comparing(ColdLocation::getId))
                .map(l -> {
                    BigDecimal used = usedKg(l.getId());
                    boolean unlimited = l.getCapacityKg() == null;
                    return new ColdViews.LocationView(l.getLocationNo(), l.getName(), l.getZone().name(),
                            l.getTempC(), l.getCapacityKg(), used,
                            unlimited ? null : l.getCapacityKg().subtract(used),
                            (int) boxRepo.findByLocationId(l.getId()).stream()
                                    .filter(b -> b.getStatus() == Types.BoxStatus.IN_STORAGE).count(),
                            unlimited);
                }).toList();
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<ColdViews.BatchView> batches() {
        return batchRepo.findAll().stream().sorted(Comparator.comparing(ColdBatch::getId))
                .map(this::batchView).toList();
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ColdViews.BatchView batchView(String batchNo) {
        ColdBatch b = batchRepo.findByBatchNo(batchNo)
                .orElseThrow(() -> BizException.notFound("批次不存在: " + batchNo));
        return batchView(b);
    }

    private ColdViews.BatchView batchView(ColdBatch b) {
        SealReview review = sealRepo.findByBatchId(b.getId()).orElse(null);
        String sealStatus = review != null ? review.getStatus().name() : null;
        LocalDateTime sealReadyAt = null;
        if (review != null && review.getStatus() == Types.SealStatus.PENDING && b.getInboundAt() != null) {
            sealReadyAt = b.getInboundAt().plusMinutes(b.getSealReviewMin());
        }
        List<ColdViews.BoxView> boxes = boxRepo.findByBatchId(b.getId()).stream()
                .sorted(Comparator.comparing(ColdBox::getId)).map(this::boxView).toList();
        BigDecimal inStorage = boxRepo.findByBatchId(b.getId()).stream()
                .filter(x -> x.getStatus() == Types.BoxStatus.IN_STORAGE)
                .map(ColdBox::getWeightKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal picked = boxRepo.findByBatchId(b.getId()).stream()
                .filter(x -> x.getStatus() == Types.BoxStatus.PICKED)
                .map(ColdBox::getWeightKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean pickable = pickable(b);
        String voyageNo = b.getVoyageId() != null
                ? voyageRepo.findById(b.getVoyageId()).map(Voyage::getVoyageNo).orElse(null) : null;
        return new ColdViews.BatchView(b.getBatchNo(), b.getVesselNo(), voyageNo, b.getSpeciesCode(),
                b.getZone().name(), b.getRequiredTempC(), b.getStatus().name(),
                Boolean.TRUE.equals(b.getSealRequired()), sealStatus, sealReadyAt,
                b.getTotalKg(), pickable ? inStorage : BigDecimal.ZERO, picked,
                b.getInboundAt(), b.getHoldUntil(), boxes);
    }

    private ColdViews.BoxView boxView(ColdBox box) {
        String locNo = box.getLocationId() != null
                ? locationRepo.findById(box.getLocationId()).map(ColdLocation::getLocationNo).orElse(null) : null;
        String batchNo = batchRepo.findById(box.getBatchId()).map(ColdBatch::getBatchNo).orElse(null);
        return new ColdViews.BoxView(box.getBoxNo(), batchNo, locNo, box.getWeightKg(),
                box.getStatus().name(), box.getPickedOrderId());
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<ColdViews.OrderView> orders() {
        return orderRepo.findAll().stream().sorted(Comparator.comparing(BuyerOrder::getId))
                .map(o -> orderView(o.getOrderNo())).toList();
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ColdViews.OrderView orderView(String orderNo) {
        BuyerOrder order = orderRepo.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.notFound("订单不存在: " + orderNo));
        List<BuyerOrderLine> lines = lineRepo.findByOrderId(order.getId());
        List<ColdViews.LineView> lineViews = lines.stream().sorted(Comparator.comparing(BuyerOrderLine::getId))
                .map(this::lineView).toList();
        List<ColdViews.PaymentView> payments = paymentRepo.findByOrderIdOrderByPaidAtAsc(order.getId()).stream()
                .map(p -> new ColdViews.PaymentView(p.getId(), p.getEntryType().name(), p.getAmount(),
                        p.getPaidAt(), p.getRemark())).toList();
        List<ColdViews.PickView> picks = pickRepo.findByOrderIdOrderByPickedAtAsc(order.getId()).stream()
                .map(this::pickView).toList();
        List<ColdViews.ReturnView> returns = returnRepo.findByOrderIdOrderByReturnedAtAsc(order.getId()).stream()
                .map(r -> {
                    String pickNo = pickRepo.findById(r.getPickId()).map(OutboundPick::getPickNo).orElse("?");
                    String boxNo = boxRepo.findById(r.getBoxId()).map(ColdBox::getBoxNo).orElse("?");
                    String locNo = locationRepo.findById(r.getLocationId()).map(ColdLocation::getLocationNo).orElse("?");
                    return new ColdViews.ReturnView(r.getId(), pickNo, boxNo, locNo, r.getRefundAmount(),
                            r.getReason(), r.getReturnedAt());
                }).toList();
        BigDecimal remaining = order.getTotalKg().subtract(order.getPickedKg()).subtract(order.getCancelledKg());
        BigDecimal paidNet = paidNet(order.getId());
        BigDecimal payable = lines.stream()
                .map(l -> l.getQuantityKg().multiply(l.getUnitPriceKg()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal releasedValue = pickRepo.findByOrderIdOrderByPickedAtAsc(order.getId()).stream()
                .filter(p -> p.getGateReleaseId() != null)
                .map(p -> boxRepo.findById(p.getBoxId()).orElseThrow().getWeightKg()
                        .multiply(lineRepo.findById(p.getLineId()).orElseThrow().getUnitPriceKg()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean secondCar = lineViews.stream().anyMatch(l -> "PLANNED".equals(l.status()) && l.availableStockKg().signum() > 0);
        String promise = lineViews.stream().map(ColdViews.LineView::promise)
                .reduce((a, b) -> a + "；" + b).orElse("无订单行");
        return new ColdViews.OrderView(order.getOrderNo(), order.getBuyerCode(), order.getBuyerName(),
                order.getStatus().name(), order.getReadyAt(), order.getTotalKg(), order.getPickedKg(),
                order.getCancelledKg(), remaining, payable,
                paidNet, paidNet.compareTo(releasedValue) >= 0, secondCar, promise,
                lineViews, payments, picks, returns);
    }

    private ColdViews.LineView lineView(BuyerOrderLine line) {
        String batchNo = line.getBatchId() != null
                ? batchRepo.findById(line.getBatchId()).map(ColdBatch::getBatchNo).orElse(null) : null;
        BigDecimal remaining = line.getQuantityKg().subtract(line.getPickedKg());
        BigDecimal available = availableStockKg(line);
        String promise;
        if (line.getStatus() == Types.OrderLineStatus.CANCELLED) {
            promise = "该行已取消";
        } else if (line.getStatus() == Types.OrderLineStatus.PICKED) {
            promise = "该行 " + line.getPickedKg() + "kg 已全部提货";
        } else if (line.getBatchId() != null) {
            ColdBatch b = batchRepo.findById(line.getBatchId()).orElseThrow();
            promise = switch (b.getStatus()) {
                case FROZEN -> "指定批次 " + b.getBatchNo() + " 已冻结，交付承诺暂缓，退检后更新";
                case PLANNED -> "指定批次 " + b.getBatchNo() + " 尚未入库";
                case IN_STORAGE -> sealRepo.findByBatchId(b.getId())
                        .filter(r -> r.getStatus() == Types.SealStatus.PENDING)
                        .map(r -> "指定批次 " + b.getBatchNo() + " 封签复核中，预计 "
                                + b.getInboundAt().plusMinutes(b.getSealReviewMin()).format(HM) + " 可拣")
                        .orElse("指定批次 " + b.getBatchNo() + " 在库可售，可拣 " + available + "kg");
            };
        } else {
            promise = "允许同温区同物种任一批次，当前可拣 " + available + "kg";
        }
        return new ColdViews.LineView(line.getId(), batchNo, line.getSpeciesCode(),
                line.getRequiredZone().name(), line.getAllowAnyBatch(), line.getQuantityKg(),
                line.getUnitPriceKg(), line.getPickedKg(), remaining, line.getStatus().name(),
                available, promise);
    }

    private ColdViews.PickView pickView(OutboundPick p) {
        String boxNo = boxRepo.findById(p.getBoxId()).map(ColdBox::getBoxNo).orElse("?");
        String batchNo = batchRepo.findById(p.getBatchId()).map(ColdBatch::getBatchNo).orElse("?");
        String orderNo = orderRepo.findById(p.getOrderId()).map(BuyerOrder::getOrderNo).orElse("?");
        BigDecimal weight = boxRepo.findById(p.getBoxId()).map(ColdBox::getWeightKg).orElse(BigDecimal.ZERO);
        return new ColdViews.PickView(p.getPickNo(), orderNo, p.getCarNo(), boxNo, batchNo, weight,
                p.getPickedAt(), p.getGateReleaseId() != null, p.getActor());
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<ColdViews.TaskView> tasks() {        return taskRepo.findAll().stream().sorted(Comparator.comparing(WarehouseTask::getId)).map(t -> {
            String batchNo = t.getBatchId() != null ? batchRepo.findById(t.getBatchId())
                    .map(ColdBatch::getBatchNo).orElse(null) : null;
            String from = t.getFromLocationId() != null ? locationRepo.findById(t.getFromLocationId())
                    .map(ColdLocation::getLocationNo).orElse(null) : null;
            String to = t.getToLocationId() != null ? locationRepo.findById(t.getToLocationId())
                    .map(ColdLocation::getLocationNo).orElse(null) : null;
            return new ColdViews.TaskView(t.getTaskNo(), t.getTaskType().name(), t.getStatus().name(),
                    t.getReason(), batchNo, from, to, t.getDeadlineAt(), t.getCompletedAt(),
                    Boolean.TRUE.equals(t.getColdChainBreached()), t.getToLocationId() != null, t.getDetail());
        }).toList();
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<ColdViews.NotificationView> notifications() {
        return notifyRepo.findAllByOrderByCreatedAtAsc().stream()
                .map(n -> new ColdViews.NotificationView(n.getId(), n.getType().name(), n.getMessage(),
                        n.getBatchId(), n.getOrderId(), n.getCreatedAt())).toList();
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<LocationMove> movesOfBatch(String batchNo) {
        ColdBatch b = batchRepo.findByBatchNo(batchNo)
                .orElseThrow(() -> BizException.notFound("批次不存在: " + batchNo));
        return moveRepo.findByBatchIdOrderByMovedAtAsc(b.getId());
    }

    // ================= 两方案时序推演（不落库） =================

    /**
     * 同一输入下重算共库（实现方案）与独占（验证可行）两套时序。
     * 初始冷库全空；只有取得库位确认后才卸货；船舱允许保留到 holdUntil，逾期判独占不可行。
     */
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ColdViews.TimelineComparison compare(ColdRequests.TimelineCompareRequest req) {
        LocalDateTime t0 = req.windowStart();
        List<SimBatch> sims = req.batches().stream().map(in -> {
            Types.Zone zone = Types.Zone.valueOf(in.zone());
            LocalDateTime ready = in.readyAt() != null ? LocalDateTime.parse(t0.toLocalDate().toString() + "T" + in.readyAt())
                    : t0;
            LocalDateTime hold = in.holdUntil();
            boolean seal = !Boolean.FALSE.equals(in.sealRequired());
            int sealMin = in.sealReviewMin() != null ? in.sealReviewMin() : (seal ? 30 : 0);
            return new SimBatch(in.key(), in.vesselNo(), in.speciesCode(), zone, in.totalKg(),
                    seal, sealMin, hold, ready, in.buyer());
        }).toList();

        ColdViews.TimelineModeResult shared = simulateShared(t0, sims, req.loadMin(), req.cleanupMin());
        ColdViews.TimelineModeResult exclusive = simulateExclusive(t0, sims, req.loadMin(), req.cleanupMin());
        return new ColdViews.TimelineComparison("SHARED", t0, shared, exclusive);
    }

    private ColdViews.TimelineModeResult simulateShared(LocalDateTime t0, List<SimBatch> sims,
                                                        int loadMin, int cleanupMin) {
        List<ColdViews.TimelineStep> steps = new ArrayList<>();
        Map<Types.Zone, BigDecimal> zoneTonnage = new EnumMap<>(Types.Zone.class);
        for (SimBatch s : sims) {
            zoneTonnage.merge(s.zone(), s.totalKg(), BigDecimal::add);
        }
        for (Map.Entry<Types.Zone, BigDecimal> e : zoneTonnage.entrySet()) {
            List<ColdLocation> cells = locationRepo.findByZoneAndActiveTrue(e.getKey());
            boolean fit = cells.stream().anyMatch(c -> c.getCapacityKg() != null
                    && c.getCapacityKg().compareTo(e.getValue()) >= 0);
            if (!fit) {
                return new ColdViews.TimelineModeResult("SHARED", false,
                        "温区 " + e.getKey() + " 单格容量不足 " + e.getValue() + "kg，共库不可行",
                        List.of(), null, null, "共库需同一格容纳同温区全部批次");
            }
        }
        for (SimBatch s : sims) {
            ColdLocation cell = locationRepo.findByZoneAndActiveTrue(s.zone()).stream()
                    .filter(c -> c.getCapacityKg() != null && c.getCapacityKg().compareTo(s.totalKg()) >= 0)
                    .min(Comparator.comparing(ColdLocation::getId)).orElseThrow();
            steps.add(new ColdViews.TimelineStep(t0.format(HM), "INBOUND",
                    s.key() + " 入库 " + cell.getLocationNo() + "（共库）" + s.totalKg() + "kg"));
        }
        // 逐车装车：按买家可提时刻排序，一车装完下一车再接（无清场，不同车不占同一格位独占关系）
        List<SimBatch> ordered = sims.stream()
                .sorted(Comparator.comparing((SimBatch s) -> s.readyAt()).thenComparing(s -> s.key())).toList();
        LocalDateTime dock = t0;
        LocalDateTime xReceives = null;
        for (SimBatch s : ordered) {
            LocalDateTime sealReady = s.sealRequired() ? t0.plusMinutes(s.sealReviewMin()) : t0;
            LocalDateTime start = max(s.readyAt(), sealReady, dock);
            LocalDateTime end = start.plusMinutes(loadMin);
            steps.add(new ColdViews.TimelineStep(start.format(HM) + "-" + end.format(HM), "PICK",
                    s.buyer() + " 提 " + s.key() + (s.sealRequired() ? "（封签 " + sealReady.format(HM) + " 已完成）" : "（免封签）")));
            dock = end;
            if ("X".equals(s.buyer())) {
                xReceives = end;
            }
        }
        return new ColdViews.TimelineModeResult("SHARED", true, null, steps, xReceives, 0,
                "同等级货共用库位，每次拣货须逐箱核对箱码与航次，A 的待复核状态只约束 A 批次箱，不能套用到 B");
    }

    private ColdViews.TimelineModeResult simulateExclusive(LocalDateTime t0, List<SimBatch> sims,
                                                           int loadMin, int cleanupMin) {
        List<ColdViews.TimelineStep> steps = new ArrayList<>();
        Map<Types.Zone, List<ColdLocation>> cells = new EnumMap<>(Types.Zone.class);
        for (Types.Zone z : List.of(Types.Zone.CHILL, Types.Zone.FROZEN)) {
            cells.put(z, new ArrayList<>(locationRepo.findByZoneAndActiveTrue(z)));
        }
        for (SimBatch s : sims) {
            boolean cellFit = cells.get(s.zone()).stream().anyMatch(c -> c.getCapacityKg() != null
                    && c.getCapacityKg().compareTo(s.totalKg()) >= 0);
            if (!cellFit) {
                return new ColdViews.TimelineModeResult("EXCLUSIVE", false,
                        "温区 " + s.zone() + " 无单格可容纳 " + s.key() + " " + s.totalKg() + "kg",
                        List.of(), null, null, "独占要求整批独占一格");
            }
        }
        // 按买家可提时刻排序占用库位；库位被整批占住，整批出库 + 清场后才释放
        List<SimBatch> ordered = sims.stream()
                .sorted(Comparator.comparing((SimBatch s) -> s.readyAt()).thenComparing(s -> s.key())).toList();
        Map<Long, LocalDateTime> cellFreeAt = new HashMap<>();
        LocalDateTime dock = t0;
        LocalDateTime xReceives = null;
        Integer aWait = null;
        for (SimBatch s : ordered) {
            List<ColdLocation> zoneCells = cells.get(s.zone()).stream()
                    .filter(c -> c.getCapacityKg() != null && c.getCapacityKg().compareTo(s.totalKg()) >= 0).toList();
            ColdLocation chosen = null;
            LocalDateTime earliest = t0;
            for (ColdLocation c : zoneCells) {
                LocalDateTime free = cellFreeAt.getOrDefault(c.getId(), t0);
                if (free.isBefore(earliest) || chosen == null) {
                    earliest = free;
                    chosen = c;
                }
            }
            LocalDateTime inbound = earliest.isAfter(t0) ? earliest : t0;
            if (s.holdUntil() != null && inbound.isAfter(s.holdUntil())) {
                return new ColdViews.TimelineModeResult("EXCLUSIVE", false,
                        s.key() + " 取得库位确认时刻 " + inbound.format(HM) + " 晚于温控船舱保留期 "
                                + s.holdUntil().format(HM) + "，独占不可行，不得虚构备用冷库",
                        steps, xReceives, aWait, "船舱保留期结束仍无库位，禁止露天暂放");
            }
            long waitMin = java.time.Duration.between(t0, inbound).toMinutes();
            if (s.key().startsWith("A-")) {
                aWait = (int) waitMin;
            }
            steps.add(new ColdViews.TimelineStep(inbound.format(HM), "INBOUND",
                    s.key() + " 独占 " + chosen.getLocationNo() + (waitMin > 0 ? "（船舱合规冷藏等待 " + waitMin + " 分钟）" : "）")));
            LocalDateTime sealReady = s.sealRequired() ? inbound.plusMinutes(s.sealReviewMin()) : inbound;
            LocalDateTime start = max(s.readyAt(), sealReady, dock);
            LocalDateTime end = start.plusMinutes(loadMin);
            steps.add(new ColdViews.TimelineStep(start.format(HM) + "-" + end.format(HM), "PICK",
                    s.buyer() + " 提 " + s.key()));
            LocalDateTime cleared = end.plusMinutes(cleanupMin);
            steps.add(new ColdViews.TimelineStep(end.format(HM) + "-" + cleared.format(HM), "CLEANUP",
                    chosen.getLocationNo() + " 清场 " + cleanupMin + " 分钟后释放"));
            cellFreeAt.put(chosen.getId(), cleared);
            dock = end;
            if ("X".equals(s.buyer())) {
                xReceives = end;
            }
        }
        return new ColdViews.TimelineModeResult("EXCLUSIVE", true, null, steps, xReceives,
                aWait != null ? aWait : 0, "按卸货批次独占库位，来源与拒收责任清楚，但小批次可能占满整格并拖长等待");
    }

    // ================= 内部辅助 =================

    private record SimBatch(String key, String vesselNo, String speciesCode, Types.Zone zone,
                            BigDecimal totalKg, boolean sealRequired, int sealReviewMin,
                            LocalDateTime holdUntil, LocalDateTime readyAt, String buyer) {
    }

    private LocalDateTime max(LocalDateTime... times) {
        LocalDateTime m = times[0];
        for (LocalDateTime t : times) {
            if (t.isAfter(m)) {
                m = t;
            }
        }
        return m;
    }

    private void requirePickable(ColdBatch batch) {
        if (batch.getStatus() == Types.BatchStatus.FROZEN) {
            throw BizException.conflict("BATCH_FROZEN", "批次 " + batch.getBatchNo() + " 已冻结，不能拣货");
        }
        if (batch.getStatus() != Types.BatchStatus.IN_STORAGE) {
            throw BizException.conflict("BATCH_NOT_IN_STORAGE",
                    "批次 " + batch.getBatchNo() + " 状态 " + batch.getStatus() + "，不能拣货");
        }
        SealReview review = sealRepo.findByBatchId(batch.getId()).orElse(null);
        if (review != null && review.getRequired() && review.getStatus() == Types.SealStatus.PENDING) {
            throw BizException.conflict("SEAL_REVIEW_PENDING",
                    "批次 " + batch.getBatchNo() + " 封签复核未完成，共享库位也不能拣该批次箱（不影响其他来源批次）");
        }
    }

    private boolean pickable(ColdBatch batch) {
        if (batch.getStatus() != Types.BatchStatus.IN_STORAGE) {
            return false;
        }
        return sealRepo.findByBatchId(batch.getId())
                .map(r -> !r.getRequired() || r.getStatus() != Types.SealStatus.PENDING)
                .orElse(true);
    }

    private BuyerOrderLine matchLine(List<BuyerOrderLine> lines, ColdBatch batch) {
        return lines.stream()
                .filter(l -> l.getStatus() == Types.OrderLineStatus.PLANNED)
                .filter(l -> l.getRequiredZone() == batch.getZone()
                        && l.getSpeciesCode().equals(batch.getSpeciesCode()))
                .filter(l -> l.getBatchId() == null || l.getBatchId().equals(batch.getId()))
                .min(Comparator.comparing(BuyerOrderLine::getId))
                .orElseThrow(() -> BizException.unprocessable("NO_MATCHING_LINE",
                        "批次 " + batch.getBatchNo() + " 与订单任一待履行行都不匹配（温区/物种/指定批次不符）"));
    }

    private void requireLineOpen(BuyerOrderLine line) {
        if (line.getStatus() != Types.OrderLineStatus.PLANNED) {
            throw BizException.conflict("LINE_DONE", "订单行 " + line.getId() + " 状态 " + line.getStatus());
        }
        if (line.getPickedKg().compareTo(line.getQuantityKg()) >= 0) {
            throw BizException.conflict("LINE_FULL", "订单行 " + line.getId() + " 已足量");
        }
    }

    private List<ColdBox> candidateBoxes(BuyerOrderLine line) {
        List<ColdBox> boxes = new ArrayList<>();
        if (line.getBatchId() != null) {
            boxes.addAll(boxRepo.findByBatchId(line.getBatchId()));
        } else {
            for (ColdBatch b : batchRepo.findByZoneAndSpeciesCodeAndStatus(
                    line.getRequiredZone(), line.getSpeciesCode(), Types.BatchStatus.IN_STORAGE)) {
                boxes.addAll(boxRepo.findByBatchId(b.getId()));
            }
        }
        return boxes.stream().filter(b -> b.getStatus() == Types.BoxStatus.IN_STORAGE).toList();
    }

    private BuyerOrderLine pickLineOf(ColdBox box, Long orderId) {
        return pickRepo.findByOrderIdOrderByPickedAtAsc(orderId).stream()
                .filter(p -> p.getBoxId().equals(box.getId()))
                .map(p -> lineRepo.findById(p.getLineId()).orElseThrow())
                .findFirst().orElseThrow(() -> BizException.notFound("箱 " + box.getBoxNo() + " 无拣货行"));
    }

    private void refreshOrderStatus(BuyerOrder order) {
        List<BuyerOrderLine> lines = lineRepo.findByOrderId(order.getId());
        boolean anyPlanned = lines.stream().anyMatch(l -> l.getStatus() == Types.OrderLineStatus.PLANNED);
        boolean anyPicked = order.getPickedKg().signum() > 0;
        boolean anyCancelled = order.getCancelledKg().signum() > 0;
        Types.OrderStatus status;
        if (!anyPlanned && anyCancelled && anyPicked) {
            status = Types.OrderStatus.PARTIALLY_CANCELLED;
        } else if (!anyPlanned && anyCancelled) {
            status = Types.OrderStatus.CANCELLED;
        } else if (!anyPlanned) {
            status = Types.OrderStatus.PICKED;
        } else {
            status = Types.OrderStatus.PARTIALLY_PICKED;
        }
        order.setStatus(status);
        orderRepo.save(order);
    }

    private BigDecimal availableStockKg(BuyerOrderLine line) {
        List<ColdBatch> batches;
        if (line.getBatchId() != null) {
            batches = batchRepo.findById(line.getBatchId()).stream().toList();
        } else {
            batches = batchRepo.findByZoneAndSpeciesCodeAndStatus(
                    line.getRequiredZone(), line.getSpeciesCode(), Types.BatchStatus.IN_STORAGE);
        }
        return batches.stream().filter(this::pickable)
                .flatMap(b -> boxRepo.findByBatchId(b.getId()).stream())
                .filter(box -> box.getStatus() == Types.BoxStatus.IN_STORAGE)
                .map(ColdBox::getWeightKg).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal paidNet(Long orderId) {
        BigDecimal paid = paymentRepo.findByOrderIdAndEntryType(orderId, Types.PaymentType.PAYMENT).stream()
                .map(Payment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal refunded = paymentRepo.findByOrderIdAndEntryType(orderId, Types.PaymentType.REFUND).stream()
                .map(Payment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return paid.subtract(refunded);
    }

    private BuyerOrder lockOrder(String orderNo) {
        return orderRepo.lockByOrderNo(orderNo)
                .orElseThrow(() -> BizException.notFound("订单不存在: " + orderNo));
    }

    private boolean fits(ColdLocation loc, BigDecimal addKg, Long excludeBoxId) {
        if (loc.getCapacityKg() == null) {
            return true;
        }
        return usedKg(loc.getId(), excludeBoxId).add(addKg).compareTo(loc.getCapacityKg()) <= 0;
    }

    private void ensureCapacity(ColdLocation loc, BigDecimal addKg, Long excludeBoxId) {
        if (!fits(loc, addKg, excludeBoxId)) {
            throw BizException.unprocessable("LOCATION_FULL",
                    "库位 " + loc.getLocationNo() + " 容量 " + loc.getCapacityKg() + "kg，已占 "
                            + usedKg(loc.getId(), excludeBoxId) + "kg，无法再容纳 " + addKg + "kg");
        }
    }

    private BigDecimal usedKg(Long locationId) {
        return usedKg(locationId, null);
    }

    private BigDecimal usedKg(Long locationId, Long excludeBoxId) {
        return boxRepo.findByLocationId(locationId).stream()
                .filter(b -> b.getStatus() == Types.BoxStatus.IN_STORAGE)
                .filter(b -> excludeBoxId == null || !excludeBoxId.equals(b.getId()))
                .map(ColdBox::getWeightKg).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private ColdLocation findSpare(Types.Zone zone, BigDecimal needKg, Long excludeLocationId) {
        return locationRepo.findByZoneAndActiveTrue(zone).stream()
                .filter(l -> excludeLocationId == null || !excludeLocationId.equals(l.getId()))
                .filter(l -> fits(l, needKg, null))
                .min(Comparator.comparing(ColdLocation::getId)).orElse(null);
    }

    private LocationMove recordMove(ColdBox box, Long from, Long to, Types.MoveReason reason,
                                    Long taskId, LocalDateTime at, String actor) {
        LocationMove move = new LocationMove();
        move.setBoxId(box.getId());
        move.setBatchId(box.getBatchId());
        move.setFromLocationId(from);
        move.setToLocationId(to);
        move.setReason(reason);
        move.setTaskId(taskId);
        move.setMovedAt(at);
        move.setActor(actor);
        return moveRepo.save(move);
    }

    private void notify(Types.ColdNotificationType type, String message, Long batchId, Long orderId) {
        notifyRepo.save(new ColdNotification(type, message, batchId, orderId));
    }

    private String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }
}
