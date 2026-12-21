// 三個情境共用的部分：API 呼叫、結果分類、逐級加壓的設定、結果摘要。
//
// 量測只算「情境本身的請求」（下單或查詢活動），開頭建立活動的請求不算進去：
//   requests  每個請求記一筆，用 outcome 標籤區分「狀態碼_錯誤碼」，例如 201、409_sold_out
//   latency   每個請求從送出到收完回應的時間（毫秒）
//   req_start / req_end  每個請求的開始與結束時間點，用來算「第一個請求送出到最後一個請求結束」的時間窗，
//             每秒處理量 = 請求數 ÷ 時間窗，不把建立活動、程式啟動的時間算進去

import http from 'k6/http';
import { fail } from 'k6';
import { Counter, Trend } from 'k6/metrics';

export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const RESULTS_DIR = __ENV.RESULTS_DIR || 'results';

const requests = new Counter('requests');
const latency = new Trend('latency', true);
const reqStart = new Trend('req_start');
const reqEnd = new Trend('req_end');

// 摘要裡逐一列出的結果。不在清單裡的一律記成 other，並把前幾筆印出來，方便追查。
const OUTCOMES = [
  '200',
  '201',
  '409_sold_out',
  '409_order_already_exists',
  '409_activity_not_open',
  '409_idempotency_request_in_progress',
  '400_validation_failed',
  '404_activity_not_found',
  '500_internal_error',
  'network_error',
  'other',
];
const MAX_UNEXPECTED_LOGS = 5;
let unexpectedLogged = 0;

/** 隨機產生 UUID（第 4 版）。每個請求的 X-User-Id 與 Idempotency-Key 都用新的。 */
export function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

function freshHeaders(extra) {
  return Object.assign({ 'X-User-Id': uuid(), 'Idempotency-Key': uuid() }, extra || {});
}

/**
 * 用 API 建立一個「現在已開始」的活動，回傳活動 id。在 setup() 裡呼叫，不算進量測。
 *
 * 開始時間設在一分鐘前、結束時間在一天後，整段壓測期間活動都是開放的。
 */
export function createActivity(label, totalQuota) {
  const now = Date.now();
  const body = {
    // 活動代碼不可重複：加上毫秒時間戳，同一個資料庫重跑也不會撞到
    code: `LT-${label}-${now}`,
    name: `壓測 ${label}`,
    organizerEmail: 'load-test@example.com',
    startsAt: new Date(now - 60 * 1000).toISOString(),
    endsAt: new Date(now + 24 * 60 * 60 * 1000).toISOString(),
    totalQuota: totalQuota,
  };
  const res = http.post(`${BASE_URL}/api/activities`, JSON.stringify(body), {
    headers: freshHeaders({ 'Content-Type': 'application/json' }),
    tags: { name: 'setup: create activity' },
  });
  if (res.status !== 201) {
    fail(`建立活動失敗：HTTP ${res.status} ${res.body}`);
  }
  const id = res.json('id');
  console.log(`[setup] 活動 ${label} 已建立：activityId=${id} totalQuota=${totalQuota}`);
  return id;
}

/** 查詢活動目前的狀態（不算進量測），用來在結束時印出剩餘名額。 */
export function fetchActivity(activityId) {
  const res = http.get(`${BASE_URL}/api/activities/${activityId}`, {
    tags: { name: 'teardown: get activity' },
  });
  return res.status === 200 ? res.json() : null;
}

/** 下一筆訂單，使用者與冪等鍵都是新的。 */
export function placeOrder(activityId) {
  const started = Date.now();
  const res = http.post(`${BASE_URL}/api/activities/${activityId}/orders`, null, {
    headers: freshHeaders(),
    tags: { name: 'POST /api/activities/{id}/orders' },
  });
  record(res, started);
  return res;
}

/** 查詢活動。GET 不看 X-User-Id 與 Idempotency-Key，照樣每次帶新的，讓三個情境的請求形狀一致。 */
export function getActivity(activityId) {
  const started = Date.now();
  const res = http.get(`${BASE_URL}/api/activities/${activityId}`, {
    headers: freshHeaders(),
    tags: { name: 'GET /api/activities/{id}' },
  });
  record(res, started);
  return res;
}

