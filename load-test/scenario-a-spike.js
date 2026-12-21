// 情境 A：搶購尖峰。
//
// 名額 QUOTA（預設 100）的活動，USERS（預設 5,000）個不同的使用者在短時間內各下一筆訂單。
// 看的是正確性（剛好成立 QUOTA 筆，其餘全部 409 sold_out）與尖峰下的延遲。
//
// 執行方式：USERS 個請求由 VUS（預設 500）個虛擬使用者分著送，每個虛擬使用者送完一筆馬上送下一筆。
// 跑完後用 verify.sql 到資料庫核對。

import {
  buildOptions,
  buildSummary,
  createActivity,
  fetchActivity,
  placeOrder,
} from './lib/common.js';

const QUOTA = parseInt(__ENV.QUOTA || '100', 10);
const USERS = parseInt(__ENV.USERS || '5000', 10);
const VUS = parseInt(__ENV.VUS || '500', 10);

const scenarios = {
  spike: {
    executor: 'shared-iterations',
    exec: 'order',
    vus: VUS,
    iterations: USERS,
    maxDuration: '5m',
  },
};

export const options = buildOptions(scenarios, {
  // 正確性：成功筆數剛好等於名額，其餘全部是 sold_out
  'requests{outcome:201}': [`count==${QUOTA}`],
  'requests{outcome:409_sold_out}': [`count==${USERS - QUOTA}`],
});

export function setup() {
  return { activityId: createActivity('A', QUOTA) };
}

export function order(data) {
  placeOrder(data.activityId);
}

export function teardown(data) {
  const activity = fetchActivity(data.activityId);
  console.log(
    `[teardown] activityId=${data.activityId} remainingQuota=${activity ? activity.remainingQuota : '查詢失敗'}` +
      '（請用這個 activityId 執行 verify.sql）',
  );
}

export function handleSummary(data) {
  return buildSummary(data, `情境 A：搶購尖峰（名額 ${QUOTA}、${USERS} 人、${VUS} 個虛擬使用者）`, 'scenario-a', []);
}
