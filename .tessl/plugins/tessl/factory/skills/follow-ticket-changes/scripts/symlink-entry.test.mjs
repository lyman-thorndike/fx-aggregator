import { describe, expect, test } from 'bun:test';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, symlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { basename, dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const scripts = [
  join(here, 'list-branch-pull-requests.mjs'),
  join(here, 'take-back.mjs'),
  join(here, 'wake-github-issue.mjs'),
  join(here, '../../implement-linear/scripts/issue-active.mjs'),
];

const run = (path) =>
  spawnSync('node', [path], {
    encoding: 'utf8',
    env: { PATH: process.env.PATH },
  });

describe('entry check through an installed skill symlink', () => {
  for (const script of scripts) {
    test(`${basename(script)} runs, with no arguments, as it does directly`, () => {
      const direct = run(script);
      const dir = mkdtempSync(join(tmpdir(), 'skill-link-'));
      const link = join(dir, 'skill');
      symlinkSync(dirname(script), link, 'junction');
      const linked = run(join(link, basename(script)));
      expect(direct.status).toBe(2);
      expect(linked.status).toBe(2);
      expect(linked.stderr).toBe(direct.stderr);
    });

    test(`${basename(script)} does nothing when imported`, async () => {
      await import(script);
    });
  }
});
