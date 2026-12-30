import { describe, expect, test } from 'bun:test';
import { fileURLToPath } from 'node:url';

import {
  HOLD_OPERATION_ID,
  UNNAMED_HOLD_TEXT,
  holdForBlockers,
  holdTextOf,
  readBlockers,
} from './hold-for-blockers.mjs';
import {
  MAX_TEXT_LENGTH,
  OPERATION_ID,
  QUESTION_OPERATION_ID,
  WORKING_OPERATION_ID,
} from './post-issue-comment.mjs';

const SCRIPT = fileURLToPath(
  new URL('./hold-for-blockers.mjs', import.meta.url),
);

const RUN = {
  apiBaseUrl: 'https://api.example.test/',
  launchRunId: 'run-1',
  token: 'run-key',
};

const noDelay = async () => {};

const blocked = (openBlockerKeys, unnamedOpenBlockers = false) => ({
  observation: 'unresolved-blocker',
  openBlockerKeys,
  unnamedOpenBlockers,
});

// A Tessl that answers the blockers read with `reads` in turn and every
// comment call with `comment`, keeping one comment per operation as the run
// comment endpoint does, and records each call.
function tessl({ reads, comment = 'published', move = 'transitioned' }) {
  const calls = { reads: 0, comments: [], moves: [] };
  const posted = new Set();
  const fetchImpl = async (url, init) => {
    if (url.endsWith('/jira-blockers')) {
      expect(init.method).toBe('GET');
      expect(init.headers.Authorization).toBe('Bearer run-key');
      const next = reads[Math.min(calls.reads, reads.length - 1)];
      calls.reads += 1;
      if (next instanceof Error) throw next;
      if (typeof next === 'number') return new Response('{}', { status: next });
      return new Response(JSON.stringify({ data: next }), { status: 200 });
    }
    if (url.endsWith('/jira-issue-transitions')) {
      calls.moves.push(JSON.parse(init.body));
      if (move instanceof Error) throw move;
      if (typeof move === 'number') return new Response('{}', { status: move });
      return new Response(
        JSON.stringify({
          data:
            move === 'skipped'
              ? { outcome: 'skipped', reason: 'not assigned to Tessl' }
              : { outcome: move },
        }),
        { status: 200 },
      );
    }
    expect(url).toBe(
      'https://api.example.test/experimental/launch-runs/run-1/jira-issue-comments',
    );
    const body = JSON.parse(init.body);
    calls.comments.push(body);
    const next = Array.isArray(comment)
      ? comment[Math.min(calls.comments.length - 1, comment.length - 1)]
      : comment;
    if (next === 'published-then-lost') {
      posted.add(body.operationId);
      throw new TypeError('socket hang up');
    }
    const outcome =
      next === 'published' && posted.has(body.operationId) ? 'published' : next;
    if (outcome === 'published') posted.add(body.operationId);
    return new Response(JSON.stringify({ data: { outcome } }), {
      status: 200,
    });
  };
  return { fetchImpl, calls, posted };
}

