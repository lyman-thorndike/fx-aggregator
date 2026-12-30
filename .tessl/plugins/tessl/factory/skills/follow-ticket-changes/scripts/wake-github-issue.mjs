#!/usr/bin/env node
// Wakes a GitHub issue: removes its label and adds it back as two separate
// calls (adding the label is what starts Implement), then reads the issue
// until the label is back, adding it again up to twice. Removing and adding
// the label in one `gh issue edit` leaves it off.
//
//   wake-github-issue.mjs <owner/name>#<n> --label <label>
//
// Exit 0: the label is on the issue. Exit 3: the issue is closed or does not
// carry the label; nothing written. Exit 1: the wake did not happen; it prints
// whether the label is still on, off, or unknown, and a person must check an
// issue left off or unknown. Exit 2: usage.
import { spawnSync } from 'node:child_process';
import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const ISSUE = /^([A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+)#([1-9][0-9]*)$/;
const ATTEMPTS = 3;

export async function main(argv, { exec, out, warn, sleep }) {
  const [subject, flag, label, ...extra] = argv;
  const match = ISSUE.exec(subject ?? '');
  if (!match || flag !== '--label' || !label || extra.length) {
    warn('usage: wake-github-issue.mjs <owner/name>#<n> --label <label>');
    return 2;
  }
  const [, repository, number] = match;
  const issuePath = `repos/${repository}/issues/${number}`;
  const backoff = (attempt) => sleep(1000 * 2 ** (attempt - 1));
  // The issue, read up to three times; null when no read works.
  const readIssue = async () => {
    for (let attempt = 1; attempt <= ATTEMPTS; attempt += 1) {
      const result = exec('gh', ['api', issuePath]);
      if (result.status === 0) {
        try {
          return JSON.parse(result.stdout);
        } catch {}
      }
      if (attempt < ATTEMPTS) await backoff(attempt);
    }
    return null;
  };
  const hasLabel = (issue) =>
    (issue.labels ?? []).some((l) => l?.name === label);
  const check = `a person must check ${subject} and add ${label} if it is missing`;

  const issue = await readIssue();
  if (!issue || issue.pull_request) {
    warn(`could not read ${subject} as an issue; nothing written`);
    return 1;
  }
  if (issue.state !== 'open' || !hasLabel(issue)) {
    out(
      `${subject} is ${issue.state === 'open' ? `open without ${label}` : 'closed'}; nothing written`,
    );
    return 3;
  }
  const removed = exec('gh', [
    'api',
    '-X',
    'DELETE',
    `${issuePath}/labels/${encodeURIComponent(label)}`,
  ]);
  if (removed.status === 0) out(`removed ${label} from ${subject}`);
  else {
    // A remove that reports an error can still have applied: look before
    // deciding whether there is anything to put back.
    const after = await readIssue();
    if (!after) {
      warn(
        `could not remove ${label} from ${subject}, and could not read it back, so its label is unknown; ${check}`,
      );
      return 1;
    }
    if (hasLabel(after)) {
      warn(
        `could not remove ${label} from ${subject}; nothing else written, and it still carries ${label}`,
      );
      return 1;
    }
  }
  let now = null;
  for (let attempt = 1; attempt <= ATTEMPTS; attempt += 1) {
    const added = exec('gh', [
      'api',
      '-X',
      'POST',
      `${issuePath}/labels`,
      '-f',
      `labels[]=${label}`,
    ]);
    if (added.status === 0) out(`added ${label} to ${subject}`);
    now = await readIssue();
    if (now && hasLabel(now)) return 0;
    if (attempt < ATTEMPTS) await backoff(attempt);
  }
  warn(
    now
      ? `${label} is off ${subject} after ${ATTEMPTS} tries; ${check}`
      : `could not read ${subject} after adding ${label} back, so its label is unknown; ${check}`,
  );
  return 1;
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  const code = await main(process.argv.slice(2), {
    exec: (command, args) => spawnSync(command, args, { encoding: 'utf8' }),
    out: (line) => process.stdout.write(`${line}\n`),
    warn: (line) => process.stderr.write(`${line}\n`),
    sleep: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
  });
  process.exit(code);
}
