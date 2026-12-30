#!/usr/bin/env node
// The Jira helper of a `pr-closed` round. Asks Tessl, with this run's own key,
// about the Jira issue Tessl opened the closed pull request for. Tessl takes
// the repository and pull request from the close event that started the run,
// resolves the one directly assigned Jira issue it opened that pull request
// for, and reads it from Jira now; the run names nothing but itself. The
// answer is only the issue's key, whether it is open or ended, and whether
// Tessl is its assignee. It never writes Jira.
//
// Exits 0 with that answer, 4 when Tessl cannot read it now, 3 when Tessl
// answers 404 (the pull request is not one directly assigned Jira issue's, or
// the run is not one a close without merging started), 1 when the answer
// could not be read and 2 on bad arguments. Prints one line: with exit 0, the
// answer as JSON `{"key", "state", "tesslAssigned"}`; otherwise what happened.
//
//   node jira-closed-pr-issue.mjs

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const TIMEOUT_MS = 30_000;
const ISSUE_KEY = /^[A-Za-z][A-Za-z0-9_]{0,254}-[0-9]{1,19}$/;

/** The run's own issue read. */
export function issueUrl(env) {
  const base = env.TESSL_API_BASE_URL.endsWith('/')
    ? env.TESSL_API_BASE_URL
    : `${env.TESSL_API_BASE_URL}/`;
  return new URL(
    `experimental/launch-runs/${encodeURIComponent(env.TESSL_LAUNCH_RUN_ID)}/jira-issue`,
    base,
  ).toString();
}

/** The exit code and line for Tessl's answer, or for why there is none. */
export async function decide(argv, env, fetchImpl = fetch) {
  if (argv.length > 0)
    return { code: 2, line: 'usage: jira-closed-pr-issue.mjs' };
  if (!env.TESSL_API_BASE_URL || !env.TESSL_TOKEN || !env.TESSL_LAUNCH_RUN_ID)
    return {
      code: 1,
      line: 'cannot ask Tessl: TESSL_API_BASE_URL, TESSL_TOKEN or TESSL_LAUNCH_RUN_ID is unset',
    };
  let response;
  try {
    response = await fetchImpl(issueUrl(env), {
      method: 'GET',
      headers: { Authorization: `Bearer ${env.TESSL_TOKEN}` },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (err) {
    return {
      code: 1,
      line: `the Jira issue request did not complete: ${err?.name ?? 'error'}`,
    };
  }
  if (response.status === 404)
    return {
      code: 3,
      line: 'Tessl answered 404: the pull request is not one Tessl opened from a directly assigned Jira issue, or this run is not one its close without merging started',
    };
  if (!response.ok)
    return { code: 1, line: `Tessl answered HTTP ${response.status}` };
  let data;
  try {
    data = (await response.json())?.data;
  } catch {
    data = undefined;
  }
  if (data?.outcome === 'unverifiable')
    return { code: 4, line: 'Tessl could not read the Jira issue now' };
  const issue = data?.issue;
  if (
    data?.outcome !== 'closed-pull-request' ||
    typeof issue?.key !== 'string' ||
    !ISSUE_KEY.test(issue.key) ||
    (issue.state !== 'open' && issue.state !== 'ended') ||
    typeof issue.tesslAssigned !== 'boolean'
  )
    return { code: 1, line: 'Tessl printed no closed pull request answer' };
  return {
    code: 0,
    line: JSON.stringify({
      key: issue.key,
      state: issue.state,
      tesslAssigned: issue.tesslAssigned,
    }),
  };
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