describe('holdTextOf', () => {
  test('names one open blocker', () => {
    expect(holdTextOf(blocked(['OPS-7']))).toBe(
      'Tessl is holding this issue and has made no change: it is blocked by OPS-7, which is still open. Assign the issue to Tessl again, or launch Tessl on it, once it is resolved.',
    );
  });

  test('names every open blocker, across spaces', () => {
    expect(holdTextOf(blocked(['OPS-7', 'WEB-12', 'OPS-9']))).toContain(
      'it is blocked by OPS-7, WEB-12 and OPS-9, which are still open.',
    );
  });

  test('says there are others when one cannot be named', () => {
    expect(holdTextOf(blocked(['OPS-7'], true))).toContain(
      'it is blocked by OPS-7 and another linked issue, which are still open.',
    );
  });

  test('names a 51st open blocker', () => {
    const keys = Array.from({ length: 51 }, (_, index) => `OPS-${index + 1}`);
    expect(holdTextOf(blocked(keys))).toContain(
      'OPS-49, OPS-50 and OPS-51, which are still open.',
    );
  });

  test('names the leading blockers that fit one comment, and the rest as another', () => {
    const keys = Array.from(
      { length: 400 },
      (_, index) => `LONGSPACE-${index + 1}`,
    );
    const text = holdTextOf(blocked(keys));
    expect(text.length).toBeLessThanOrEqual(MAX_TEXT_LENGTH);
    expect(text).toContain('it is blocked by LONGSPACE-1, LONGSPACE-2,');
    expect(text).toContain(' and another linked issue, which are still open.');
    expect(text).not.toContain('LONGSPACE-400');
  });

  test('uses the generic text when no open blocker can be named', () => {
    expect(holdTextOf(blocked([], true))).toBe(UNNAMED_HOLD_TEXT);
    expect(holdTextOf(blocked(['<a href=x>', 'ops-1'], false))).toBe(
      UNNAMED_HOLD_TEXT,
    );
  });

  test('never asks for a reply', () => {
    for (const text of [holdTextOf(blocked(['OPS-7'])), UNNAMED_HOLD_TEXT]) {
      expect(text.toLowerCase()).not.toContain('repl');
    }
  });
});

describe('readBlockers', () => {
  test('asks again after a lost or failed read', async () => {
    const api = tessl({
      reads: [new TypeError('reset'), 503, blocked(['OPS-7'])],
    });
    expect(
      await readBlockers(RUN, { fetchImpl: api.fetchImpl, delay: noDelay }),
    ).toEqual(blocked(['OPS-7']));
    expect(api.calls.reads).toBe(3);
  });

  test('reads a refused, malformed or missing answer as unknown', async () => {
    for (const reads of [
      [404],
      [{ observation: 'clear' }],
      [{ ...blocked(['OPS-7']), openBlockerKeys: 'OPS-7' }],
      [500],
    ]) {
      const api = tessl({ reads });
      expect(
        await readBlockers(RUN, { fetchImpl: api.fetchImpl, delay: noDelay }),
      ).toEqual({
        observation: 'unknown',
        openBlockerKeys: [],
        unnamedOpenBlockers: false,
      });
    }
  });
});

