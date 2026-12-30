#!/usr/bin/env node
// The Jira helper of a `taken-back` round. Asks Tessl, with this run's own
// key, whether the Jira assignee change that started the run took the issue
// back from Tessl and, without `--check`, makes the take-back: Tessl stops
// each withdrawn direct assignment's own work, so its Jira task reads
// cancelled, and posts one note on the issue saying how to hand it back. Tessl
// reads Jira's assignee again before each of those writes. Tessl decides from
// its own records of the run and the issue's tasks and from what Jira says
// now; the run names nothing but itself.
//
// Exits 0 when Tessl answers taken-back, 3 when it answers tessl-again, 4 when
// it answers uncertain, 1 when the answer could not be read and 2 on bad
// arguments. Prints one line saying which, and with a take-back what was
// stopped and whether the note was posted.
//
//   node jira-take-back.mjs [--check]

import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const EXIT = { 'taken-back': 0, 'tessl-again': 3, uncertain: 4 };
// The take-back waits for Jira, the stops and, when Jira's answer to the note
// is lost, up to three re-reads five seconds apart.
const TIMEOUT_MS = 60_000;

/** The run's own take-back. */
export function takeBackUrl(env) {
  const base = env.TESSL_API_BASE_URL.endsWith('/')
    ? env.TESSL_API_BASE_URL
    : `${env.TESSL_API_BASE_URL}/`;
  return new URL(
    `experimental/launch-runs/${encodeURIComponent(env.TESSL_LAUNCH_RUN_ID)}/jira-take-back`,
    base,
  ).toString();
}

/** What the take-back did, in words, for the line after the decision. */
function describeWrites(data) {
  const { stops, note } = data;
  if (stops === undefined && note === undefined) return '';
  const parts = [];
  if (stops !== undefined) {
    parts.push(
      `stops asked ${stops.requested}, already finished ${stops.alreadyFinished}, refused ${stops.refused}`,
    );
  }
  if (note !== undefined) parts.push(`note ${note}`);
  return `: ${parts.join('; ')}`;
}

/** The exit code and line for Tessl's answer, or for why there is none. */
export async function decide(argv, env, fetchImpl = fetch) {
  const check = argv.length === 1 && argv[0] === '--check';
  if (argv.length > 1 || (argv.length === 1 && !check))
    return { code: 2, line: 'usage: jira-take-back.mjs [--check]' };
  if (!env.TESSL_API_BASE_URL || !env.TESSL_TOKEN || !env.TESSL_LAUNCH_RUN_ID)
    return {
      code: 1,
      line: 'cannot ask Tessl: TESSL_API_BASE_URL, TESSL_TOKEN or TESSL_LAUNCH_RUN_ID is unset',
    };
  let response;
  try {
    response = await fetchImpl(takeBackUrl(env), {
      method: check ? 'GET' : 'POST',
      headers: { Authorization: `Bearer ${env.TESSL_TOKEN}` },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (err) {
    return {
      code: 1,
      line: `the Jira take-back request did not complete: ${err?.name ?? 'error'}`,
    };
  }
  if (response.status === 404)
    return {
      code: 1,
      line: 'Tessl answered 404: it does not take this run as one a Jira assignee change started',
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
  return {
    code: EXIT[decision],
    line: `Tessl answered ${decision}${describeWrites(data)}`,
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
