#!/usr/bin/env node
// Asks Tessl, with this run's own key, whether the Jira issue whose status
// change started this run has ended while it is still Tessl's. Tessl decides
// from its own records of the issue's hand-overs and from what Jira says now;
// the delivery that started the run proves nothing on its own.
//
// Exits 0 when Tessl answers ended, printing one JSON line with
// `statusName`, `issueUrl`, `launchRunIds` and `pullRequestUrls`; 3 when it answers
// not-ended; 4 when it answers unverifiable; 1 when the answer could not be
// read; and 2 on bad arguments. Every other answer prints one line saying
// which.
//
//   node jira-issue-end.mjs

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const EXIT = { ended: 0, 'not-ended': 3, unverifiable: 4 };
const TIMEOUT_MS = 30_000;

/** The run's own Jira issue end. */
export function issueEndUrl(env) {
  const base = env.TESSL_API_BASE_URL.endsWith('/')
    ? env.TESSL_API_BASE_URL
    : `${env.TESSL_API_BASE_URL}/`;
  return new URL(
    `experimental/launch-runs/${encodeURIComponent(env.TESSL_LAUNCH_RUN_ID)}/jira-issue-end`,
    base,
  ).toString();
}

/** An `ended` answer's fields, when every one has the documented shape. */
function endedOf(data) {
  const { statusName, issueUrl, launchRunIds, pullRequestUrls } = data ?? {};
  if (
    typeof statusName !== 'string' ||
    statusName.trim() === '' ||
    typeof issueUrl !== 'string' ||
    !/^https:\/\/[^/\s]+\/browse\/[A-Z][A-Z0-9_]*-[1-9][0-9]*$/.test(
      issueUrl,
    ) ||
    !Array.isArray(launchRunIds) ||
    !launchRunIds.every(
      (id) =>
        typeof id === 'string' &&
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(
          id,
        ),
    ) ||
    !Array.isArray(pullRequestUrls) ||
    !pullRequestUrls.every(
      (url) =>
        typeof url === 'string' &&
        /^https:\/\/github\.com\/[^/\s]+\/[^/\s]+\/pull\/[1-9][0-9]*$/.test(
          url,
        ),
    )
  )
    return undefined;
  return { statusName, issueUrl, launchRunIds, pullRequestUrls };
}

/** The exit code and line for Tessl's answer, or for why there is none. */
export async function decide(argv, env, fetchImpl = fetch) {
  if (argv.length > 0) return { code: 2, line: 'usage: jira-issue-end.mjs' };
  if (!env.TESSL_API_BASE_URL || !env.TESSL_TOKEN || !env.TESSL_LAUNCH_RUN_ID)
    return {
      code: 1,
      line: 'cannot ask Tessl: TESSL_API_BASE_URL, TESSL_TOKEN or TESSL_LAUNCH_RUN_ID is unset',
    };
  let response;
  try {
    response = await fetchImpl(issueEndUrl(env), {
      headers: { Authorization: `Bearer ${env.TESSL_TOKEN}` },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (err) {
    return {
      code: 1,
      line: `the Jira issue end request did not complete: ${err?.name ?? 'error'}`,
    };
  }
  if (response.status === 404)
    return {
      code: 1,
      line: 'Tessl answered 404: it does not take this run as one a Jira status change started',
    };
  if (!response.ok)
    return { code: 1, line: `Tessl answered HTTP ${response.status}` };
  let data;
  try {
    data = (await response.json())?.data;
  } catch {
    data = undefined;
  }
  const decision = data?.decision;
  if (typeof decision !== 'string' || !Object.hasOwn(EXIT, decision))
    return { code: 1, line: 'Tessl printed no decision' };
  if (decision !== 'ended')
    return { code: EXIT[decision], line: `Tessl answered ${decision}` };
  const ended = endedOf(data);
  if (ended === undefined)
    return { code: 1, line: 'Tessl answered ended without a usable issue' };
  return { code: 0, line: JSON.stringify(ended) };
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  const { code, line } = await decide(process.argv.slice(2), process.env);
  console.log(line);
  process.exitCode = code;
}
