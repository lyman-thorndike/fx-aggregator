#!/usr/bin/env node
// Asks Tessl, with this run's own key, whether this run may still act on a
// Jira PR. With no argument, the PR is the one whose review, comment or
// check result started this feedback run. With a PR number, the run names the PR, as the
// merge-conflict sweep and the Shepherd round it wakes do; a feedback run may
// name only its own PR. Tessl decides from its own records of the run, the
// PR's link to the original Jira task, and from what Jira says now; the PR's
// text proves nothing.
//
// Exits 0 when Tessl answers active, 3 when it answers withdrawn, 4 when it
// answers unverifiable, 1 when the answer could not be read and 2 on bad
// arguments. Prints one line saying which.
//
//   node jira-follow-up-authority.mjs [<pr number>]

import { fileURLToPath } from 'node:url';

const EXIT = { active: 0, withdrawn: 3, unverifiable: 4 };
const TIMEOUT_MS = 30_000;

/** The run's own follow-up authority, for a PR when it names one. */
export function authorityUrl(env, number) {
  const base = env.TESSL_API_BASE_URL.endsWith('/')
    ? env.TESSL_API_BASE_URL
    : `${env.TESSL_API_BASE_URL}/`;
  const url = new URL(
    `experimental/launch-runs/${encodeURIComponent(env.TESSL_LAUNCH_RUN_ID)}/jira-follow-up-authority`,
    base,
  );
  if (number !== undefined) url.searchParams.set('pullRequest', String(number));
  return url.toString();
}

/** The exit code and line for Tessl's answer, or for why there is none. */
export async function decide(argv, env, fetchImpl = fetch) {
  const [number] = argv;
  if (
    argv.length > 1 ||
    (number !== undefined && !/^[1-9][0-9]{0,9}$/.test(number))
  )
    return {
      code: 2,
      line: 'usage: jira-follow-up-authority.mjs [<pr number>]',
    };
  if (!env.TESSL_API_BASE_URL || !env.TESSL_TOKEN || !env.TESSL_LAUNCH_RUN_ID)
    return {
      code: 1,
      line: 'cannot ask Tessl: TESSL_API_BASE_URL, TESSL_TOKEN or TESSL_LAUNCH_RUN_ID is unset',
    };
  let response;
  try {
    response = await fetchImpl(authorityUrl(env, number), {
      headers: { Authorization: `Bearer ${env.TESSL_TOKEN}` },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (err) {
    return {
      code: 1,
      line: `the Jira follow-up authority request did not complete: ${err?.name ?? 'error'}`,
    };
  }
  if (response.status === 404)
    return {
      code: 1,
      line:
        number === undefined
          ? 'Tessl answered 404: it does not take this run as one a review, comment or check result on a Jira PR started'
          : `Tessl answered 404: it does not answer this run for PR #${number}`,
    };
  if (!response.ok)
    return { code: 1, line: `Tessl answered HTTP ${response.status}` };
  let decision;
  try {
    decision = (await response.json())?.data?.decision;
  } catch {
    decision = undefined;
  }
  if (typeof decision !== 'string' || !Object.hasOwn(EXIT, decision))
    return { code: 1, line: 'Tessl printed no decision' };
  return {
    code: EXIT[decision],
    line:
      number === undefined
        ? `Tessl answered ${decision}`
        : `Tessl answered ${decision} for PR #${number}`,
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const { code, line } = await decide(process.argv.slice(2), process.env);
  console.log(line);
  process.exitCode = code;
}
