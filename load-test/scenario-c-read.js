// 情境 C：讀取基準。
//
// 對 GET /api/activities/{id} 持續施壓，沒有任何寫入，當作情境 B 的對照。
// 跟情境 B 用同樣的逐級到達率（預設每秒 100、200、400、800 筆，各 30 秒），每一級可以直接對照。

import {
  buildOptions,
  buildSummary,
  createActivity,
  getActivity,
  steppedScenarios,
} from './lib/common.js';

const scenarios = steppedScenarios('read');

export const options = buildOptions(scenarios, {});

export function setup() {
  return { activityId: createActivity('C', 100) };
}

export function read(data) {
  getActivity(data.activityId);
}

export function handleSummary(data) {
  return buildSummary(data, '情境 C：讀取基準（GET /api/activities/{id}，逐級加壓）', 'scenario-c', Object.keys(scenarios));
}
