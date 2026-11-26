#!/usr/bin/env bash
# 冷库仓储冒烟：10:00 全空场景共库实际入出库 + 两方案时序对比 + 异常处置
set -euo pipefail
BASE=http://localhost:8080
AUTH='-u dispatcher:dispatcher123'
T0='2026-11-26T10:00:00'
j() { jq -r "$@"; }

echo "===== 0. 两方案时序推演（不落库） ====="
CMP=$(curl -s $AUTH -X POST "$BASE/api/cold/timeline/compare" -H 'Content-Type: application/json' -d '{
  "windowStart":"'"$T0"'","loadMin":10,"cleanupMin":5,
  "batches":[
    {"key":"A-COD","vesselNo":"V001","speciesCode":"COD","zone":"FROZEN","totalKg":1600,"sealRequired":true,"sealReviewMin":30,"holdUntil":"2026-11-26T11:30:00","readyAt":"10:40","buyer":"X"},
    {"key":"B-COD","vesselNo":"V002","speciesCode":"COD","zone":"FROZEN","totalKg":1200,"sealRequired":false,"sealReviewMin":0,"holdUntil":"2026-11-26T11:30:00","readyAt":"10:20","buyer":"Y"},
    {"key":"C-FLO","vesselNo":"V003","speciesCode":"FLOUNDER","zone":"CHILL","totalKg":1000,"sealRequired":false,"sealReviewMin":0,"holdUntil":"2026-11-26T11:30:00","readyAt":"10:00","buyer":"Z"}
  ]}')
echo "共库 X取得A: $(echo "$CMP" | j -r '.shared.buyerXReceivesAt')  A等待: $(echo "$CMP" | j -r '.shared.vesselAWaitMin') 分钟"
echo "独占 X取得A: $(echo "$CMP" | j -r '.exclusive.buyerXReceivesAt')  A等待: $(echo "$CMP" | j -r '.exclusive.vesselAWaitMin') 分钟"

echo; echo "===== 1. 入库计划（共库自动选格） ====="
A=$(curl -s $AUTH -X POST "$BASE/api/cold/batches" -H 'Content-Type: application/json' -d '{"vesselNo":"V001","speciesCode":"COD","zone":"FROZEN","totalKg":1600,"boxCount":4,"sealRequired":true,"sealReviewMin":30,"holdUntil":"2026-11-26T11:30:00"}')
B=$(curl -s $AUTH -X POST "$BASE/api/cold/batches" -H 'Content-Type: application/json' -d '{"vesselNo":"V002","speciesCode":"COD","zone":"FROZEN","totalKg":1200,"boxCount":3,"sealRequired":false,"sealReviewMin":0}')
C=$(curl -s $AUTH -X POST "$BASE/api/cold/batches" -H 'Content-Type: application/json' -d '{"vesselNo":"V003","speciesCode":"FLOUNDER","zone":"CHILL","totalKg":1000,"boxCount":2,"sealRequired":false,"sealReviewMin":0}')
AN=$(echo "$A" | j -r '.batchNo'); BN=$(echo "$B" | j -r '.batchNo'); CN=$(echo "$C" | j -r '.batchNo')
echo "批次 A=$AN B=$BN C=$CN"
for n in "$AN" "$BN" "$CN"; do
  curl -s $AUTH -X POST "$BASE/api/cold/batches/$n/inbound" -H 'Content-Type: application/json' -d "{\"at\":\"$T0\"}" > /dev/null
done
echo "入库后库位占用："
curl -s $AUTH "$BASE/api/cold/locations" | jq -r '.[] | "  \(.locationNo) \(.zone) 已占 \(.usedKg)kg / 容量 \(.capacityKg // "不限")kg"'

echo; echo "===== 2. 封签期 A 不可拣，B 先交 Y ====="
echo "A 可拣量: $(curl -s $AUTH "$BASE/api/cold/batches/$AN" | j -r '.availableKg')kg  封签: $(curl -s $AUTH "$BASE/api/cold/batches/$AN" | j -r '.sealStatus')"
OY=$(curl -s $AUTH -X POST "$BASE/api/cold/orders" -H 'Content-Type: application/json' -d '{"buyerCode":"Y","buyerName":"Y买家","readyAt":"2026-11-26T10:20:00","lines":[{"speciesCode":"COD","requiredZone":"FROZEN","allowAnyBatch":true,"quantityKg":1200,"unitPriceKg":10}]}')
OYN=$(echo "$OY" | j -r '.orderNo')
curl -s $AUTH -X POST "$BASE/api/cold/orders/$OYN/picks" -H 'Content-Type: application/json' -d "{\"carNo\":\"CAR-Y\",\"at\":\"2026-11-26T10:20:00\"}" > /dev/null
echo "Y 拣货批次（应全部为 B=$BN）："
curl -s $AUTH "$BASE/api/cold/orders/$OYN" | jq -r '.picks[] | "  \(.boxNo) <- \(.batchNo)"'

