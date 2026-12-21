// 情境 B：持續成交。
//
// 名額 QUOTA（預設 1,000,000）的活動，名額遠大於總請求數，下單全部會成功。
// 用固定到達率逐級加壓（預設每秒 100、200、400、800 筆，各 30 秒），找出延遲開始明顯變差的那一級。
//
// 每一筆成功的下單都要更新 activity 表的同一列（remaining_quota - 1），
// 所以這個情境量的是「同一列被更新」的上限。

import {
  buildOptions,
  buildSummary,
  createActivity,
  placeOrder,
  steppedScenarios,
} from './lib/common.js';

const QUOTA = parseInt(__ENV.QUOTA || '1000000', 10);

const scenarios = steppedScenarios('order');

export const options = buildOptions(scenarios, {
  // 名額夠大，不應該出現 sold_out
  'requests{outcome:409_sold_out}': ['count==0'],
});

export function setup() {
  return { activityId: createActivity('B', QUOTA) };
}

export function order(data) {
  placeOrder(data.activityId);
}

export function handleSummary(data) {
  return buildSummary(
    data,
    `情境 B：持續成交（名額 ${QUOTA}，逐級加壓）`,
    'scenario-b',
    Object.keys(scenarios),
  );
}
