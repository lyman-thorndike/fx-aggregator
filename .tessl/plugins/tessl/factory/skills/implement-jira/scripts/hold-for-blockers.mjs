#!/usr/bin/env node
// Decides, from Tessl's live read of the Jira issue whose task started this
// run, whether the run holds for an open blocker, and when it does, explains
// the hold once on the issue. Prints one JSON line:
// `{decision: "hold", observation, comment, transition}` when an issue that
// blocks this one is open, with `comment` the run comment operation's outcome
// and `transition` the outcome of the move back to To Do (`transitioned` or
// `skipped`; Tessl decides whether the issue is eligible), or
// `{decision: "continue", observation}` otherwise. `observation` is
// `no-unresolved-blocker`, or `unknown` when Tessl could not read the
// blockers whole, which never means the issue is clear. Exit 0 for either
// decision; exit 2 for a usage error.
//
// Usage: hold-for-blockers.mjs
// Reads TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID and TESSL_TOKEN from the
// environment, and no input. The comment's text is composed here from the
// blocker keys Tessl returned, so nothing else reaches it.

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

import { MAX_TEXT_LENGTH, postIssueComment } from './post-issue-comment.mjs';
import { transitionIssue } from './transition-issue.mjs';

/** The one operation a run's hold explanation is. */
export const HOLD_OPERATION_ID = 'dependency-hold';
/** The hold explanation when no open blocker can be named. */
export const UNNAMED_HOLD_TEXT =
  'Tessl is holding this issue and has made no change: an issue linked as blocking it is still open. Assign the issue to Tessl again, or launch Tessl on it, once it is resolved.';
const ISSUE_KEY_PATTERN = /^[A-Z][A-Z0-9_]{0,254}-[1-9][0-9]{0,18}$/;
const OBSERVATIONS = ['unresolved-blocker', 'no-unresolved-blocker', 'unknown'];
const MAX_ATTEMPTS = 3;
const RETRY_DELAY_MS = 5_000;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** `A`, `A and B`, `A, B and C`. */
function listOf(items) {
  if (items.length <= 1) return items.join('');
  return `${items.slice(0, -1).join(', ')} and ${items.at(-1)}`;
}

/**
 * The hold explanation naming each key, in order, and saying there are others
 * when `unnamed`; when the names do not all fit one comment, it names the
 * leading keys that fit and calls the rest "another linked issue".
 * {@link UNNAMED_HOLD_TEXT} when no key can be named.
 */
export function holdTextOf({ openBlockerKeys, unnamedOpenBlockers }) {
  const keys = [...new Set(openBlockerKeys)].filter((key) =>
    ISSUE_KEY_PATTERN.test(key),
  );
  const unnamed = unnamedOpenBlockers || keys.length < openBlockerKeys.length;
  for (let named = keys.length; named > 0; named -= 1) {
    const text = namingTextOf(
      keys.slice(0, named),
      unnamed || named < keys.length,
    );
    if (text.length <= MAX_TEXT_LENGTH) return text;
  }
  return UNNAMED_HOLD_TEXT;
}

function namingTextOf(keys, others) {
  const blockers = listOf(others ? [...keys, 'another linked issue'] : keys);
  const plural = keys.length > 1 || others;
  return `Tessl is holding this issue and has made no change: it is blocked by ${blockers}, which ${plural ? 'are' : 'is'} still open. Assign the issue to Tessl again, or launch Tessl on it, once ${plural ? 'they are' : 'it is'} resolved.`;
}

// One read: Tessl's answer, or `retry` when asking again can still get one.
async function readOnce({ url, token }, fetchImpl) {
  let response;
  try {
    response = await fetchImpl(url, {
      method: 'GET',
      headers: { Authorization: `Bearer ${token}` },
    });
  } catch {
    return { retry: true };
  }
  if (response.status >= 500 || response.status === 429) return { retry: true };
  if (response.status !== 200) return { answer: undefined };
  try {
    const data = (await response.json())?.data;
    return { answer: data };
  } catch {
    return { retry: true };
  }
}

/**
 * Tessl's live read of the run's issue's blockers, as
 * `{observation, openBlockerKeys, unnamedOpenBlockers}`; `unknown` with no
 * keys when it gives no well-formed answer.
 */
export async function readBlockers(
  { apiBaseUrl, launchRunId, token },
  { fetchImpl = fetch, delay = sleep, attempts = MAX_ATTEMPTS } = {},
) {
  const request = {
    url: `${apiBaseUrl.replace(/\/+$/, '')}/experimental/launch-runs/${encodeURIComponent(launchRunId)}/jira-blockers`,
    token,
  };
  let answer;
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    const read = await readOnce(request, fetchImpl);
    if (!read.retry) {
      answer = read.answer;
      break;
    }
    if (attempt < attempts) await delay(RETRY_DELAY_MS);
  }
  if (
    !OBSERVATIONS.includes(answer?.observation) ||
    !Array.isArray(answer.openBlockerKeys) ||
    !answer.openBlockerKeys.every((key) => typeof key === 'string') ||
    typeof answer.unnamedOpenBlockers !== 'boolean'
  ) {
    return {
      observation: 'unknown',
      openBlockerKeys: [],
      unnamedOpenBlockers: false,
    };
  }
  return answer;
}

export async function holdForBlockers(run, deps = {}) {
  const blockers = await readBlockers(run, deps);
  if (blockers.observation !== 'unresolved-blocker') {
    return { decision: 'continue', observation: blockers.observation };
  }
  const posted = await postIssueComment(
    { ...run, text: holdTextOf(blockers), operationId: HOLD_OPERATION_ID },
    deps,
  );
  // A confirmed blocker only: a clear or unknown read never reaches here. A
  // skipped move changes nothing about the hold.
  const moved = await transitionIssue({ ...run, move: 'blocked' }, deps);
  return {
    decision: 'hold',
    observation: blockers.observation,
    comment: posted.outcome,
    transition: moved.outcome,
    ...(posted.reason === undefined ? {} : { reason: posted.reason }),
  };
}

async function main() {
  const { TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID, TESSL_TOKEN } = process.env;
  if (process.argv.length > 2) {
    console.error('usage: hold-for-blockers.mjs');
    process.exit(2);
  }
  if (!TESSL_API_BASE_URL || !TESSL_LAUNCH_RUN_ID || !TESSL_TOKEN) {
    console.log(
      JSON.stringify({
        decision: 'continue',
        observation: 'unknown',
        reason:
          'TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID or TESSL_TOKEN is not set',
      }),
    );
    process.exit(0);
  }
  const answer = await holdForBlockers({
    apiBaseUrl: TESSL_API_BASE_URL,
    launchRunId: TESSL_LAUNCH_RUN_ID,
    token: TESSL_TOKEN,
  });
  console.log(JSON.stringify(answer));
  process.exit(0);
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
)
  await main();
