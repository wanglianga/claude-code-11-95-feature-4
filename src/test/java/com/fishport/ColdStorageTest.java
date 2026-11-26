package com.fishport;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 冷库仓储题设验证：
 * 1) 10:00 全空场景下共库（实现方案）与独占（验证方案）时序推演，X 取得 A 的 10:50/11:15、A 船等待 0/35 分钟；
 * 2) 按共库方案实际办理入出库：封签期 A 不可拣、B 先交 Y、X 取得 A、库位余量与通知；
 * 3) 分两车逐车扣箱与门岗付款校验、拒收待检保留来源、退货不改写原提货记录；
 * 4) 停电转仓与冷链时限、订单部分取消、温度超限只冻结对应批次。
 */
class ColdStorageTest extends BaseIntegrationTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 26, 10, 0);

    // ---------------- 1. 两方案时序推演 ----------------

    @Test
    void timeline_compare_shared_1050_vs_exclusive_1115_and_wait_0_vs_35() {
        Map<String, Object> resp = post(DISPATCHER, DISPATCHER_PW, "/api/cold/timeline/compare", timelineInput(T0, null));
        Map<String, Object> shared = (Map<String, Object>) resp.get("shared");
        Map<String, Object> exclusive = (Map<String, Object>) resp.get("exclusive");

        assertThat(shared.get("feasible")).isEqualTo(true);
        assertThat(exclusive.get("feasible")).isEqualTo(true);
        assertThat(((String) shared.get("buyerXReceivesAt")).substring(11)).isEqualTo("10:50:00");
        assertThat(((String) exclusive.get("buyerXReceivesAt")).substring(11)).isEqualTo("11:15:00");
        assertThat(shared.get("vesselAWaitMin")).isEqualTo(0);
        assertThat(exclusive.get("vesselAWaitMin")).isEqualTo(35);

        List<Map<String, Object>> exSteps = (List<Map<String, Object>>) exclusive.get("steps");
        // 独占：B 10:00 入 → Y 10:20-10:30 → 清场至 10:35 → A 10:35 入库（船舱合规冷藏等待 35 分钟）
        assertThat(exSteps).anyMatch(s -> "INBOUND".equals(s.get("action")) && ((String) s.get("detail")).contains("B-COD"));
        assertThat(exSteps).anyMatch(s -> "CLEANUP".equals(s.get("action")));
        assertThat(exSteps).anyMatch(s -> "INBOUND".equals(s.get("action"))
                && "10:35".equals(s.get("at")) && ((String) s.get("detail")).contains("A-COD"));
        assertThat(exSteps).anyMatch(s -> "PICK".equals(s.get("action"))
                && "11:05-11:15".equals(s.get("at")) && ((String) s.get("detail")).contains("X"));

        List<Map<String, Object>> shSteps = (List<Map<String, Object>>) shared.get("steps");
        // 共库：A、B 10:00 同位入库；Y 10:20-10:30；X 10:40-10:50
        assertThat(shSteps).filteredOn(s -> "INBOUND".equals(s.get("action"))).hasSize(3);
        assertThat(shSteps).anyMatch(s -> "PICK".equals(s.get("action"))
                && "10:40-10:50".equals(s.get("at")) && ((String) s.get("detail")).contains("X"));
        assertThat((String) shared.get("responsibilityNote")).contains("逐箱核对箱码");
    }

    @Test
    void exclusive_infeasible_when_hold_window_ends_before_location_freed() {
        // A 的温控船舱只允许保留到 10:30，而独占下库位 10:35 才释放 → 独占不可行，不虚构备用冷库
        Map<String, Object> resp = post(DISPATCHER, DISPATCHER_PW, "/api/cold/timeline/compare",
                timelineInput(T0, T0.plusMinutes(30)));
        Map<String, Object> exclusive = (Map<String, Object>) resp.get("exclusive");
        Map<String, Object> shared = (Map<String, Object>) resp.get("shared");
        assertThat(exclusive.get("feasible")).isEqualTo(false);
        assertThat((String) exclusive.get("infeasibleReason")).contains("保留期");
        assertThat(shared.get("feasible")).isEqualTo(true);
    }

    @Test
    void both_modes_infeasible_when_tonnage_exceeds_every_cell() {
        Map<String, Object> body = timelineInput(T0, null);
        List<Map<String, Object>> batches = (List<Map<String, Object>>) body.get("batches");
        // 单批 4t 超过 -18℃ 单格 3t：共库与独占都不可行，系统不得虚构备用冷库
        batches.add(Map.of("key", "D-COD", "vesselNo", "V009", "speciesCode", "COD", "zone", "FROZEN",
                "totalKg", 4000, "sealRequired", false, "readyAt", "10:00", "buyer", "Z"));
        Map<String, Object> resp = post(DISPATCHER, DISPATCHER_PW, "/api/cold/timeline/compare", body);
        assertThat(((Map<String, Object>) resp.get("shared")).get("feasible")).isEqualTo(false);
        assertThat(((Map<String, Object>) resp.get("exclusive")).get("feasible")).isEqualTo(false);
    }

    // ---------------- 2. 共库实际入出库：封签、订单、逐箱拣选 ----------------

    @Test
    void shared_inbound_seal_blocks_A_while_B_serves_Y_then_X_gets_A() {
        Map<String, Object> batchA = planBatch("A-COD", "V001", "COD", "FROZEN", 1600, 4, true, 30, T0.plusMinutes(90));
        Map<String, Object> batchB = planBatch("B-COD", "V002", "COD", "FROZEN", 1200, 3, false, 0, null);
        Map<String, Object> batchC = planBatch("C-FLO", "V003", "FLOUNDER", "CHILL", 1000, 2, false, 0, null);
        String aNo = (String) batchA.get("batchNo");
        String bNo = (String) batchB.get("batchNo");
        String cNo = (String) batchC.get("batchNo");

        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/batches/" + aNo + "/inbound",
                Map.of("at", T0.toString()), Map.class);
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/batches/" + bNo + "/inbound",
                Map.of("at", T0.toString()), Map.class);
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/batches/" + cNo + "/inbound",
                Map.of("at", T0.toString()), Map.class);

        // 两批鳕鱼共占 -18℃ 格 2.8t ≤ 3t；比目鱼占 2℃ 格 1t
        List<Map<String, Object>> locs = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/locations", List.class).getBody();
        Map<String, Object> frozen = locs.stream().filter(l -> "CL-F18".equals(l.get("locationNo"))).findFirst().orElseThrow();
        assertThat(((Number) frozen.get("usedKg")).doubleValue()).isEqualTo(2800.0);
        Map<String, Object> chill = locs.stream().filter(l -> "CL-2A".equals(l.get("locationNo"))).findFirst().orElseThrow();
        assertThat(((Number) chill.get("usedKg")).doubleValue()).isEqualTo(1000.0);

        // A 封签复核中：可拣量为 0；B 免封签可拣
        Map<String, Object> aView = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + aNo, Map.class).getBody();
        assertThat(aView.get("sealStatus")).isEqualTo("PENDING");
        assertThat(((Number) aView.get("availableKg")).doubleValue()).isEqualTo(0.0);
        Map<String, Object> bView = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + bNo, Map.class).getBody();
        assertThat(bView.get("sealStatus")).isEqualTo("PASSED");
        assertThat(((Number) bView.get("availableKg")).doubleValue()).isEqualTo(1200.0);

        // Y 可接任一鳕鱼批次，10:20 提货，自动选箱只能选中 B（A 待复核整批跳过，不把 A 的状态套到 B）
        Map<String, Object> orderY = createOrder("Y", "Y买家", T0.plusMinutes(20),
                List.of(line(null, "COD", "FROZEN", true, 1200, 10)));
        String yNo = (String) orderY.get("orderNo");
        List<Map<String, Object>> yPicks = picks(yNo, "CAR-Y", null, T0.plusMinutes(20));
        assertThat(yPicks).hasSize(3);
        assertThat(yPicks).allMatch(p -> ((String) p.get("batchNo")).equals(bNo));

        // 手动指定 A 的箱码在封签期必须被拒
        List<Map<String, Object>> aBoxes = (List<Map<String, Object>>) aView.get("boxes");
        String aBox0 = (String) aBoxes.get(0).get("boxNo");
        ResponseEntity<Map> blocked = postForStatus(DISPATCHER, DISPATCHER_PW,
                "/api/cold/orders/" + yNo + "/picks",
                Map.of("carNo", "CAR-Y2", "boxNos", List.of(aBox0), "at", T0.plusMinutes(25).toString()));
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) blocked.getBody().get("code")).isEqualTo("SEAL_REVIEW_PENDING");

        // A 10:30 封签复核通过
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/batches/" + aNo + "/seal-review",
                Map.of("at", T0.plusMinutes(30).toString()), Map.class);
        Map<String, Object> aView2 = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + aNo, Map.class).getBody();
        assertThat(aView2.get("sealStatus")).isEqualTo("PASSED");
        assertThat(((Number) aView2.get("availableKg")).doubleValue()).isEqualTo(1600.0);

        // X 只收 A 批次；10:40 前不可提
        Map<String, Object> orderX = createOrder("X", "X买家", T0.plusMinutes(40),
                List.of(line(aNo, "COD", "FROZEN", false, 1600, 10)));
        String xNo = (String) orderX.get("orderNo");
        ResponseEntity<Map> tooEarly = postForStatus(DISPATCHER, DISPATCHER_PW,
                "/api/cold/orders/" + xNo + "/picks",
                Map.of("carNo", "CAR-X", "at", T0.plusMinutes(35).toString()));
        assertThat(tooEarly.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) tooEarly.getBody().get("code")).isEqualTo("NOT_READY");

        // 10:40-10:50 X 取得 A 全部 4 箱
        List<Map<String, Object>> xPicks = picks(xNo, "CAR-X", null, T0.plusMinutes(40));
        assertThat(xPicks).hasSize(4);
        assertThat(xPicks).allMatch(p -> ((String) p.get("batchNo")).equals(aNo));

        // 库位剩余：-18℃ 格空；2℃ 格仍 1t；B 先交 Y、X 取得 A
        Map<String, Object> frozen2 = location("CL-F18");
        assertThat(((Number) frozen2.get("usedKg")).doubleValue()).isEqualTo(0.0);
        assertThat(((Number) location("CL-2A").get("usedKg")).doubleValue()).isEqualTo(1000.0);
        Map<String, Object> yDetail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + yNo, Map.class).getBody();
        Map<String, Object> xDetail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + xNo, Map.class).getBody();
        assertThat(yDetail.get("status")).isEqualTo("PICKED");
        assertThat(xDetail.get("status")).isEqualTo("PICKED");

        // 通知覆盖入库、封签、拣货
        List<Map<String, Object>> notes = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/notifications", List.class).getBody();
        assertThat(notes).anyMatch(n -> "SEAL_PASSED".equals(n.get("type")));
        assertThat(notes).anyMatch(n -> "ORDER_PICKED".equals(n.get("type")));
    }

    // ---------------- 3. 分两车、门岗付款、拒收、退货 ----------------

    @Test
    void two_cars_recompute_eligibility_gate_payment_reject_and_return_keep_history() {
        Map<String, Object> batchB = planBatch("B-COD", "V002", "COD", "FROZEN", 1200, 3, false, 0, null);
        String bNo = (String) batchB.get("batchNo");
        inbound(bNo, T0);
        List<String> boxNos = batchBoxes(bNo);

        Map<String, Object> order = createOrder("Y", "Y买家", T0.plusMinutes(20),
                List.of(line(bNo, "COD", "FROZEN", false, 1200, 10)));
        String no = (String) order.get("orderNo");

        // 首车装 2 箱（800kg）后，余量与第二车资格立即重算
        picks(no, "CAR-1", List.of(boxNos.get(0), boxNos.get(1)), T0.plusMinutes(20));
        Map<String, Object> afterFirst = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + no, Map.class).getBody();
        assertThat(((Number) afterFirst.get("pickedKg")).doubleValue()).isEqualTo(800.0);
        assertThat(((Number) afterFirst.get("remainingKg")).doubleValue()).isEqualTo(400.0);
        assertThat(afterFirst.get("secondCarEligible")).isEqualTo(true);
        assertThat(afterFirst.get("status")).isEqualTo("PARTIALLY_PICKED");

        // 付款不足：门岗拒绝放行（本车货值 8000）
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/orders/" + no + "/payments",
                Map.of("amount", 1000, "at", T0.plusMinutes(25).toString()), Map.class);
        ResponseEntity<Map> shortPay = postForStatus(DISPATCHER, DISPATCHER_PW,
                "/api/cold/orders/" + no + "/cars/CAR-1/gate-release",
                Map.of("at", T0.plusMinutes(30).toString()));
        assertThat(shortPay.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) shortPay.getBody().get("code")).isEqualTo("PAYMENT_INSUFFICIENT");

        // 补足货款（1200kg × 10 = 12000）后门岗放行首车
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/orders/" + no + "/payments",
                Map.of("amount", 11000, "at", T0.plusMinutes(31).toString()), Map.class);
        Map<String, Object> gate1 = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/orders/" + no + "/cars/CAR-1/gate-release",
                Map.of("at", T0.plusMinutes(32).toString()), Map.class).getBody();
        assertThat(gate1.get("status")).isEqualTo("RELEASED");

        // 第二车装剩余 1 箱并放行
        List<Map<String, Object>> car2 = picks(no, "CAR-2", List.of(boxNos.get(2)), T0.plusMinutes(45));
        Map<String, Object> gate2 = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/orders/" + no + "/cars/CAR-2/gate-release",
                Map.of("at", T0.plusMinutes(50).toString()), Map.class).getBody();
        assertThat(gate2.get("status")).isEqualTo("RELEASED");
        Map<String, Object> done = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + no, Map.class).getBody();
        assertThat(done.get("status")).isEqualTo("PICKED");
        assertThat(done.get("secondCarEligible")).isEqualTo(false);

        // 退货：原拣货记录保留且仍标记已放行，箱进待检区并退款
        String pickNo = (String) car2.get(0).get("pickNo");
        Map<String, Object> ret = as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/returns",
                Map.of("pickNo", pickNo, "at", T0.plusMinutes(60).toString(), "reason", "到货温度异常"), Map.class).getBody();
        assertThat(((Number) ret.get("refundAmount")).doubleValue()).isEqualTo(4000.0);
        Map<String, Object> returnedBox = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + bNo, Map.class).getBody();
        List<Map<String, Object>> boxes = (List<Map<String, Object>>) returnedBox.get("boxes");
        Map<String, Object> theBox = boxes.stream().filter(b -> boxNos.get(2).equals(b.get("boxNo"))).findFirst().orElseThrow();
        assertThat(theBox.get("status")).isEqualTo("RETURNED");
        assertThat(theBox.get("locationNo")).isEqualTo("CL-QA");
        Map<String, Object> finalOrder = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + no, Map.class).getBody();
        List<Map<String, Object>> pickViews = (List<Map<String, Object>>) finalOrder.get("picks");
        assertThat(pickViews).hasSize(3);
        assertThat(pickViews).allMatch(p -> (Boolean) p.get("gateReleased"));
        List<Map<String, Object>> returns = (List<Map<String, Object>>) finalOrder.get("returns");
        assertThat(returns).hasSize(1);
    }

    @Test
    void rejected_box_goes_quarantine_keeps_source_and_reopens_line() {
        Map<String, Object> batchB = planBatch("B-COD", "V002", "COD", "FROZEN", 1200, 3, false, 0, null);
        String bNo = (String) batchB.get("batchNo");
        inbound(bNo, T0);
        List<String> boxNos = batchBoxes(bNo);

        Map<String, Object> order = createOrder("Y", "Y买家", T0,
                List.of(line(bNo, "COD", "FROZEN", false, 1200, 10)));
        String no = (String) order.get("orderNo");
        picks(no, "CAR-1", List.of(boxNos.get(0)), T0);

        List<Map<String, Object>> rejected = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/orders/" + no + "/rejects",
                Map.of("boxNos", List.of(boxNos.get(0)), "at", T0.plusMinutes(5).toString(), "reason", "包装破损"),
                List.class).getBody();
        assertThat(rejected).hasSize(1);
        Map<String, Object> box = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + bNo, Map.class).getBody();
        Map<String, Object> rejectedBox = ((List<Map<String, Object>>) box.get("boxes")).stream()
                .filter(b -> boxNos.get(0).equals(b.get("boxNo"))).findFirst().orElseThrow();
        assertThat(rejectedBox.get("status")).isEqualTo("REJECTED");
        assertThat(rejectedBox.get("locationNo")).isEqualTo("CL-QA");
        // 来源保留：箱仍挂 B 批次；移动单含 QUARANTINE
        assertThat(rejectedBox.get("batchNo")).isEqualTo(bNo);
        List<Map<String, Object>> moves = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + bNo + "/moves", List.class).getBody();
        assertThat(moves).anyMatch(m -> "QUARANTINE".equals(m.get("reason")));
        // 订单剩余量重新放开
        Map<String, Object> detail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + no, Map.class).getBody();
        assertThat(((Number) detail.get("remainingKg")).doubleValue()).isEqualTo(1200.0);
    }

    // ---------------- 4. 停电转仓、部分取消、温控冻结 ----------------

    @Test
    void power_outage_transfer_task_respects_cold_chain_deadline() {
        Map<String, Object> batchB = planBatch("B-COD", "V002", "COD", "FROZEN", 1200, 3, false, 0, null);
        String bNo = (String) batchB.get("batchNo");
        inbound(bNo, T0);

        List<Map<String, Object>> tasks = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/power-outage",
                Map.of("locationNo", "CL-F18", "deadlineMin", 30, "at", T0.plusMinutes(10).toString()),
                List.class).getBody();
        assertThat(tasks).hasSize(1);
        String taskNo = (String) tasks.get(0).get("taskNo");
        assertThat(tasks.get(0).get("taskType")).isEqualTo("TRANSFER");
        // 同温区无其他库位 → 任务不可行（不虚构备用冷库）；可行性以任务视图为准
        Map<String, Object> taskView = taskView(taskNo);
        assertThat(taskView.get("feasible")).isEqualTo(false);

        // 待检区不能作为转仓目的地；先人工腾出场景：改用 2℃ 库位批次验证可完成路径
        Map<String, Object> batchC = planBatch("C-FLO", "V003", "FLOUNDER", "CHILL", 800, 2, false, 0, null);
        String cNo = (String) batchC.get("batchNo");
        inbound(cNo, T0);
        List<Map<String, Object>> chillTasks = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/power-outage",
                Map.of("locationNo", "CL-2A", "deadlineMin", 30, "at", T0.plusMinutes(10).toString()),
                List.class).getBody();
        String chillTaskNo = (String) chillTasks.get(0).get("taskNo");
        assertThat(taskView(chillTaskNo).get("feasible")).isEqualTo(true);

        // 时限内完成：不违约，移动单留痕
        Map<String, Object> done = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/tasks/" + chillTaskNo + "/complete",
                Map.of("at", T0.plusMinutes(25).toString()), Map.class).getBody();
        assertThat(done.get("status")).isEqualTo("DONE");
        assertThat(done.get("coldChainBreached")).isEqualTo(false);
        List<Map<String, Object>> moves = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + cNo + "/moves", List.class).getBody();
        assertThat(moves).anyMatch(m -> "POWER_OUTAGE".equals(m.get("reason")));

        // 冷冻任务仍无目的地：完成时明确报不可行
        ResponseEntity<Map> noSpare = postForStatus(DISPATCHER, DISPATCHER_PW,
                "/api/cold/tasks/" + taskNo + "/complete", Map.of("at", T0.plusMinutes(20).toString()));
        assertThat(noSpare.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) noSpare.getBody().get("code")).isEqualTo("NO_SPARE_CAPACITY");
    }

    @Test
    void transfer_after_deadline_marks_cold_chain_breach() {
        Map<String, Object> batchC = planBatch("C-FLO", "V003", "FLOUNDER", "CHILL", 800, 2, false, 0, null);
        String cNo = (String) batchC.get("batchNo");
        inbound(cNo, T0);
        List<Map<String, Object>> tasks = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/power-outage",
                Map.of("locationNo", "CL-2A", "deadlineMin", 30, "at", T0.plusMinutes(10).toString()),
                List.class).getBody();
        String taskNo = (String) tasks.get(0).get("taskNo");
        // 超过冷链时限（deadline 10:40）于 10:50 完成 → 标记违约
        Map<String, Object> done = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/tasks/" + taskNo + "/complete",
                Map.of("at", T0.plusMinutes(50).toString()), Map.class).getBody();
        assertThat(done.get("coldChainBreached")).isEqualTo(true);
        assertThat(taskView(taskNo).get("coldChainBreached")).isEqualTo(true);
    }

    @Test
    void partial_cancel_only_affects_unpicked_remaining() {
        Map<String, Object> batchB = planBatch("B-COD", "V002", "COD", "FROZEN", 1200, 3, false, 0, null);
        String bNo = (String) batchB.get("batchNo");
        inbound(bNo, T0);
        List<String> boxNos = batchBoxes(bNo);
        Map<String, Object> order = createOrder("Y", "Y买家", T0,
                List.of(line(bNo, "COD", "FROZEN", false, 1200, 10)));
        String no = (String) order.get("orderNo");
        picks(no, "CAR-1", List.of(boxNos.get(0)), T0);

        Map<String, Object> cancelled = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/orders/" + no + "/cancel",
                Map.of("kg", 400, "at", T0.plusMinutes(10).toString(), "reason", "买家缩减采购"), Map.class).getBody();
        assertThat(((Number) cancelled.get("cancelledKg")).doubleValue()).isEqualTo(400.0);
        Map<String, Object> detail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + no, Map.class).getBody();
        // 原订单总量 1200 保留，取消量单列；剩余 = 1200 - 已拣 400 - 取消 400 = 400
        assertThat(((Number) detail.get("totalKg")).doubleValue()).isEqualTo(1200.0);
        assertThat(((Number) detail.get("cancelledKg")).doubleValue()).isEqualTo(400.0);
        assertThat(((Number) detail.get("pickedKg")).doubleValue()).isEqualTo(400.0);
        assertThat(((Number) detail.get("remainingKg")).doubleValue()).isEqualTo(400.0);
        assertThat(detail.get("status")).isEqualTo("PARTIALLY_PICKED");
    }

    @Test
    void temp_exceed_freezes_only_target_batch_others_remain_sellable() {
        Map<String, Object> batchA = planBatch("A-COD", "V001", "COD", "FROZEN", 1600, 4, true, 30, null);
        Map<String, Object> batchB = planBatch("B-COD", "V002", "COD", "FROZEN", 1200, 3, false, 0, null);
        String aNo = (String) batchA.get("batchNo");
        String bNo = (String) batchB.get("batchNo");
        inbound(aNo, T0);
        inbound(bNo, T0);
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/batches/" + aNo + "/seal-review",
                Map.of("at", T0.plusMinutes(30).toString()), Map.class);

        // -18℃ 库位温度升到 -10℃ 超限：只冻结 A，生成退检任务
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/temp-readings",
                Map.of("locationNo", "CL-F18", "batchNo", aNo, "readingC", -10, "limitC", -18,
                        "deadlineMin", 20, "at", T0.plusMinutes(40).toString(), "note", "风机故障"), Map.class);
        Map<String, Object> aFrozen = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + aNo, Map.class).getBody();
        assertThat(aFrozen.get("status")).isEqualTo("FROZEN");
        assertThat(((Number) aFrozen.get("availableKg")).doubleValue()).isEqualTo(0.0);
        Map<String, Object> bStill = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + bNo, Map.class).getBody();
        assertThat(bStill.get("status")).isEqualTo("IN_STORAGE");
        assertThat(((Number) bStill.get("availableKg")).doubleValue()).isEqualTo(1200.0);

        List<Map<String, Object>> tasks = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/tasks", List.class).getBody();
        assertThat(tasks).anyMatch(t -> "RETURN_INSPECTION".equals(t.get("taskType"))
                && aNo.equals(t.get("batchNo")) && "OPEN".equals(t.get("status")));

        // 买家交付承诺携带最新批次状态：X（指定 A）暂缓，Y（任一鳕鱼）仍可拣 B
        Map<String, Object> orderX = createOrder("X", "X买家", T0.plusMinutes(45),
                List.of(line(aNo, "COD", "FROZEN", false, 1600, 10)));
        Map<String, Object> orderY = createOrder("Y", "Y买家", T0.plusMinutes(45),
                List.of(line(null, "COD", "FROZEN", true, 1200, 10)));
        Map<String, Object> xDetail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + orderX.get("orderNo"), Map.class).getBody();
        Map<String, Object> yDetail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + orderY.get("orderNo"), Map.class).getBody();
        assertThat((String) xDetail.get("promise")).contains("冻结");
        List<Map<String, Object>> yLines = (List<Map<String, Object>>) yDetail.get("lines");
        assertThat(((Number) yLines.get(0).get("availableStockKg")).doubleValue()).isEqualTo(1200.0);
        // Y 实际能提到 B；X 提 A 被拒
        List<Map<String, Object>> yPicks = picks((String) orderY.get("orderNo"), "CAR-Y", null, T0.plusMinutes(45));
        assertThat(yPicks).allMatch(p -> bNo.equals(p.get("batchNo")));
        ResponseEntity<Map> xBlocked = postForStatus(DISPATCHER, DISPATCHER_PW,
                "/api/cold/orders/" + orderX.get("orderNo") + "/picks",
                Map.of("carNo", "CAR-X", "at", T0.plusMinutes(46).toString()));
        assertThat(xBlocked.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) xBlocked.getBody().get("code")).isEqualTo("BATCH_FROZEN");

        // 退检合格解冻后恢复可售
        as(DISPATCHER, DISPATCHER_PW).postForEntity("/api/cold/batches/" + aNo + "/unfreeze",
                Map.of("at", T0.plusMinutes(60).toString(), "remark", "退检合格"), Map.class);
        Map<String, Object> aBack = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + aNo, Map.class).getBody();
        assertThat(aBack.get("status")).isEqualTo("IN_STORAGE");
    }

    // ---------------- 辅助 ----------------

    private Map<String, Object> planBatch(String key, String vesselNo, String species, String zone,
                                          int kg, int boxes, boolean seal, int sealMin,
                                          LocalDateTime holdUntil) {
        Map<String, Object> body = new HashMap<>();
        body.put("vesselNo", vesselNo);
        body.put("speciesCode", species);
        body.put("zone", zone);
        body.put("totalKg", kg);
        body.put("boxCount", boxes);
        body.put("sealRequired", seal);
        body.put("sealReviewMin", sealMin);
        if (holdUntil != null) {
            body.put("holdUntil", holdUntil.toString());
        }
        Map<String, Object> b = post(DISPATCHER, DISPATCHER_PW, "/api/cold/batches", body);
        assertThat(b.get("batchNo")).as("入库计划 %s 应成功", key).isNotNull();
        return b;
    }

    private void inbound(String batchNo, LocalDateTime at) {
        ResponseEntity<Map> resp = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/batches/" + batchNo + "/inbound", Map.of("at", at.toString()), Map.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private List<String> batchBoxes(String batchNo) {
        Map<String, Object> view = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/batches/" + batchNo, Map.class).getBody();
        List<String> nos = new ArrayList<>();
        for (Map<String, Object> box : (List<Map<String, Object>>) view.get("boxes")) {
            nos.add((String) box.get("boxNo"));
        }
        return nos;
    }

    private Map<String, Object> createOrder(String buyerCode, String buyerName, LocalDateTime readyAt,
                                            List<Map<String, Object>> lines) {
        Map<String, Object> body = new HashMap<>();
        body.put("buyerCode", buyerCode);
        body.put("buyerName", buyerName);
        body.put("readyAt", readyAt.toString());
        body.put("lines", lines);
        return post(DISPATCHER, DISPATCHER_PW, "/api/cold/orders", body);
    }

    private Map<String, Object> line(String batchNo, String species, String zone, boolean any,
                                     int kg, int unitPrice) {
        Map<String, Object> l = new HashMap<>();
        if (batchNo != null) {
            l.put("batchNo", batchNo);
        }
        l.put("speciesCode", species);
        l.put("requiredZone", zone);
        l.put("allowAnyBatch", any);
        l.put("quantityKg", new BigDecimal(kg));
        l.put("unitPriceKg", new BigDecimal(unitPrice));
        return l;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> picks(String orderNo, String carNo, List<String> boxNos, LocalDateTime at) {
        Map<String, Object> body = new HashMap<>();
        body.put("carNo", carNo);
        if (boxNos != null) {
            body.put("boxNos", boxNos);
        }
        body.put("at", at.toString());
        ResponseEntity<List> resp = as(DISPATCHER, DISPATCHER_PW).postForEntity(
                "/api/cold/orders/" + orderNo + "/picks", body, List.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        // 从订单视图返回带 batchNo/pickNo/gateReleased 的拣货视图
        Map<String, Object> detail = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/orders/" + orderNo, Map.class).getBody();
        return ((List<Map<String, Object>>) detail.get("picks")).stream()
                .filter(p -> carNo.equals(p.get("carNo"))).toList();
    }

    private Map<String, Object> location(String locationNo) {
        List<Map<String, Object>> locs = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/locations", List.class).getBody();
        return locs.stream().filter(l -> locationNo.equals(l.get("locationNo"))).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> taskView(String taskNo) {
        List<Map<String, Object>> all = as(DISPATCHER, DISPATCHER_PW)
                .getForEntity("/api/cold/tasks", List.class).getBody();
        return all.stream().filter(t -> taskNo.equals(t.get("taskNo"))).findFirst().orElseThrow();
    }

    private Map<String, Object> timelineInput(LocalDateTime t0, LocalDateTime aHoldUntilOverride) {
        List<Map<String, Object>> batches = new ArrayList<>();
        Map<String, Object> a = new HashMap<>();
        a.put("key", "A-COD");
        a.put("vesselNo", "V001");
        a.put("speciesCode", "COD");
        a.put("zone", "FROZEN");
        a.put("totalKg", 1600);
        a.put("sealRequired", true);
        a.put("sealReviewMin", 30);
        a.put("holdUntil", (aHoldUntilOverride != null ? aHoldUntilOverride : t0.plusMinutes(90)).toString());
        a.put("readyAt", "10:40");
        a.put("buyer", "X");
        batches.add(a);

        batches.add(Map.of("key", "B-COD", "vesselNo", "V002", "speciesCode", "COD", "zone", "FROZEN",
                "totalKg", 1200, "sealRequired", false, "sealReviewMin", 0,
                "holdUntil", t0.plusMinutes(90).toString(), "readyAt", "10:20", "buyer", "Y"));
        batches.add(Map.of("key", "C-FLO", "vesselNo", "V003", "speciesCode", "FLOUNDER", "zone", "CHILL",
                "totalKg", 1000, "sealRequired", false, "sealReviewMin", 0,
                "holdUntil", t0.plusMinutes(90).toString(), "readyAt", "10:00", "buyer", "Z"));
        return Map.of("windowStart", t0.toString(), "loadMin", 10, "cleanupMin", 5, "batches", batches);
    }
}
