#!/usr/bin/env node
// Posts this run's one explanation, or with `--question` its one question, or
// with `--working` its one working note, on the Jira issue whose task started it,
// through Tessl's run comment operation, and prints one JSON line
// `{outcome}`. Tessl decides the site, the issue and the credential from the
// run's own key; the run names only its text and the operation. Every call
// names the same operation with the same text, so a retry after a lost answer
// or a `pending` one joins the first and never posts a second comment.
// Exit 0 means `published`; exit 1 means `refused`, `uncertain` or no answer,
// and nothing more is sent.
//
// Usage: post-issue-comment.mjs [--question] < text
//        post-issue-comment.mjs --working
// Reads the text from stdin, once (`--working` posts `WORKING_TEXT` and reads
// none), and TESSL_API_BASE_URL,
// TESSL_LAUNCH_RUN_ID and TESSL_TOKEN from the environment.

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

/** The one operation a run's no-change explanation is. */
export const OPERATION_ID = 'no-action-explanation';
/**
 * The one operation a run's question is. Tessl resumes the work from a reply
 * to that comment only.
 */
export const QUESTION_OPERATION_ID = 'question';
/**
 * The one operation a run's working note is, posted once before it begins an
 * edit.
 */
export const WORKING_OPERATION_ID = 'working';
/** The working note, the same text the stock Linear Implement skill posts. */
export const WORKING_TEXT =
  "Tessl is working on this. I'll post each pull request here when it's ready.";
/** The operation's own limit on the comment, in characters. */
export const MAX_TEXT_LENGTH = 4_000;
/** The most stdin read: four UTF-8 bytes for every character the limit allows. */
export const MAX_INPUT_BYTES = MAX_TEXT_LENGTH * 4;
const MAX_ATTEMPTS = 24;
const RETRY_DELAY_MS = 5_000;
// oxlint-disable-next-line no-control-regex -- the class names exactly the control characters a comment refuses
const CONTROL_CHARACTER = /[\u0000-\u0008\u000b-\u001f\u007f]/;

/**
 * Reads the whole of `stream` as UTF-8, or `undefined` once it passes
 * `MAX_INPUT_BYTES`.
 */
export async function readBoundedText(stream) {
  const chunks = [];
  let size = 0;
  for await (const chunk of stream) {
    size += chunk.length;
    if (size > MAX_INPUT_BYTES) return undefined;
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString('utf8');
}

/**
 * The text as the operation accepts it: line endings made `\n`, surrounding
 * whitespace removed. `undefined` for text that is empty, too long or carries
 * a control character, which the operation would refuse.
 */
export function validateText(text) {
  const normalized = text.replaceAll('\r\n', '\n').trim();
  if (
    normalized === '' ||
    normalized.length > MAX_TEXT_LENGTH ||
    CONTROL_CHARACTER.test(normalized)
  ) {
    return undefined;
  }
  return normalized;
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// One call: the answer's outcome, `retry` when asking again with the same
// operation can still get one, or a final `{outcome, reason}`.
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
      outcome: 'refused',
      reason: 'Tessl does not let this run comment',
    };
  }
  if (response.status === 400 || response.status === 409) {
    return {
      outcome: 'refused',
      reason: `Tessl refused the text (${response.status})`,
    };
  }
  if (response.status >= 500 || response.status === 429) {
    return { retry: `Tessl answered ${response.status}` };
  }
  let outcome;
  try {
    outcome = (await response.json())?.data?.outcome;
  } catch {
    return { retry: 'an unreadable answer' };
  }
  if (outcome === 'pending') return { retry: 'still publishing' };
  if (['published', 'refused', 'uncertain'].includes(outcome)) {
    return { outcome };
  }
  return { retry: `an unexpected answer (${response.status})` };
}

export async function postIssueComment(
  { apiBaseUrl, launchRunId, token, text, operationId = OPERATION_ID },
  { fetchImpl = fetch, delay = sleep, attempts = MAX_ATTEMPTS } = {},
) {
  const request = {
    url: `${apiBaseUrl.replace(/\/+$/, '')}/experimental/launch-runs/${encodeURIComponent(launchRunId)}/jira-issue-comments`,
    token,
    body: JSON.stringify({ operationId, text }),
  };
  let last = 'no answer from Tessl';
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    const answer = await postOnce(request, fetchImpl);
    if (answer.outcome) return answer;
    last = answer.retry;
    if (attempt < attempts) await delay(RETRY_DELAY_MS);
  }
  return { outcome: 'uncertain', reason: `gave up after ${last}` };
}

async function main() {
  const { TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID, TESSL_TOKEN } = process.env;
  const args = process.argv.slice(2);
  const isQuestion = args.length === 1 && args[0] === '--question';
  const isWorking = args.length === 1 && args[0] === '--working';
  if (args.length > 0 && !isQuestion && !isWorking) {
    console.error(
      'usage: post-issue-comment.mjs [--question] < text | post-issue-comment.mjs --working',
    );
    process.exit(2);
  }
  if (!TESSL_API_BASE_URL || !TESSL_LAUNCH_RUN_ID || !TESSL_TOKEN) {
    console.log(
      JSON.stringify({
        outcome: 'refused',
        reason:
          'TESSL_API_BASE_URL, TESSL_LAUNCH_RUN_ID or TESSL_TOKEN is not set',
      }),
    );
    process.exit(1);
  }
  const input = isWorking ? WORKING_TEXT : await readBoundedText(process.stdin);
  const text = input === undefined ? undefined : validateText(input);
  if (text === undefined) {
    console.log(
      JSON.stringify({
        outcome: 'refused',
        reason: `the text on stdin must have between 1 and ${MAX_TEXT_LENGTH} characters and no control characters other than tab and newline`,
      }),
    );
    process.exit(1);
  }
  const answer = await postIssueComment({
    apiBaseUrl: TESSL_API_BASE_URL,
    launchRunId: TESSL_LAUNCH_RUN_ID,
    token: TESSL_TOKEN,
    text,
    operationId: isWorking
      ? WORKING_OPERATION_ID
      : isQuestion
        ? QUESTION_OPERATION_ID
        : OPERATION_ID,
  });
  console.log(JSON.stringify(answer));
  process.exit(answer.outcome === 'published' ? 0 : 1);
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
)
  await main();
