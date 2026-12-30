#!/usr/bin/env node
// Reads the Jira issue whose task started this run as Jira holds it now,
// through Tessl's run issue read, and prints one JSON line. Tessl decides the
// site, the issue, the credential and whether the run may still act on it
// from the run's own key; the run names nothing else. The read stores
// nothing and starts no work, so asking again is safe.
//
// The line is Tessl's answer:
//   {"outcome":"current","issue":{summary,description},"comments":{...}}
//   {"outcome":"withdrawn"}    Tessl no longer holds the issue
//   {"outcome":"unverifiable","reason":...}  Tessl could not establish that
//                              it still holds the issue
//   {"outcome":"unavailable","reason":...}  Tessl still holds the issue but
//                              could not read its text
// A read that gets no answer from Tessl establishes nothing, so it is
// `unverifiable`. Exit 0 means `current`; exit 1 means any other outcome.
//
// Usage: read-issue.mjs
// Reads TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID and TESSL_TOKEN from the
// environment.

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const MAX_ATTEMPTS = 6;
const RETRY_DELAY_MS = 5_000;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Whether `data` is a `current` answer in the shape the read documents. */
function isCurrent(data) {
  const { issue, comments } = data;
  return (
    typeof issue?.summary === 'string' &&
    typeof issue.description?.text === 'string' &&
    typeof issue.description.complete === 'boolean' &&
    typeof comments?.complete === 'boolean' &&
    Array.isArray(comments.comments)
  );
}

// One call: the answer, `retry` when asking again can still get one, or a
// final `unverifiable`.
async function readOnce({ url, token }, fetchImpl) {
  let response;
  try {
    response = await fetchImpl(url, {
      method: 'GET',
      headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
    });
  } catch {
    return { retry: 'no answer from Tessl' };
  }
  if (response.status === 404) {
    return {
      outcome: 'unverifiable',
      reason: 'Tessl does not let this run read the issue',
    };
  }
  if (response.status >= 500 || response.status === 429) {
    return { retry: `Tessl answered ${response.status}` };
  }
  if (response.status !== 200) {
    return {
      outcome: 'unverifiable',
      reason: `Tessl answered ${response.status}`,
    };
  }
  let data;
  try {
    data = (await response.json())?.data;
  } catch {
    return { retry: 'an unreadable answer' };
  }
  if (data?.outcome === 'current' && isCurrent(data)) {
    return {
      outcome: 'current',
      issue: data.issue,
      comments: data.comments,
    };
  }
  if (data?.outcome === 'withdrawn') return { outcome: 'withdrawn' };
  if (data?.outcome === 'unverifiable') {
    return {
      outcome: 'unverifiable',
      reason: 'Tessl could not confirm it still holds the issue',
    };
  }
  if (data?.outcome === 'unavailable') {
    return {
      outcome: 'unavailable',
      reason: 'Tessl could not read the issue now',
    };
  }
  return { retry: 'an unexpected answer' };
}

export async function readIssue(
  { apiBaseUrl, launchRunId, token },
  { fetchImpl = fetch, delay = sleep, attempts = MAX_ATTEMPTS } = {},
) {
  const request = {
    url: `${apiBaseUrl.replace(/\/+$/, '')}/experimental/launch-runs/${encodeURIComponent(launchRunId)}/jira-issue`,
    token,
  };
  let last = 'no answer from Tessl';
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    const answer = await readOnce(request, fetchImpl);
    if (answer.outcome) return answer;
    last = answer.retry;
    if (attempt < attempts) await delay(RETRY_DELAY_MS);
  }
  return { outcome: 'unverifiable', reason: `gave up after ${last}` };
}

async function main() {
  const { TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID, TESSL_TOKEN } = process.env;
  if (process.argv.length > 2) {
    console.error('usage: read-issue.mjs');
    process.exit(2);
  }
  if (!TESSL_API_BASE_URL || !TESSL_LAUNCH_RUN_ID || !TESSL_TOKEN) {
    console.log(
      JSON.stringify({
        outcome: 'unverifiable',
        reason:
          'TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID or TESSL_TOKEN is not set',
      }),
    );
    process.exit(1);
  }
  const answer = await readIssue({
    apiBaseUrl: TESSL_API_BASE_URL,
    launchRunId: TESSL_LAUNCH_RUN_ID,
    token: TESSL_TOKEN,
  });
  console.log(JSON.stringify(answer));
  process.exit(answer.outcome === 'current' ? 0 : 1);
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
)
  await main();
