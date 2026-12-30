#!/usr/bin/env node
// Moves the Jira issue whose task started this run to its next status
// category, through Tessl's run transition operation, and prints one JSON line
// `{outcome}` or `{outcome, reason}`. `start` moves a To Do issue to In
// Progress; `blocked` moves an In Progress issue back to To Do. Tessl decides
// the site, the issue, the credential and which transition from the run's
// own key, and leaves the issue alone unless exactly one transition fits.
// Every call for a move names the same operation, so a retry after a lost
// answer or a `pending` one joins the first and never moves the issue twice.
// Exit 0 means `transitioned`; exit 1 means `skipped` or no answer. Either way
// the run carries on.
//
// Usage: transition-issue.mjs start|blocked
// Reads TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID and TESSL_TOKEN from the
// environment.

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

/** The one operation each move is, so a run makes each move at most once. */
export const OPERATION_IDS = {
  start: 'transition-start',
  blocked: 'transition-blocked',
};
const MAX_ATTEMPTS = 24;
const RETRY_DELAY_MS = 5_000;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// One call: the final answer, or `retry` when asking again with the same
// operation can still get one.
async function postOnce({ url, token, body }, fetchImpl) {
  let response;
  try {
    response = await fetchImpl(url, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
      },
      body,
    });
  } catch {
    return { retry: 'no answer from Tessl' };
  }
  if (response.status === 404) {
    return {
      outcome: 'skipped',
      reason: 'Tessl does not let this run move its issue',
    };
  }
  if (response.status === 400 || response.status === 409) {
    return {
      outcome: 'skipped',
      reason: `Tessl refused the request (${response.status})`,
    };
  }
  if (response.status >= 500 || response.status === 429) {
    return { retry: `Tessl answered ${response.status}` };
  }
  let data;
  try {
    data = (await response.json())?.data;
  } catch {
    return { retry: 'an unreadable answer' };
  }
  if (data?.outcome === 'pending') return { retry: 'still moving' };
  if (data?.outcome === 'transitioned') return { outcome: 'transitioned' };
  if (data?.outcome === 'skipped' && typeof data.reason === 'string') {
    return { outcome: 'skipped', reason: data.reason };
  }
  return { retry: `an unexpected answer (${response.status})` };
}

export async function transitionIssue(
  { apiBaseUrl, launchRunId, token, move },
  { fetchImpl = fetch, delay = sleep, attempts = MAX_ATTEMPTS } = {},
) {
  const request = {
    url: `${apiBaseUrl.replace(/\/+$/, '')}/experimental/launch-runs/${encodeURIComponent(launchRunId)}/jira-issue-transitions`,
    token,
    body: JSON.stringify({ operationId: OPERATION_IDS[move], move }),
  };
  let last = 'no answer from Tessl';
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    const answer = await postOnce(request, fetchImpl);
    if (answer.outcome) return answer;
    last = answer.retry;
    if (attempt < attempts) await delay(RETRY_DELAY_MS);
  }
  return { outcome: 'skipped', reason: `gave up after ${last}` };
}

async function main() {
  const { TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID, TESSL_TOKEN } = process.env;
  const args = process.argv.slice(2);
  const [move] = args;
  if (args.length !== 1 || !Object.hasOwn(OPERATION_IDS, move)) {
    console.error('usage: transition-issue.mjs start|blocked');
    process.exit(2);
  }
  if (!TESSL_API_BASE_URL || !TESSL_LAUNCH_RUN_ID || !TESSL_TOKEN) {
    console.log(
      JSON.stringify({
        outcome: 'skipped',
        reason:
          'TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID or TESSL_TOKEN is not set',
      }),
    );
    process.exit(1);
  }
  const answer = await transitionIssue({
    apiBaseUrl: TESSL_API_BASE_URL,
    launchRunId: TESSL_LAUNCH_RUN_ID,
    token: TESSL_TOKEN,
    move,
  });
  console.log(JSON.stringify(answer));
  process.exit(answer.outcome === 'transitioned' ? 0 : 1);
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
)
  await main();
