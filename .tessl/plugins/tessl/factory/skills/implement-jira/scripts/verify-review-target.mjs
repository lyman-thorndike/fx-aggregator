#!/usr/bin/env node
// The write-boundary guard of an explicit PR-feedback round. Rereads the PR
// the round verified, from its home repository with the run's current GitHub
// grant, and prints one JSON line `{ok, reason}`. Exit 0 means the PR is still
// the one that was verified and the non-force push may go ahead; exit 1 means
// the round ends without pushing. The read is an observation, not a lock: a
// close between this check and the push is not prevented.
//
// Usage: verify-review-target.mjs --repo <owner/name> --number <n>
//   --head-ref <branch> --base-ref <branch> --head-oid <sha>

import { spawnSync } from 'node:child_process';
import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const sameName = (a, b) =>
  typeof a === 'string' &&
  typeof b === 'string' &&
  a.toLowerCase() === b.toLowerCase();

// Compares what the round verified (`expected`) with the PR as GitHub's REST
// `pulls/<n>` answers now (`fresh`, or null when it could not be read).
export function checkReviewTarget(expected, fresh) {
  const stop = (reason) => ({ ok: false, reason });
  if (fresh === null || typeof fresh !== 'object') {
    return stop('the pull request could not be read again');
  }
  if (
    fresh.number !== expected.number ||
    !sameName(fresh.base?.repo?.full_name, expected.repo)
  ) {
    return stop(
      `the answer is not pull request #${expected.number} of ${expected.repo}`,
    );
  }
  if (fresh.merged === true || fresh.merged_at)
    return stop('the pull request was merged');
  if (fresh.state !== 'open') return stop('the pull request was closed');
  if (!sameName(fresh.head?.repo?.full_name, expected.repo)) {
    return stop(
      'the pull request head is no longer a branch of the home repository',
    );
  }
  if (fresh.head.ref !== expected.headRef) {
    return stop(`the pull request head branch changed to ${fresh.head.ref}`);
  }
  if (fresh.base?.ref !== expected.baseRef) {
    return stop(`the pull request base changed to ${fresh.base?.ref}`);
  }
  if (fresh.head.sha !== expected.headOid) {
    return stop('the pull request head moved since it was verified');
  }
  return { ok: true, reason: 'the pull request is open and unchanged' };
}

export function readPullRequest(repo, number, run = spawnSync) {
  const result = run('gh', ['api', `repos/${repo}/pulls/${number}`], {
    encoding: 'utf8',
  });
  if (result.error || result.status !== 0) return null;
  try {
    return JSON.parse(result.stdout);
  } catch {
    return null;
  }
}

function parseArgs(argv) {
  const values = {};
  for (let i = 0; i < argv.length; i += 2) values[argv[i]] = argv[i + 1];
  const expected = {
    repo: values['--repo'],
    number: Number(values['--number']),
    headRef: values['--head-ref'],
    baseRef: values['--base-ref'],
    headOid: values['--head-oid'],
  };
  const complete =
    /^[\w.-]+\/[\w.-]+$/.test(expected.repo ?? '') &&
    Number.isInteger(expected.number) &&
    expected.number > 0 &&
    expected.headRef &&
    expected.baseRef &&
    /^[0-9a-f]{40}$/.test(expected.headOid ?? '');
  return complete ? expected : null;
}

function main() {
  const expected = parseArgs(process.argv.slice(2));
  if (!expected) {
    console.error(
      'usage: verify-review-target.mjs --repo <owner/name> --number <n> --head-ref <branch> --base-ref <branch> --head-oid <sha>',
    );
    process.exit(2);
  }
  const verdict = checkReviewTarget(
    expected,
    readPullRequest(expected.repo, expected.number),
  );
  console.log(JSON.stringify(verdict));
  process.exit(verdict.ok ? 0 : 1);
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
)
  main();
