-- 冷库仓储模块：温区库位、卸货批次/箱码、封签复核、库位移动、买家订单、付款、门岗出库、
-- 转仓/退检任务、温度监测与通知。
-- 入库计划采用“同等级货共用库位（SHARED）”为实现方选定模式；独占（EXCLUSIVE）方案由时序推演接口重算对比。

-- 温区库位：2℃ 库位两格各 2 吨、-18℃ 库位一格 3 吨、待检区一格（拒收箱保留来源）
CREATE TABLE cold_locations (
    id           BIGSERIAL PRIMARY KEY,
    location_no  VARCHAR(32) NOT NULL UNIQUE,
    name         VARCHAR(128) NOT NULL,
    zone         VARCHAR(16) NOT NULL, -- CHILL 冷藏(2℃) / FROZEN 冷冻(-18℃) / QUARANTINE 待检区
    temp_c       NUMERIC(4,1) NOT NULL,
    capacity_kg  NUMERIC(14,2),         -- 待检区不限容量，可为 NULL
    active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP NOT NULL DEFAULT now()
);

-- 卸货批次：来源航次/卸货记录清楚，按要求温区入库；封签复核通过前不可拣货
CREATE TABLE cold_batches (
    id               BIGSERIAL PRIMARY KEY,
    batch_no         VARCHAR(32) NOT NULL UNIQUE,
    voyage_id        BIGINT REFERENCES voyages(id),
    unload_record_id BIGINT REFERENCES unload_records(id),
    vessel_no        VARCHAR(32),
    species_code     VARCHAR(16) NOT NULL,
    zone             VARCHAR(16) NOT NULL,
    required_temp_c  NUMERIC(4,1) NOT NULL,
    total_kg         NUMERIC(14,2) NOT NULL,
    box_count        INT NOT NULL,
    seal_required    BOOLEAN NOT NULL DEFAULT TRUE,
    seal_review_min  INT NOT NULL DEFAULT 0, -- 封签复核所需分钟（如 A 批 30 分钟）
    hold_until       TIMESTAMP,        -- 温控船舱/暂存允许保留到的时刻，逾期须重算方案
    status           VARCHAR(16) NOT NULL, -- PLANNED / IN_STORAGE / FROZEN
    planned_location_id BIGINT REFERENCES cold_locations(id),
    inbound_at       TIMESTAMP,
    created_at       TIMESTAMP NOT NULL DEFAULT now(),
    version          BIGINT NOT NULL DEFAULT 0
);

