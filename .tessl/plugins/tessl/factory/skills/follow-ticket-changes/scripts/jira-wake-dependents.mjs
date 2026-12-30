#!/usr/bin/env node
// The Jira helper of an `issue-ended` round. Asks Tessl, with this run's own
// key, whether the Jira issue whose status change started the run ended while
// it was Tessl's and, without `--check`, wakes each issue it was blocking that
// is ready: Tessl reads each one and its blockers again, and hands it to the
// project's assignment triggers again, at most once per status change and
// issue. Tessl decides from its own records of the run and from what Jira says
// now; the run names nothing but itself.
//
// Exits 0 when Tessl answers ended, 3 when it answers not-ended or
// not-tessls, 4 when it answers uncertain, 1 when the answer could not be read
// and 2 on bad arguments. Prints one line saying which, then one line per
// issue the ended issue blocks: woken, already woken, would wake (with
// --check) or skipped with the reason.
//
//   node jira-wake-dependents.mjs [--check]

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const EXIT = { ended: 0, 'not-ended': 3, 'not-tessls': 3, uncertain: 4 };
// Tessl reads Jira a few times per dependent before it answers.
const TIMEOUT_MS = 60_000;

/** The run's own wake. */
export function wakeUrl(env) {
  const base = env.TESSL_API_BASE_URL.endsWith('/')
    ? env.TESSL_API_BASE_URL
    : `${env.TESSL_API_BASE_URL}/`;
  return new URL(
    `experimental/launch-runs/${encodeURIComponent(env.TESSL_LAUNCH_RUN_ID)}/jira-wake-dependents`,
    base,
  ).toString();
}

/** One line for a dependent, named by key, or "an issue" without one. */
function describeDependent(dependent) {
  const name =
    typeof dependent?.issueKey === 'string' ? dependent.issueKey : 'an issue';
  const outcome = String(dependent?.outcome ?? 'unknown');
  return outcome === 'skipped'
    ? `${name}: skipped, ${String(dependent.reason ?? 'no reason given')}`
    : `${name}: ${outcome.replace('-', ' ')}`;
}

/** The exit code and lines for Tessl's answer, or for why there is none. */
export async function decide(argv, env, fetchImpl = fetch) {
  const check = argv.length === 1 && argv[0] === '--check';
  if (argv.length > 1 || (argv.length === 1 && !check))
    return { code: 2, lines: ['usage: jira-wake-dependents.mjs [--check]'] };
  if (!env.TESSL_API_BASE_URL || !env.TESSL_TOKEN || !env.TESSL_LAUNCH_RUN_ID)
    return {
      code: 1,
      lines: [
        'cannot ask Tessl: TESSL_API_BASE_URL, TESSL_TOKEN or TESSL_LAUNCH_RUN_ID is unset',
      ],
    };
  let response;
  try {
    response = await fetchImpl(wakeUrl(env), {
      method: check ? 'GET' : 'POST',
      headers: { Authorization: `Bearer ${env.TESSL_TOKEN}` },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (err) {
    return {
      code: 1,
      lines: [
        `the Jira wake request did not complete: ${err?.name ?? 'error'}`,
      ],
    };
  }
  if (response.status === 404)
    return {
      code: 1,
      lines: [
        'Tessl answered 404: it does not take this run as one a Jira status change started',
      ],
    };
  if (!response.ok)
    return { code: 1, lines: [`Tessl answered HTTP ${response.status}`] };
  let data;
  try {
    data = (await response.json())?.data;
  } catch {
    data = undefined;
  }
  const decision = data?.decision;
  if (typeof decision !== 'string' || !Object.hasOwn(EXIT, decision))
    return { code: 1, lines: ['Tessl printed no decision'] };
  const dependents = Array.isArray(data.dependents) ? data.dependents : [];
  return {
    code: EXIT[decision],
    lines: [
      `Tessl answered ${decision}${decision === 'ended' ? `: ${dependents.length} blocked issue(s)` : ''}`,
      ...dependents.map(describeDependent),
    ],
  };
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  const { code, lines } = await decide(process.argv.slice(2), process.env);
  for (const line of lines) console.log(line);
  process.exitCode = code;
}
