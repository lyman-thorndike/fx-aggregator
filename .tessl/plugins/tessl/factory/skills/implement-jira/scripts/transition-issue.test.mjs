import { describe, expect, test } from 'bun:test';
import { fileURLToPath } from 'node:url';

import { OPERATION_IDS, transitionIssue } from './transition-issue.mjs';

const SCRIPT = fileURLToPath(
  new URL('./transition-issue.mjs', import.meta.url),
);

const REQUEST = {
  apiBaseUrl: 'https://api.example.test/',
  launchRunId: 'run-1',
  token: 'run-key',
  move: 'start',
};

const noDelay = async () => {};

const json = (status, data) =>
  new Response(JSON.stringify({ data }), { status });

// A Tessl that answers each call with the scripted response and counts the
// moves the operation made.
function tessl(answers) {
  const calls = [];
  let moved = 0;
  const fetchImpl = async (url, init) => {
    calls.push({ url, init, body: JSON.parse(init.body) });
    const next = answers[Math.min(calls.length - 1, answers.length - 1)];
    if (next === 'transitioned-then-lost') {
      moved = 1;
      throw new TypeError('socket hang up');
    }
    if (next.data?.outcome === 'transitioned') moved = 1;
    return json(next.status ?? 200, next.data);
  };
  return { fetchImpl, calls, moved: () => moved };
}

describe('transitionIssue', () => {
  test('asks Tessl to make the move as the run, under its one operation', async () => {
    const api = tessl([{ data: { outcome: 'transitioned' } }]);
    const answer = await transitionIssue(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer).toEqual({ outcome: 'transitioned' });
    expect(api.calls).toHaveLength(1);
    expect(String(api.calls[0].url)).toBe(
      'https://api.example.test/experimental/launch-runs/run-1/jira-issue-transitions',
    );
    expect(api.calls[0].init.headers.Authorization).toBe('Bearer run-key');
    expect(api.calls[0].body).toEqual({
      operationId: OPERATION_IDS.start,
      move: 'start',
    });
  });

  test('asks again with the same operation after a lost answer, and the issue moves once', async () => {
    const api = tessl([
      'transitioned-then-lost',
      { status: 202, data: { outcome: 'pending' } },
      { data: { outcome: 'transitioned' } },
    ]);
    const answer = await transitionIssue(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer).toEqual({ outcome: 'transitioned' });
    expect(api.calls).toHaveLength(3);
    expect(new Set(api.calls.map((call) => call.init.body)).size).toBe(1);
    expect(api.moved()).toBe(1);
  });

  test('returns a skip with its reason, and does not ask again', async () => {
    const api = tessl([{ data: { outcome: 'skipped', reason: 'ambiguous' } }]);
    const answer = await transitionIssue(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer).toEqual({ outcome: 'skipped', reason: 'ambiguous' });
    expect(api.calls).toHaveLength(1);
  });

  test('stops when Tessl does not let the run move its issue', async () => {
    const api = tessl([{ status: 404, data: undefined }]);
    const answer = await transitionIssue(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer.outcome).toBe('skipped');
    expect(api.calls).toHaveLength(1);
  });

  test('gives up as skipped when no answer ever comes', async () => {
    const api = tessl([{ status: 503, data: undefined }]);
    const answer = await transitionIssue(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
      attempts: 3,
    });
    expect(answer).toEqual({
      outcome: 'skipped',
      reason: 'gave up after Tessl answered 503',
    });
    expect(api.calls).toHaveLength(3);
  });

  test('names each move with its own operation', () => {
    expect(OPERATION_IDS.start).not.toBe(OPERATION_IDS.blocked);
  });
});

describe('transition-issue.mjs', () => {
  async function run(args, data = { outcome: 'transitioned' }) {
    const bodies = [];
    const server = Bun.serve({
      port: 0,
      async fetch(request) {
        bodies.push(await request.json());
        return json(200, data);
      },
    });
    try {
      const child = Bun.spawn([process.execPath, SCRIPT, ...args], {
        stdout: 'pipe',
        stderr: 'pipe',
        env: {
          ...process.env,
          TESSL_API_BASE_URL: `http://127.0.0.1:${server.port}`,
          TESSL_LAUNCH_RUN_ID: 'run-1',
          TESSL_TOKEN: 'run-key',
        },
      });
      const exitCode = await child.exited;
      const stdout = await new Response(child.stdout).text();
      return { exitCode, stdout, bodies };
    } finally {
      server.stop(true);
    }
  }

  test('makes the start move and exits 0 when the issue moved', async () => {
    const result = await run(['start']);
    expect(result.exitCode).toBe(0);
    expect(JSON.parse(result.stdout)).toEqual({ outcome: 'transitioned' });
    expect(result.bodies).toEqual([
      { operationId: OPERATION_IDS.start, move: 'start' },
    ]);
  });

  test('makes the blocked move under its own operation', async () => {
    const result = await run(['blocked']);
    expect(result.bodies).toEqual([
      { operationId: OPERATION_IDS.blocked, move: 'blocked' },
    ]);
  });

  test('exits 1 and prints the reason when the move was skipped', async () => {
    const result = await run(['start'], {
      outcome: 'skipped',
      reason: 'not_in_source_category',
    });
    expect(result.exitCode).toBe(1);
    expect(JSON.parse(result.stdout)).toEqual({
      outcome: 'skipped',
      reason: 'not_in_source_category',
    });
  });

  test('takes exactly one known move', async () => {
    for (const args of [[], ['done'], ['start', 'blocked']]) {
      const result = await run(args);
      expect(result.exitCode).toBe(2);
      expect(result.bodies).toEqual([]);
    }
  });
});