function record(res, started) {
  const outcome = classify(res);
  requests.add(1, { outcome });
  reqStart.add(started);
  reqEnd.add(Date.now());
  // 連線失敗時沒有完整的時間資料，不算進延遲；筆數會出現在 network_error
  if (res.status !== 0) {
    latency.add(res.timings.duration);
  }
}

function classify(res) {
  if (res.status === 0) {
    logUnexpected(`連線失敗：${res.error}`);
    return 'network_error';
  }
  const code = res.headers['X-Error-Code'];
  const outcome = code ? `${res.status}_${code}` : `${res.status}`;
  if (OUTCOMES.includes(outcome) && outcome !== 'other') {
    return outcome;
  }
  logUnexpected(`未預期的回應：HTTP ${res.status} ${res.body}`);
  return 'other';
}

function logUnexpected(message) {
  if (unexpectedLogged < MAX_UNEXPECTED_LOGS) {
    unexpectedLogged++;
    console.warn(message);
  }
}

/**
 * 逐級加壓：每一級是一個固定到達率的情境，一級接一級跑。
 *
 * 「固定到達率」是每秒固定送出 N 個請求，不管前面的請求回來了沒；服務變慢時請求會堆積，
 * 延遲會直接反映出來。k6 的虛擬使用者不夠用時，送不出去的請求記在 dropped_iterations。
 *
 * 環境變數：RATES（每秒請求數，逗號分隔，預設 100,200,400,800）、STAGE_SECONDS（每級秒數，預設 30）、
 * MAX_VUS（每級最多同時幾個虛擬使用者，預設 1000）。
 */
export function steppedScenarios(exec) {
  const rates = (__ENV.RATES || '100,200,400,800').split(',').map((s) => parseInt(s.trim(), 10));
  const seconds = parseInt(__ENV.STAGE_SECONDS || '30', 10);
  const maxVUs = parseInt(__ENV.MAX_VUS || '1000', 10);
  const scenarios = {};
  rates.forEach((rate, i) => {
    scenarios[`rate_${rate}`] = {
      executor: 'constant-arrival-rate',
      exec: exec,
      rate: rate,
      timeUnit: '1s',
      duration: `${seconds}s`,
      startTime: `${i * seconds}s`,
      preAllocatedVUs: Math.min(rate, maxVUs),
      maxVUs: maxVUs,
      // 時間到時還沒回來的請求最多再等 10 秒；這段會跟下一級的開頭重疊
      gracefulStop: '10s',
    };
  });
  return scenarios;
}

/**
 * 組出 k6 的 options。
 *
 * 門檻（thresholds）在這裡有兩個用途：
 * 1. 讓摘要拿得到「依標籤拆開」的數字：k6 只為有設門檻的標籤組合算出個別統計，所以每種組合都掛一個
 *    永遠成立的門檻（例如 count>=0）。
 * 2. 正確性檢查：500、連線失敗、未預期的回應一律要是 0 筆；情境可以再加自己的檢查（例如成功筆數）。
 *    任何一條不成立，k6 結束時回傳非 0 的結束碼。
 */
export function buildOptions(scenarios, extraThresholds) {
  const thresholds = {};
  const add = (key, rule) => {
    thresholds[key] = (thresholds[key] || []).concat([rule]);
  };

  const groups = [''].concat(Object.keys(scenarios).map((name) => `scenario:${name}`));
  for (const group of groups) {
    const suffix = (extra) => {
      const tags = [group, extra].filter((t) => t).join(',');
      return tags ? `{${tags}}` : '';
    };
    add(`requests${suffix()}`, 'count>=0');
    add(`latency${suffix()}`, 'max>=0');
    add(`req_start${suffix()}`, 'min>=0');
    add(`req_end${suffix()}`, 'max>=0');
    for (const outcome of OUTCOMES) {
      add(`requests${suffix(`outcome:${outcome}`)}`, 'count>=0');
    }
    if (group) {
      add(`dropped_iterations${suffix()}`, 'count>=0');
    }
  }
  for (const outcome of ['500_internal_error', 'network_error', 'other']) {
    add(`requests{outcome:${outcome}}`, 'count==0');
  }
  for (const [key, rules] of Object.entries(extraThresholds || {})) {
    rules.forEach((rule) => add(key, rule));
  }

  return {
    scenarios: scenarios,
    thresholds: thresholds,
    summaryTrendStats: ['avg', 'min', 'med', 'p(95)', 'p(99)', 'max'],
    // 自己輸出摘要（handleSummary），不需要 k6 預設的長篇摘要
    summaryTimeUnit: 'ms',
  };
}