describe('holdForBlockers', () => {
  test('holds and explains once under its own operation', async () => {
    const api = tessl({ reads: [blocked(['OPS-7'])] });
    expect(
      await holdForBlockers(RUN, { fetchImpl: api.fetchImpl, delay: noDelay }),
    ).toEqual({
      decision: 'hold',
      observation: 'unresolved-blocker',
      comment: 'published',
      transition: 'transitioned',
    });
    expect(api.calls.moves).toEqual([
      { operationId: 'transition-blocked', move: 'blocked' },
    ]);
    expect(api.calls.comments).toEqual([
      {
        operationId: HOLD_OPERATION_ID,
        text: holdTextOf(blocked(['OPS-7'])),
      },
    ]);
    expect(
      new Set([
        HOLD_OPERATION_ID,
        OPERATION_ID,
        QUESTION_OPERATION_ID,
        WORKING_OPERATION_ID,
      ]).size,
    ).toBe(4);
  });

  test('a second delivery of the same decision joins the first comment', async () => {
    const api = tessl({ reads: [blocked(['OPS-7'])] });
    const deps = { fetchImpl: api.fetchImpl, delay: noDelay };
    await holdForBlockers(RUN, deps);
    await holdForBlockers(RUN, deps);
    expect(api.calls.comments).toHaveLength(2);
    expect(new Set(api.calls.comments.map((c) => JSON.stringify(c))).size).toBe(
      1,
    );
    expect(api.posted.size).toBe(1);
  });

  test('a lost acknowledgement asks again with the same text and posts once', async () => {
    const api = tessl({
      reads: [blocked(['OPS-7'])],
      comment: ['published-then-lost', 'published'],
    });
    const answer = await holdForBlockers(RUN, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer.comment).toBe('published');
    expect(api.calls.comments).toHaveLength(2);
    expect(api.calls.comments[0]).toEqual(api.calls.comments[1]);
    expect(api.posted.size).toBe(1);
  });

  test('still holds when Jira refuses the comment', async () => {
    const api = tessl({ reads: [blocked([], true)], comment: 'refused' });
    expect(
      await holdForBlockers(RUN, { fetchImpl: api.fetchImpl, delay: noDelay }),
    ).toEqual({
      decision: 'hold',
      observation: 'unresolved-blocker',
      comment: 'refused',
      transition: 'transitioned',
    });
  });

  test('still holds, comments and reports waiting when the move is skipped or fails', async () => {
    for (const move of ['skipped', 409, 404, new TypeError('reset')]) {
      const api = tessl({ reads: [blocked(['OPS-7'])], move });
      const answer = await holdForBlockers(RUN, {
        fetchImpl: api.fetchImpl,
        delay: noDelay,
        attempts: 2,
      });
      expect(answer).toEqual({
        decision: 'hold',
        observation: 'unresolved-blocker',
        comment: 'published',
        transition: 'skipped',
      });
      expect(api.calls.comments).toHaveLength(1);
      expect(api.calls.moves.length).toBeGreaterThan(0);
    }
  });

  test('carries on without a comment when clear or unknown', async () => {
    for (const observation of ['no-unresolved-blocker', 'unknown']) {
      const api = tessl({
        reads: [
          { observation, openBlockerKeys: [], unnamedOpenBlockers: false },
        ],
      });
      expect(
        await holdForBlockers(RUN, {
          fetchImpl: api.fetchImpl,
          delay: noDelay,
        }),
      ).toEqual({ decision: 'continue', observation });
      expect(api.calls.comments).toEqual([]);
      expect(api.calls.moves).toEqual([]);
    }
  });
});

describe('hold-for-blockers.mjs', () => {
  async function run(read, args = []) {
    const requests = [];
    const server = Bun.serve({
      port: 0,
      async fetch(request) {
        const { pathname } = new URL(request.url);
        if (pathname.endsWith('/jira-blockers')) {
          requests.push({ pathname });
          return Response.json({ data: read });
        }
        requests.push({ pathname, body: await request.json() });
        if (pathname.endsWith('/jira-issue-transitions'))
          return Response.json({ data: { outcome: 'transitioned' } });
        return Response.json({ data: { outcome: 'published' } });
      },
    });
    try {
      const child = Bun.spawn([process.execPath, SCRIPT, ...args], {
        stdin: new Blob(['ignored private diagnostics']),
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
      return { exitCode, stdout, requests };
    } finally {
      server.stop(true);
    }
  }

  test('reads, holds and posts the composed text, reading no stdin', async () => {
    const result = await run(blocked(['OPS-7']));
    expect(result.exitCode).toBe(0);
    expect(JSON.parse(result.stdout)).toEqual({
      decision: 'hold',
      observation: 'unresolved-blocker',
      comment: 'published',
      transition: 'transitioned',
    });
    expect(result.requests).toEqual([
      { pathname: '/experimental/launch-runs/run-1/jira-blockers' },
      {
        pathname: '/experimental/launch-runs/run-1/jira-issue-comments',
        body: {
          operationId: HOLD_OPERATION_ID,
          text: holdTextOf(blocked(['OPS-7'])),
        },
      },
      {
        pathname: '/experimental/launch-runs/run-1/jira-issue-transitions',
        body: { operationId: 'transition-blocked', move: 'blocked' },
      },
    ]);
  });

  test('takes no arguments', async () => {
    const result = await run(blocked(['OPS-7']), ['--text', 'x']);
    expect(result.exitCode).toBe(2);
    expect(result.requests).toEqual([]);
  });
});
