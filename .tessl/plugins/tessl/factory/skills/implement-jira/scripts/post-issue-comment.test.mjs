import { describe, expect, test } from 'bun:test';
import { Readable } from 'node:stream';
import { fileURLToPath } from 'node:url';

import {
  MAX_INPUT_BYTES,
  MAX_TEXT_LENGTH,
  OPERATION_ID,
  QUESTION_OPERATION_ID,
  WORKING_OPERATION_ID,
  WORKING_TEXT,
  postIssueComment,
  readBoundedText,
  validateText,
} from './post-issue-comment.mjs';

const SCRIPT = fileURLToPath(
  new URL('./post-issue-comment.mjs', import.meta.url),
);

const REQUEST = {
  apiBaseUrl: 'https://api.example.test/',
  launchRunId: 'run-1',
  token: 'run-key',
  text: 'Checked the export: it already writes UTF-8.',
};

const noDelay = async () => {};

const json = (status, outcome) =>
  new Response(JSON.stringify({ data: { outcome } }), { status });

// A Tessl that keeps one operation per (run, operationId), answers each call
// with the scripted response, and counts the comments the operation posted.
function tessl(answers) {
  const calls = [];
  let posted = 0;
  const fetchImpl = async (url, init) => {
    calls.push({ url, init, body: JSON.parse(init.body) });
    const next = answers[Math.min(calls.length - 1, answers.length - 1)];
    if (next === 'published-then-lost') {
      posted = 1;
      throw new TypeError('socket hang up');
    }
    if (next instanceof Error) throw next;
    if (next.outcome === 'published') posted = 1;
    return json(next.status ?? 200, next.outcome);
  };
  return { fetchImpl, calls, posted: () => posted };
}

describe('postIssueComment', () => {
  test('posts the text as the run, under its one operation', async () => {
    const api = tessl([{ outcome: 'published' }]);
    const answer = await postIssueComment(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer).toEqual({ outcome: 'published' });
    expect(api.calls).toHaveLength(1);
    expect(api.calls[0].url).toBe(
      'https://api.example.test/experimental/launch-runs/run-1/jira-issue-comments',
    );
    expect(api.calls[0].init.headers.Authorization).toBe('Bearer run-key');
    expect(api.calls[0].body).toEqual({
      operationId: OPERATION_ID,
      text: REQUEST.text,
    });
  });

  test('asks again with the same operation and text after a lost answer, and posts once', async () => {
    const api = tessl(['published-then-lost', { outcome: 'published' }]);
    const answer = await postIssueComment(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer).toEqual({ outcome: 'published' });
    expect(api.posted()).toBe(1);
    expect(
      new Set(api.calls.map((call) => JSON.stringify(call.body))).size,
    ).toBe(1);
  });

  test('asks again while the operation is pending', async () => {
    const api = tessl([
      { status: 202, outcome: 'pending' },
      { status: 202, outcome: 'pending' },
      { outcome: 'published' },
    ]);
    const answer = await postIssueComment(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer).toEqual({ outcome: 'published' });
    expect(api.calls).toHaveLength(3);
  });

  test.each(['refused', 'uncertain'])(
    'stops at %s without asking again',
    async (outcome) => {
      const api = tessl([{ outcome }, { outcome: 'published' }]);
      const answer = await postIssueComment(REQUEST, {
        fetchImpl: api.fetchImpl,
        delay: noDelay,
      });
      expect(answer).toEqual({ outcome });
      expect(api.calls).toHaveLength(1);
    },
  );

  test('stops when Tessl does not let the run comment', async () => {
    const api = tessl([{ status: 404, outcome: undefined }]);
    const answer = await postIssueComment(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
    });
    expect(answer.outcome).toBe('refused');
    expect(api.calls).toHaveLength(1);
  });

  test('gives up as uncertain when no answer ever comes', async () => {
    const api = tessl([new TypeError('connection refused')]);
    const answer = await postIssueComment(REQUEST, {
      fetchImpl: api.fetchImpl,
      delay: noDelay,
      attempts: 3,
    });
    expect(answer.outcome).toBe('uncertain');
    expect(api.calls).toHaveLength(3);
  });
});

describe('readBoundedText', () => {
  test('reads every chunk as UTF-8', async () => {
    const stream = Readable.from([
      Buffer.from('Checked the '),
      Buffer.from('export ✓'),
    ]);
    expect(await readBoundedText(stream)).toBe('Checked the export ✓');
  });

  test('stops past the byte bound', async () => {
    const stream = Readable.from([Buffer.alloc(MAX_INPUT_BYTES + 1, 'a')]);
    expect(await readBoundedText(stream)).toBeUndefined();
  });
});

describe('validateText', () => {
  test('normalizes line endings and trims', () => {
    expect(validateText('  one\r\ntwo\t\n')).toBe('one\ntwo');
  });

  test.each([
    ['empty', ' \n '],
    ['too long', 'a'.repeat(MAX_TEXT_LENGTH + 1)],
    ['a control character', 'one\u0007two'],
  ])('refuses %s text', (_, text) => {
    expect(validateText(text)).toBeUndefined();
  });
});

describe('post-issue-comment.mjs', () => {
  // Runs the script with `stdin` against a Tessl that records each body and
  // answers `published`.
  async function run(stdin, args = []) {
    const bodies = [];
    const server = Bun.serve({
      port: 0,
      async fetch(request) {
        bodies.push(await request.json());
        return json(200, 'published');
      },
    });
    try {
      const child = Bun.spawn([process.execPath, SCRIPT, ...args], {
        stdin: new Blob([stdin]),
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

  test('posts the validated explanation read from stdin', async () => {
    const result = await run(
      '  Checked the export: it already writes UTF-8.\r\n',
    );
    expect(result.exitCode).toBe(0);
    expect(JSON.parse(result.stdout)).toEqual({ outcome: 'published' });
    expect(result.bodies).toEqual([
      { operationId: OPERATION_ID, text: REQUEST.text },
    ]);
  });

  test('sends nothing when stdin is not an acceptable explanation', async () => {
    const result = await run('one\u0007two');
    expect(result.exitCode).toBe(1);
    expect(JSON.parse(result.stdout).outcome).toBe('refused');
    expect(result.bodies).toEqual([]);
  });

  test('posts a question under the question operation with --question', async () => {
    const result = await run('Which branch should I use?', ['--question']);
    expect(result.exitCode).toBe(0);
    expect(result.bodies).toEqual([
      {
        operationId: QUESTION_OPERATION_ID,
        text: 'Which branch should I use?',
      },
    ]);
  });

  test('posts the stock working note under its own operation with --working', async () => {
    const result = await run('ignored private diagnostics', ['--working']);
    expect(result.exitCode).toBe(0);
    expect(result.bodies).toEqual([
      { operationId: WORKING_OPERATION_ID, text: WORKING_TEXT },
    ]);
    expect(
      new Set([OPERATION_ID, QUESTION_OPERATION_ID, WORKING_OPERATION_ID]).size,
    ).toBe(3);
  });

  test('takes no other arguments', async () => {
    const result = await run(REQUEST.text, ['--text-file', '/etc/passwd']);
    expect(result.exitCode).toBe(2);
    expect(result.bodies).toEqual([]);
  });
});