echo; echo "===== 3. A 10:30 复核通过，X 10:40 取得 A ====="
curl -s $AUTH -X POST "$BASE/api/cold/batches/$AN/seal-review" -H 'Content-Type: application/json' -d '{"at":"2026-11-26T10:30:00"}' > /dev/null
OX=$(curl -s $AUTH -X POST "$BASE/api/cold/orders" -H 'Content-Type: application/json' -d "{\"buyerCode\":\"X\",\"buyerName\":\"X买家\",\"readyAt\":\"2026-11-26T10:40:00\",\"lines\":[{\"batchNo\":\"$AN\",\"speciesCode\":\"COD\",\"requiredZone\":\"FROZEN\",\"allowAnyBatch\":false,\"quantityKg\":1600,\"unitPriceKg\":10}]}")
OXN=$(echo "$OX" | j -r '.orderNo')
curl -s $AUTH -X POST "$BASE/api/cold/orders/$OXN/picks" -H 'Content-Type: application/json' -d '{"carNo":"CAR-X","at":"2026-11-26T10:40:00"}' > /dev/null
echo "X 订单状态: $(curl -s $AUTH "$BASE/api/cold/orders/$OXN" | j -r '.status')  交付承诺: $(curl -s $AUTH "$BASE/api/cold/orders/$OXN" | j -r '.promise')"
echo "最终库位："
curl -s $AUTH "$BASE/api/cold/locations" | jq -r '.[] | "  \(.locationNo) 已占 \(.usedKg)kg"'

echo; echo "===== 4. 付款与门岗放行（先不足后补足） ====="
curl -s $AUTH -X POST "$BASE/api/cold/orders/$OYN/payments" -H 'Content-Type: application/json' -d '{"amount":1000,"at":"2026-11-26T10:25:00"}' > /dev/null
echo "付款不足时门岗: $(curl -s -o /dev/null -w '%{http_code}' $AUTH -X POST "$BASE/api/cold/orders/$OYN/cars/CAR-Y/gate-release" -H 'Content-Type: application/json' -d '{"at":"2026-11-26T10:30:00"}') (期望 409)"
curl -s $AUTH -X POST "$BASE/api/cold/orders/$OYN/payments" -H 'Content-Type: application/json' -d '{"amount":11000,"at":"2026-11-26T10:31:00"}' > /dev/null
echo "补足后门岗: $(curl -s $AUTH -X POST "$BASE/api/cold/orders/$OYN/cars/CAR-Y/gate-release" -H 'Content-Type: application/json' -d '{"at":"2026-11-26T10:32:00"}' | j -r '.status') (期望 RELEASED)"

echo; echo "===== 5. 温度超限：只冻结 B，其他批次继续可售 ====="
curl -s $AUTH -X POST "$BASE/api/cold/temp-readings" -H 'Content-Type: application/json' -d "{\"locationNo\":\"CL-F18\",\"batchNo\":\"$BN\",\"readingC\":-10,\"limitC\":-18,\"deadlineMin\":20,\"at\":\"2026-11-26T11:00:00\",\"note\":\"风机故障\"}" > /dev/null
echo "B 状态: $(curl -s $AUTH "$BASE/api/cold/batches/$BN" | j -r '.status')  可拣: $(curl -s $AUTH "$BASE/api/cold/batches/$BN" | j -r '.availableKg')kg"
echo "退检任务: $(curl -s $AUTH "$BASE/api/cold/tasks" | jq -r '.[] | select(.taskType=="RETURN_INSPECTION") | .taskNo + " feasible=" + (.feasible|tostring)')"

echo; echo "===== 6. 停电转仓（2℃ 格 CL-2A -> CL-2B）与冷链时限 ====="
TASK=$(curl -s $AUTH -X POST "$BASE/api/cold/power-outage" -H 'Content-Type: application/json' -d '{"locationNo":"CL-2A","deadlineMin":30,"at":"2026-11-26T11:10:00"}' | jq -r '.[0].taskNo')
echo "转仓任务 $TASK 可行性: $(curl -s $AUTH "$BASE/api/cold/tasks" | jq -r ".[] | select(.taskNo==\"$TASK\") | .feasible")"
curl -s $AUTH -X POST "$BASE/api/cold/tasks/$TASK/complete" -H 'Content-Type: application/json' -d '{"at":"2026-11-26T11:25:00"}' | jq -r '"完成状态: \(.status) 冷链违约: \(.coldChainBreached)"'
echo "C 批次移动履历:"
curl -s $AUTH "$BASE/api/cold/batches/$CN/moves" | jq -r '.[] | "  \(.movedAt) \(.reason)"'

echo; echo "===== 7. 通知摘要 ====="
curl -s $AUTH "$BASE/api/cold/notifications" | jq -r '.[] | "  [\(.type)] \(.message)"' | head -12
echo; echo "SMOKE DONE"