/**
 * 產生結果摘要：印在終端機，並寫一份 JSON 到 RESULTS_DIR。
 *
 * 每一組（全部、每一級）列出：請求數、各結果筆數、每秒處理量、延遲 p50 / p95 / p99 / 最大值。
 */
export function buildSummary(data, title, fileName, scenarioNames) {
  const metric = (key) => (data.metrics[key] ? data.metrics[key].values : null);

  const summarize = (label, tag) => {
    const sel = (extra) => {
      const tags = [tag, extra].filter((t) => t).join(',');
      return tags ? `{${tags}}` : '';
    };
    const count = (metric(`requests${sel()}`) || {}).count || 0;
    const start = (metric(`req_start${sel()}`) || {}).min;
    const end = (metric(`req_end${sel()}`) || {}).max;
    const windowSeconds = count > 0 && start && end ? (end - start) / 1000 : null;
    const lat = metric(`latency${sel()}`) || {};
    const outcomes = {};
    for (const outcome of OUTCOMES) {
      const n = (metric(`requests${sel(`outcome:${outcome}`)}`) || {}).count || 0;
      if (n > 0) {
        outcomes[outcome] = n;
      }
    }
    const dropped = tag ? (metric(`dropped_iterations${sel()}`) || {}).count || 0 : null;
    return {
      label: label,
      requests: count,
      outcomes: outcomes,
      windowSeconds: windowSeconds,
      throughputPerSecond: windowSeconds ? count / windowSeconds : null,
      latencyMs: {
        p50: lat.med,
        p95: lat['p(95)'],
        p99: lat['p(99)'],
        max: lat.max,
      },
      droppedIterations: dropped,
    };
  };

  const groups = [summarize('全部', '')].concat(
    (scenarioNames || []).map((name) => summarize(name, `scenario:${name}`)),
  );
  const failedThresholds = Object.entries(data.metrics)
    .filter(([, m]) => m.thresholds && Object.values(m.thresholds).some((t) => !t.ok))
    .map(([key]) => key);

  const result = {
    title: title,
    baseUrl: BASE_URL,
    env: {
      RATES: __ENV.RATES || null,
      STAGE_SECONDS: __ENV.STAGE_SECONDS || null,
      MAX_VUS: __ENV.MAX_VUS || null,
      USERS: __ENV.USERS || null,
      VUS: __ENV.VUS || null,
      QUOTA: __ENV.QUOTA || null,
    },
    finishedAt: new Date().toISOString(),
    groups: groups,
    failedThresholds: failedThresholds,
  };

  const stamp = result.finishedAt.replace(/[:.]/g, '-');
  return {
    stdout: formatText(result),
    [`${RESULTS_DIR}/${fileName}-${stamp}.json`]: JSON.stringify(result, null, 2),
  };
}

function formatText(result) {
  const fmt = (v, digits) => (v === null || v === undefined ? '-' : v.toFixed(digits));
  const lines = ['', `===== ${result.title} =====`];
  for (const g of result.groups) {
    lines.push('');
    lines.push(`[${g.label}]`);
    lines.push(`  總請求數    ${g.requests}`);
    const outcomes = Object.entries(g.outcomes)
      .map(([k, v]) => `${k}=${v}`)
      .join('  ');
    lines.push(`  結果        ${outcomes || '-'}`);
    lines.push(
      `  每秒處理量  ${fmt(g.throughputPerSecond, 1)}（${g.requests} 筆 ÷ ${fmt(g.windowSeconds, 2)} 秒）`,
    );
    lines.push(
      `  延遲（ms）  p50=${fmt(g.latencyMs.p50, 1)}  p95=${fmt(g.latencyMs.p95, 1)}  ` +
        `p99=${fmt(g.latencyMs.p99, 1)}  max=${fmt(g.latencyMs.max, 1)}`,
    );
    if (g.droppedIterations !== null) {
      lines.push(`  送不出去    ${g.droppedIterations}（dropped_iterations，k6 的虛擬使用者不夠用）`);
    }
  }
  lines.push('');
  lines.push(
    result.failedThresholds.length === 0
      ? '正確性檢查：全部通過'
      : `正確性檢查未通過：${result.failedThresholds.join(', ')}`,
  );
  lines.push('');
  return lines.join('\n');
}
