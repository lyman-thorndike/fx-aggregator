import { describe, expect, test } from 'bun:test';
import {
  chmodSync,
  mkdirSync,
  mkdtempSync,
  symlinkSync,
  writeFileSync,
} from 'node:fs';
import { tmpdir } from 'node:os';
import { delimiter, dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

import { checkReviewTarget, readPullRequest } from './verify-review-target.mjs';

const OID = 'a'.repeat(40);
const expected = {
  repo: 'tesslio/monorepo',
  number: 7,
  headRef: 'tessl/jira-site-1',
  baseRef: 'main',
  headOid: OID,
};

function pull(overrides = {}) {
  return {
    number: 7,
    state: 'open',
    merged: false,
    merged_at: null,
    base: { ref: 'main', repo: { full_name: 'tesslio/monorepo' } },
    head: {
      ref: 'tessl/jira-site-1',
      sha: OID,
      repo: { full_name: 'tesslio/monorepo' },
    },
    ...overrides,
  };
}

describe('checkReviewTarget', () => {
  test('lets the same open PR at its verified head through', () => {
    expect(checkReviewTarget(expected, pull()).ok).toBe(true);
  });

  test('stops when the PR was closed during local work', () => {
    const verdict = checkReviewTarget(expected, pull({ state: 'closed' }));
    expect(verdict).toEqual({
      ok: false,
      reason: 'the pull request was closed',
    });
  });

  test('stops when the PR was merged during local work', () => {
    const verdict = checkReviewTarget(
      expected,
      pull({
        state: 'closed',
        merged: true,
        merged_at: '2026-11-25T16:00:00Z',
      }),
    );
    expect(verdict).toEqual({
      ok: false,
      reason: 'the pull request was merged',
    });
  });

  test('stops when the head moved', () => {
    const verdict = checkReviewTarget(
      expected,
      pull({ head: { ...pull().head, sha: 'b'.repeat(40) } }),
    );
    expect(verdict.ok).toBe(false);
    expect(verdict.reason).toContain('head moved');
  });

  test('stops when the head branch or the base changed', () => {
    expect(
      checkReviewTarget(
        expected,
        pull({ head: { ...pull().head, ref: 'other' } }),
      ).ok,
    ).toBe(false);
    expect(
      checkReviewTarget(
        expected,
        pull({ base: { ...pull().base, ref: 'release' } }),
      ).ok,
    ).toBe(false);
  });

  test('stops when the head is a fork or its repository is gone', () => {
    expect(
      checkReviewTarget(
        expected,
        pull({
          head: { ...pull().head, repo: { full_name: 'someone/monorepo' } },
        }),
      ).ok,
    ).toBe(false);
    expect(
      checkReviewTarget(
        expected,
        pull({ head: { ...pull().head, repo: null } }),
      ).ok,
    ).toBe(false);
  });

  test('does not accept the same number from another repository or another PR', () => {
    const otherRepo = pull({
      base: { ref: 'main', repo: { full_name: 'someone/monorepo' } },
    });
    expect(checkReviewTarget(expected, otherRepo).ok).toBe(false);
    expect(checkReviewTarget(expected, pull({ number: 8 })).ok).toBe(false);
  });

  test('stops when the PR could not be read', () => {
    expect(checkReviewTarget(expected, null).ok).toBe(false);
  });

  test('accepts a legitimately reopened PR from its fresh state alone', () => {
    expect(
      checkReviewTarget(expected, pull({ state: 'open', merged: false })).ok,
    ).toBe(true);
  });
});

describe('readPullRequest', () => {
  test('parses the gh answer', () => {
    const run = (cmd, args) => {
      expect(cmd).toBe('gh');
      expect(args).toEqual(['api', 'repos/tesslio/monorepo/pulls/7']);
      return { status: 0, stdout: JSON.stringify(pull()) };
    };
    expect(readPullRequest('tesslio/monorepo', 7, run).number).toBe(7);
  });

  test('returns null for a failed call or a body that is not JSON', () => {
    expect(
      readPullRequest('a/b', 1, () => ({ status: 1, stdout: '' })),
    ).toBeNull();
    expect(
      readPullRequest('a/b', 1, () => ({ status: 0, stdout: 'nope' })),
    ).toBeNull();
    expect(
      readPullRequest('a/b', 1, () => ({ error: new Error('x') })),
    ).toBeNull();
  });
});

describe('the installed executable', () => {
  // Cloud Launch installs a skill as a directory symlink; run the guard the
  // way SKILL.md says, through that link, against a fake `gh` that answers
  // with a closed PR.
  test.skipIf(process.platform === 'win32')(
    'refuses a closed PR when run through a symlinked skill directory',
    () => {
      const work = mkdtempSync(join(tmpdir(), 'verify-review-target-'));
      const skillLink = join(work, 'implement-jira');
      symlinkSync(
        dirname(dirname(fileURLToPath(import.meta.url))),
        skillLink,
        'dir',
      );
      const bin = join(work, 'bin');
      const answer = join(work, 'pull.json');
      writeFileSync(answer, JSON.stringify(pull({ state: 'closed' })));
      mkdirSync(bin);
      writeFileSync(join(bin, 'gh'), `#!/bin/sh\ncat '${answer}'\n`);
      chmodSync(join(bin, 'gh'), 0o755);

      const result = Bun.spawnSync(
        [
          'node',
          join(skillLink, 'scripts', 'verify-review-target.mjs'),
          '--repo',
          expected.repo,
          '--number',
          String(expected.number),
          '--head-ref',
          expected.headRef,
          '--base-ref',
          expected.baseRef,
          '--head-oid',
          OID,
        ],
        {
          env: {
            ...process.env,
            PATH: `${bin}${delimiter}${process.env.PATH}`,
          },
        },
      );

      expect(result.exitCode).toBe(1);
      expect(JSON.parse(result.stdout.toString())).toEqual({
        ok: false,
        reason: 'the pull request was closed',
      });
    },
  );
});
