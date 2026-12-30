import { describe, expect, test } from 'bun:test';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

import { readIssue } from './read-issue.mjs';

const SCRIPT = fileURLToPath(new URL('./read-issue.mjs', import.meta.url));

const REQUEST = {
  apiBaseUrl: 'https://api.example.test/',
  launchRunId: 'run-1',
  token: 'run-key',
};

const CURRENT = {
  outcome: 'current',
  issue: {
    summary: 'Export the report',
    description: { text: 'Export the report as JSON.', complete: true },
  },
  comments: {
    complete: false,
    reason: 'truncated',
    comments: [
      { id: '10001', created: '2026-12-01T10:00:00.000+0000', text: 'JSON.' },
    ],
  },
};

const noDelay = async () => {};

// A Tessl that answers each call with the next scripted answer: a status and
// a `data` body, or an Error to throw.
function tessl(answers) {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    const next = answers[Math.min(calls.length - 1, answers.length - 1)];
    if (next instanceof Error) throw next;
    return new Response(JSON.stringify({ data: next.data }), {
      status: next.status ?? 200,
    });
  };
  return { fetchImpl, calls };
}

describe('readIssue', () => {
  test('reads the run’s own issue with the run key, naming nothing else', async () => {
    const api = tessl([{ data: CURRENT }]);

    expect(
      await readIssue(REQUEST, { fetchImpl: api.fetchImpl, delay: noDelay }),
    ).toEqual(CURRENT);
    expect(api.calls).toHaveLength(1);
    expect(api.calls[0].url).toBe(
      'https://api.example.test/experimental/launch-runs/run-1/jira-issue',
    );
    expect(api.calls[0].init.method).toBe('GET');
    expect(api.calls[0].init.headers.Authorization).toBe('Bearer run-key');
  });

  test('passes on withdrawn authority as withdrawn, never as an issue without text', async () => {
    const api = tessl([{ data: { outcome: 'withdrawn' } }]);

    expect(
      await readIssue(REQUEST, { fetchImpl: api.fetchImpl, delay: noDelay }),
    ).toEqual({ outcome: 'withdrawn' });
  });

  test('says unavailable only when Tessl still holds the issue but could not read its text', async () => {
    const api = tessl([{ data: { outcome: 'unavailable' } }]);
    const read = await readIssue(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(read.outcome).toBe('unavailable');
    expect(api.calls).toHaveLength(1);
  });

  test('says unverifiable when Tessl could not confirm it holds the issue, or refuses the run', async () => {
    for (const answer of [
      { data: { outcome: 'unverifiable' } },
      { status: 404, data: undefined },
      { status: 401, data: undefined },
    ]) {
      const api = tessl([answer]);
      const read = await readIssue(REQUEST, {
        fetchImpl: api.fetchImpl,
        delay: noDelay,
      });
      expect(read.outcome).toBe('unverifiable');
      expect(api.calls).toHaveLength(1);
    }
  });

  test('asks again after no answer, a server error or a malformed answer, then reads', async () => {
    const api = tessl([
      new TypeError('socket hang up'),
      { status: 503 },
      { data: { outcome: 'current', issue: { summary: 'x' } } },
      { data: CURRENT },
    ]);

    expect(
      await readIssue(REQUEST, { fetchImpl: api.fetchImpl, delay: noDelay }),
    ).toEqual(CURRENT);
    expect(api.calls).toHaveLength(4);
  });

  test('gives up as unverifiable after its attempts', async () => {
    const api = tessl([{ status: 502 }]);

    expect(
      await readIssue(REQUEST, {
        fetchImpl: api.fetchImpl,
        delay: noDelay,
        attempts: 3,
      }),
    ).toEqual({
      outcome: 'unverifiable',
      reason: 'gave up after Tessl answered 502',
    });
    expect(api.calls).toHaveLength(3);
  });

  test('prints unverifiable and exits 1 without its environment', () => {
    const result = spawnSync('node', [SCRIPT], {
      env: { PATH: process.env.PATH },
      encoding: 'utf8',
    });

    expect(result.status).toBe(1);
    expect(JSON.parse(result.stdout).outcome).toBe('unverifiable');
  });
});