-- 箱码：逐箱挂来源批次与当前库位；共库拣货必须逐箱核对航次/批次
CREATE TABLE cold_boxes (
    id          BIGSERIAL PRIMARY KEY,
    box_no      VARCHAR(40) NOT NULL UNIQUE,
    batch_id    BIGINT NOT NULL REFERENCES cold_batches(id),
    location_id BIGINT REFERENCES cold_locations(id),
    weight_kg   NUMERIC(14,2) NOT NULL,
    status      VARCHAR(16) NOT NULL, -- IN_STORAGE / PICKED / REJECTED / RETURNED
    picked_order_id BIGINT,
    created_at  TIMESTAMP NOT NULL DEFAULT now(),
    version     BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_box_batch ON cold_boxes (batch_id);
CREATE INDEX idx_box_location ON cold_boxes (location_id);

-- 封签复核：A 批次入库后需 30 分钟复核；复核期内该批次箱不可被共享库位策略拣出
CREATE TABLE seal_reviews (
    id           BIGSERIAL PRIMARY KEY,
    batch_id     BIGINT NOT NULL UNIQUE REFERENCES cold_batches(id),
    required     BOOLEAN NOT NULL,
    status       VARCHAR(16) NOT NULL, -- PENDING / PASSED / FAILED
    requested_at TIMESTAMP NOT NULL,
    completed_at TIMESTAMP,
    reviewer     VARCHAR(64),
    remark       VARCHAR(255)
);

-- 库位移动单（只追加）：入库、转仓、拒收进待检区、退货回库均留痕，原提货记录不被改写
CREATE TABLE location_moves (
    id                 BIGSERIAL PRIMARY KEY,
    box_id             BIGINT NOT NULL REFERENCES cold_boxes(id),
    batch_id           BIGINT NOT NULL REFERENCES cold_batches(id),
    from_location_id   BIGINT REFERENCES cold_locations(id),
    to_location_id     BIGINT NOT NULL REFERENCES cold_locations(id),
    reason             VARCHAR(24) NOT NULL, -- INBOUND/MANUAL/POWER_OUTAGE/TEMPERATURE/QUARANTINE/RETURN
    task_id            BIGINT,
    moved_at           TIMESTAMP NOT NULL,
    actor              VARCHAR(64),
    created_at         TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_move_batch ON location_moves (batch_id);

-- 买家订单：X 只收指定批次；Y 可接任一鳕鱼批次（allow_any_batch=true）
CREATE TABLE buyer_orders (
    id            BIGSERIAL PRIMARY KEY,
    order_no      VARCHAR(32) NOT NULL UNIQUE,
    buyer_code    VARCHAR(32) NOT NULL,
    buyer_name    VARCHAR(128) NOT NULL,
    ready_at      TIMESTAMP,          -- 买家最早可提货时刻（如 Y 10:20、X 10:40 后）
    status        VARCHAR(24) NOT NULL, -- CREATED/PARTIALLY_PICKED/PICKED/PARTIALLY_CANCELLED/CANCELLED
    total_kg      NUMERIC(14,2) NOT NULL DEFAULT 0,
    picked_kg     NUMERIC(14,2) NOT NULL DEFAULT 0,
    cancelled_kg  NUMERIC(14,2) NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT now(),
    version       BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE buyer_order_lines (
    id               BIGSERIAL PRIMARY KEY,
    order_id         BIGINT NOT NULL REFERENCES buyer_orders(id),
    batch_id         BIGINT REFERENCES cold_batches(id), -- NULL 且 allow_any_batch=TRUE 表示同温区同物种任一批次
    species_code     VARCHAR(16) NOT NULL,
    required_zone    VARCHAR(16) NOT NULL,
    allow_any_batch  BOOLEAN NOT NULL DEFAULT FALSE,
    quantity_kg      NUMERIC(14,2) NOT NULL,
    unit_price_kg    NUMERIC(14,2) NOT NULL DEFAULT 0,
    picked_kg        NUMERIC(14,2) NOT NULL DEFAULT 0,
    status           VARCHAR(16) NOT NULL -- PLANNED / PICKED / CANCELLED
);
CREATE INDEX idx_order_line_order ON buyer_order_lines (order_id);

-- 付款/退款（只追加）：门岗按累计付款 vs 累计放行货值校验
CREATE TABLE payments (
    id          BIGSERIAL PRIMARY KEY,
    order_id    BIGINT NOT NULL REFERENCES buyer_orders(id),
    entry_type  VARCHAR(16) NOT NULL, -- PAYMENT / REFUND
    amount      NUMERIC(14,2) NOT NULL,
    paid_at     TIMESTAMP NOT NULL,
    actor       VARCHAR(64),
    remark      VARCHAR(255),
    created_at  TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_payment_order ON payments (order_id);

-- 逐箱拣货记录（只追加）：分两车提货逐车扣箱；拒收与退货只新增记录，不改写原行
CREATE TABLE outbound_picks (
    id               BIGSERIAL PRIMARY KEY,
    pick_no          VARCHAR(40) NOT NULL UNIQUE,
    order_id         BIGINT NOT NULL REFERENCES buyer_orders(id),
    line_id          BIGINT NOT NULL REFERENCES buyer_order_lines(id),
    box_id           BIGINT NOT NULL REFERENCES cold_boxes(id),
    batch_id         BIGINT NOT NULL REFERENCES cold_batches(id),
    car_no           VARCHAR(32) NOT NULL,
    gate_release_id  BIGINT,
    picked_at        TIMESTAMP NOT NULL,
    actor            VARCHAR(64),
    created_at       TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_pick_order ON outbound_picks (order_id);

-- 门岗放行：一车一单，校验付款与拣货箱
CREATE TABLE gate_releases (
    id           BIGSERIAL PRIMARY KEY,
    release_no   VARCHAR(40) NOT NULL UNIQUE,
    order_id     BIGINT NOT NULL REFERENCES buyer_orders(id),
    car_no       VARCHAR(32) NOT NULL,
    status       VARCHAR(16) NOT NULL, -- PENDING / RELEASED
    released_at  TIMESTAMP,
    actor        VARCHAR(64),
    remark       VARCHAR(255),
    created_at   TIMESTAMP NOT NULL DEFAULT now()
);

-- 退货：门岗已出库后的退回，保留来源并退款；原 outbound_picks 行不变
CREATE TABLE order_returns (
    id             BIGSERIAL PRIMARY KEY,
    order_id       BIGINT NOT NULL REFERENCES buyer_orders(id),
    pick_id        BIGINT NOT NULL REFERENCES outbound_picks(id),
    box_id         BIGINT NOT NULL REFERENCES cold_boxes(id),
    location_id    BIGINT NOT NULL REFERENCES cold_locations(id),
    refund_amount  NUMERIC(14,2) NOT NULL DEFAULT 0,
    reason         VARCHAR(255),
    returned_at    TIMESTAMP NOT NULL,
    actor          VARCHAR(64),
    created_at     TIMESTAMP NOT NULL DEFAULT now()
);

-- 仓内任务：停电转仓 / 温度超限退检；带冷链时限，逾期完成标记 breached
CREATE TABLE warehouse_tasks (
    id                   BIGSERIAL PRIMARY KEY,
    task_no              VARCHAR(40) NOT NULL UNIQUE,
    task_type            VARCHAR(24) NOT NULL, -- TRANSFER / RETURN_INSPECTION
    status               VARCHAR(16) NOT NULL, -- OPEN / DONE / CANCELLED
    reason               VARCHAR(24) NOT NULL,
    batch_id             BIGINT REFERENCES cold_batches(id),
    from_location_id     BIGINT REFERENCES cold_locations(id),
    to_location_id       BIGINT REFERENCES cold_locations(id),
    deadline_at          TIMESTAMP,
    completed_at         TIMESTAMP,
    cold_chain_breached  BOOLEAN NOT NULL DEFAULT FALSE,
    detail               VARCHAR(512),
    created_at           TIMESTAMP NOT NULL DEFAULT now()
);

-- 温度监测：超限即冻结对应批次并生成转仓/退检任务，其他来源批次继续可售
CREATE TABLE temp_readings (
    id           BIGSERIAL PRIMARY KEY,
    location_id  BIGINT REFERENCES cold_locations(id),
    batch_id     BIGINT REFERENCES cold_batches(id),
    reading_c    NUMERIC(4,1) NOT NULL,
    limit_c      NUMERIC(4,1) NOT NULL,
    exceeded     BOOLEAN NOT NULL,
    occurred_at  TIMESTAMP NOT NULL,
    note         VARCHAR(255),
    created_at   TIMESTAMP NOT NULL DEFAULT now()
);

-- 冷库通知：批次状态、订单变化、任务与门岗事件
CREATE TABLE cold_notifications (
    id          BIGSERIAL PRIMARY KEY,
    type        VARCHAR(32) NOT NULL,
    message     VARCHAR(512) NOT NULL,
    batch_id    BIGINT,
    order_id    BIGINT,
    created_at  TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_cold_notify_batch ON cold_notifications (batch_id);
CREATE INDEX idx_cold_notify_order ON cold_notifications (order_id);

-- 种子库位：两个 2℃ 库位各 2 吨、一个 -18℃ 库位 3 吨、一个待检区
INSERT INTO cold_locations (location_no, name, zone, temp_c, capacity_kg) VALUES
 ('CL-2A',  '2℃库位A', 'CHILL',      2.0, 2000.00),
 ('CL-2B',  '2℃库位B', 'CHILL',      2.0, 2000.00),
 ('CL-F18', '-18℃冷冻库位', 'FROZEN', -18.0, 3000.00),
 ('CL-QA',  '待检区',   'QUARANTINE', 2.0, NULL);
