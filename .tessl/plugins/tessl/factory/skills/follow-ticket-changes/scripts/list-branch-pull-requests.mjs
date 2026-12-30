#!/usr/bin/env node
// Lists the pull requests from one branch in every reachable repository (the
// home repository and those `TESSL_GITHUB_REPOSITORIES` lists), open and
// closed, read to the last page. Each repository is asked for the branch
// under its own owner, so another owner's fork is not listed. It decides
// nothing: which of them are an issue's, and what to do about them, is the
// skill's call.
//
//   list-branch-pull-requests.mjs <branch>
//
// Prints one JSON object: `collectedAt`, `branch`, `repositories`, and
// `pullRequests`, each with `repository`, `number`, `url`, `state` (`open` or
// `closed`), `merged`, `headRepository`, `labels`, `identity` (the
// `<owner/name>#<n>` its `tessl-factory:issue` lines name when they all name
// one issue, else null), `identities` (every distinct issue those lines name,
// repositories compared without regard to case), `ownershipConflict` (true
// when `identities` holds more than one, so the pull request has no owner) and
// `closes` (the numbers its `Closes #<n>` lines name).
// Exit 0: every repository was read. Exit 1: one could not be read; nothing is
// printed on stdout, and stderr names it. Exit 2: usage.
import { spawnSync } from 'node:child_process';
import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const READ_ATTEMPTS = 3;
const PAGE = 100;
const IDENTITY_MARKER =
  /<!--\s*tessl-factory:issue:\s*([A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+#[1-9][0-9]*)\s*-->/g;
const CLOSES_LINE = /^[^A-Za-z0-9]*closes\s+#([1-9][0-9]*)(?![0-9])/i;

/** The home repository and the listed ones, once each, ignoring case. */
export function reachableRepositories(home, listed) {
  const all = [home, ...(listed ?? '').split(/\s+/).filter(Boolean)];
  return all.filter(
    (repo, i) =>
      all.findIndex((other) => other.toLowerCase() === repo.toLowerCase()) ===
      i,
  );
}

/** Every distinct issue the body's markers name, first spelling kept. */
export function issueIdentities(body) {
  const seen = new Map();
  for (const match of body.matchAll(IDENTITY_MARKER))
    if (!seen.has(match[1].toLowerCase()))
      seen.set(match[1].toLowerCase(), match[1]);
  return [...seen.values()];
}

/** The fields the skill reads from one REST pull request. */
export function pullRequestFacts(repository, pr) {
  const body = pr.body ?? '';
  const identities = issueIdentities(body);
  return {
    repository,
    number: pr.number,
    url: pr.html_url,
    state: pr.state,
    merged: Boolean(pr.merged_at),
    headRepository: pr.head?.repo?.full_name ?? null,
    labels: (pr.labels ?? []).map((label) => label.name),
    identity: identities.length === 1 ? identities[0] : null,
    identities,
    ownershipConflict: identities.length > 1,
    closes: body
      .split(/\r?\n/)
      .map((line) => CLOSES_LINE.exec(line.trim())?.[1])
      .filter(Boolean)
      .map(Number),
  };
}

export async function main(argv, { env, exec, out, warn, sleep, now }) {
  const [branch, ...extra] = argv;
  if (!branch || /\s/.test(branch) || extra.length) {
    warn('usage: list-branch-pull-requests.mjs <branch>');
    return 2;
  }
  // A read, retried while it fails or prints no JSON; null when it never works.
  const read = async (args) => {
    for (let attempt = 1; attempt <= READ_ATTEMPTS; attempt += 1) {
      const result = exec('gh', args);
      if (result.status === 0) {
        try {
          return JSON.parse(result.stdout);
        } catch {}
      }
      if (attempt < READ_ATTEMPTS) await sleep(1000 * 2 ** (attempt - 1));
    }
    return null;
  };
  const home = (await read(['repo', 'view', '--json', 'nameWithOwner']))
    ?.nameWithOwner;
  if (!home) {
    warn('could not read the home repository');
    return 1;
  }
  const repositories = reachableRepositories(
    home,
    env.TESSL_GITHUB_REPOSITORIES,
  );
  const pullRequests = [];
  for (const repository of repositories) {
    const head = encodeURIComponent(`${repository.split('/')[0]}:${branch}`);
    for (let page = 1; ; page += 1) {
      const batch = await read([
        'api',
        `repos/${repository}/pulls?state=all&head=${head}&per_page=${PAGE}&page=${page}`,
      ]);
      if (!Array.isArray(batch)) {
        warn(`could not read the pull requests in ${repository}`);
        return 1;
      }
      pullRequests.push(...batch.map((pr) => pullRequestFacts(repository, pr)));
      if (batch.length < PAGE) break;
    }
  }
  out(
    JSON.stringify(
      { collectedAt: now(), branch, repositories, pullRequests },
      null,
      2,
    ),
  );
  return 0;
}

// Skills are installed through directory symlinks: Node keeps the link in
// argv[1] but resolves it in import.meta.url, so compare real paths.
if (
  process.argv[1] &&
  realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  const code = await main(process.argv.slice(2), {
    env: process.env,
    exec: (command, args) => spawnSync(command, args, { encoding: 'utf8' }),
    out: (line) => process.stdout.write(`${line}\n`),
    warn: (line) => process.stderr.write(`${line}\n`),
    sleep: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
    now: () => new Date().toISOString(),
  });
  process.exit(code);
}
