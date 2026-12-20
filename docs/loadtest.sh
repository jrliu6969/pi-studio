#!/usr/bin/env bash
# ============================================================
# PI Studio 轻量压测脚本（仅依赖 curl + date + awk，无需 JMeter）
# 用法：BASE_URL=http://localhost:8080 CONCURRENCY=5 ROUNDS=20 ./docs/loadtest.sh
# 说明：默认打 /flower/health（无外部依赖、始终 UP，不消耗 AI 额度）。
#       注意 /actuator/health 在 DASHSCOPE_API_KEY 未配置时会因 dashScope 指示灯 DOWN 而返回 503，
#       但 liveness/readiness 分组探针不含该指示灯，不影响实际服务可用性。
#       若要测识花/问答，请自换 PATH_UNDER_TEST 并自备参数。
# ============================================================
set -u
BASE_URL="${BASE_URL:-http://localhost:8080}"
PATH_UNDER_TEST="${PATH_UNDER_TEST:-/flower/health}"
CONCURRENCY="${CONCURRENCY:-5}"
ROUNDS="${ROUNDS:-20}"

# 并发子进程无法把变量写回父 shell，改用临时文件汇总结果
RESULT_DIR="$(mktemp -d)"
# 临时结果交给系统回收，不做 rm -rf：部分工具环境会拦截带盘符的删除路径

START=$(date +%s%3N)

run_round() {
  local id="$1"
  # 同时记录 HTTP 码与耗时（秒）
  local result
  result=$(curl -s -o /dev/null -w "%{http_code} %{time_total}" --max-time 10 \
    "${BASE_URL}${PATH_UNDER_TEST}" 2>/dev/null || echo "000 0")
  printf '%s\n' "$result" > "${RESULT_DIR}/${id}"
}

echo "压测目标: ${BASE_URL}${PATH_UNDER_TEST} | 并发=${CONCURRENCY} | 总请求=$((CONCURRENCY*ROUNDS))"

# 后台并发执行，每轮等待全部完成再进入下一轮
for ((r=1; r<=ROUNDS; r++)); do
  pids=""
  for ((c=1; c<=CONCURRENCY; c++)); do
    run_round "${r}_${c}" &
    pids="$pids $!"
  done
  for p in $pids; do wait "$p" 2>/dev/null || true; done
done

END=$(date +%s%3N)
DURATION_MS=$((END-START))

STATS=$(awk '{if($1=="200")s++;else f++;t+=$2;if($2>max)max=$2;n++}END{printf "%d %d %d %.3f %.3f",s+0,f+0,n+0,t+0,max+0}' "${RESULT_DIR}"/*)
read -r SUCCESS FAIL TOTAL SUM_COST MAX_COST <<< "$STATS"
AVG_COST=$(awk -v t="$SUM_COST" -v n="$TOTAL" 'BEGIN{if(n>0)printf "%.3f",t/n;else printf "0.000"}')

QPS=0
if [ "$DURATION_MS" -gt 0 ]; then
  QPS=$(awk -v n="$TOTAL" -v d="$DURATION_MS" 'BEGIN{printf "%.2f", n*1000/d}')
fi

echo "------------------------------------"
echo "完成: 成功=$SUCCESS 失败=$FAIL 总计=$TOTAL"
echo "耗时: ${DURATION_MS} ms | 吞吐 ≈ ${QPS} req/s | 单请求平均 ${AVG_COST}s / 最大 ${MAX_COST}s"
