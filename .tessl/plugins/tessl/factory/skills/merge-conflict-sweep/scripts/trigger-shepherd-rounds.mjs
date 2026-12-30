#!/usr/bin/env node
// Starts one round of the fixer action the listing names for each
// conflicting factory pull request the agent decided to wake, and writes the run's `launch-result.json` by joining
// the listing's fact sheets, the agent's decisions and the trigger outcomes.
// Reads no pull request or issue; its only writes are `tessl action trigger`
// calls and the result. `main` runs when the file is the entry point.

import { createHash } from 'node:crypto';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { basename, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  DEFAULT_DIR,
  NOT_REACHED_REASON,
  boundsFrom,
  flagValue,
  parseJson,
  parseUntil,
  readJson,
  realClock,
  runCommand,
  writeJson,
} from './sweep-common.mjs';

export const ISSUE_SOURCES = ['branch', 'description'];
export const DECISIONS = ['trigger', 'skip'];

/** Why a PR whose trigger calls the end time cut off before its own retries ran out is skipped. */
export function cutShortReason(reason) {
  return `${reason}; the script's end time came before its retries ran out, and the next sweep takes it up`;
}

/**
 * One request per PR head: the trigger route records an id once. The PR is
 * its repository and number together, and the route takes at most 128
 * characters with no `#`, so the id carries the number for a reader and a hash
 * of the repository, number and head, not the three joined.
 */
export function requestId(repository, number, headSha) {
  const digest = createHash('sha256')
    .update(`${repository.toLowerCase()}#${number}@${headSha}`)
    .digest('hex')
    .slice(0, 40);
  return `merge-conflict:${number}@${digest}`;
}

/**
 * The per-PR key, held at limit 1, that serialises the fixer's rounds on a PR.
 * The request holds it itself, so its round waits behind those rounds. It is
 * the key setup gives `shepherd`, `github:pr:<owner/name>:<number>`: a number
 * alone names a different PR in each repository.
 */
export function prConcurrencyKey(repository, number) {
  return `github:pr:${repository}:${number}`;
}

/**
 * The per-PR key a factory set up before keys named the repository still
 * gives `shepherd`, `github:pr:<number>`. Nothing rewrites stored Loops, so
 * the request holds it too, or its round would run alongside such a factory's
 * rounds on the PR. While it is held, sweep-started rounds on same-numbered
 * PRs in different repositories wait for each other. Drop it once no factory
 * holds the number-only key.
 */
export function legacyPrConcurrencyKey(number) {
  return `github:pr:${number}`;
}

/**
 * The arguments of the `tessl action trigger` call that wakes `action` for one
 * PR, naming it by its repository and number, since the number alone names a
 * different PR in each repository. The link starts the round's run carrying the PR, so a lookup by PR finds
 * sweep-started rounds, and the label fragments name the PR and the sweep in
 * the run's label, as in `shepherd #42 merge-conflict-sweep`.
 */
export function triggerArgs(pr, action) {
  return [
    'action',
    'trigger',
    action,
    '--json',
    '--input',
    `GITHUB_PR_NUMBER=${pr.number}`,
    '--input',
    `GITHUB_REPOSITORY=${pr.repository}`,
    '--request-id',
    requestId(pr.repository, pr.number, pr.headRefOid),
    '--concurrency-key',
    `${prConcurrencyKey(pr.repository, pr.number)}=1`,
    '--concurrency-key',
    `${legacyPrConcurrencyKey(pr.number)}=1`,
    '--link',
    `references:github_pr=${pr.url}`,
    '--label-fragment',
    `#${pr.number}`,
    '--label-fragment',
    'merge-conflict-sweep',
  ];
}

/**
 * What is wrong with the agent's decision for a fact sheet, as a list of
 * problems, empty when it is well formed. This checks the decision's shape and
 * that its evidence names what the fact sheet holds, not whether the decision
 * is the right one.
 */
export function decisionProblems(sheet, decision) {
  const at = `decisions/${sheet.number}.json`;
  if (decision === undefined) return [`${at} is missing`];
  if (decision === null || typeof decision !== 'object')
    return [`${at} is not a JSON object`];
  const problems = [];
  if (decision.number !== sheet.number)
    problems.push(`${at} names number ${decision.number}`);
  if (!DECISIONS.includes(decision.decision))
    problems.push(`${at} decision is not one of ${DECISIONS.join(', ')}`);
  if (typeof decision.reason !== 'string' || !decision.reason.trim())
    problems.push(`${at} has no reason`);
  else if (/[\r\n]/.test(decision.reason))
    problems.push(`${at} reason is not one line`);
  // When the branch and a single identity marker name the issue, that is the
  // issue: never the same number read in the pull request's own repository.
  const plain = plainIdentityIssue(sheet);
  if (plain && decision.issue !== plain)
    problems.push(
      `${at} names ${decision.issue ?? 'no issue'}, but the branch and its identity marker name ${plain}`,
    );
  // A Jira branch's issue is its Jira task, never an issue its title or
  // description happens to name in another tracker.
  const jira = jiraIssue(sheet);
  if (jira && decision.issue !== jira)
    problems.push(
      `${at} names ${decision.issue ?? 'no issue'}, but the branch is the Jira Implement branch ${jira}`,
    );
  if (jira && decision.issue === jira && decision.issueSource !== 'branch')
    problems.push(
      `${at} names ${jira} from its ${decision.issueSource}, not its branch`,
    );
  if (decision.issue === null) {
    if (decision.decision === 'trigger')
      problems.push(`${at} triggers with no issue`);
    if (decision.issueSource !== null || decision.issueSourceText !== null)
      problems.push(`${at} has no issue but names a source`);
    return problems;
  }
  if (
    typeof decision.issue !== 'string' ||
    !Object.hasOwn(sheet.issues, decision.issue)
  )
    problems.push(`${at} issue ${decision.issue} is not in the fact sheet`);
  if (!ISSUE_SOURCES.includes(decision.issueSource))
    problems.push(
      `${at} issueSource is not one of ${ISSUE_SOURCES.join(', ')}`,
    );
  const quoted = decision.issueSourceText;
  const source =
    decision.issueSource === 'branch' ? [sheet.branch] : sheet.descriptionLines;
  if (typeof quoted !== 'string' || !quoted.trim())
    problems.push(`${at} has no issueSourceText`);
  else if (
    ISSUE_SOURCES.includes(decision.issueSource) &&
    !source.some((text) => text.includes(quoted))
  )
    problems.push(
      `${at} issueSourceText is not quoted from the fact sheet's ${decision.issueSource}`,
    );
  else if (
    typeof decision.issue === 'string' &&
    !(
      namesIssue(quoted, decision.issue) &&
      source.some(
        (text) => text.includes(quoted) && namesIssue(text, decision.issue),
      )
    )
  )
    problems.push(`${at} issueSourceText does not name ${decision.issue}`);
  if (
    decision.issueSource === 'branch' &&
    !isBranchSuffixFor(sheet.branchSuffix, decision.issue)
  )
    problems.push(
      `${at} issue ${decision.issue} is not the branch's whole suffix`,
    );
  if (
    typeof decision.issue === 'string' &&
    !GITHUB_ISSUE.test(decision.issue) &&
    /^issue-[1-9][0-9]*$/i.test(sheet.branchSuffix) &&
    decision.issueSource === 'branch'
  )
    problems.push(
      `${at} branch ${sheet.branch} names GitHub issue #${sheet.branchSuffix.slice('issue-'.length)}, not ${decision.issue}`,
    );
  const contradiction = eligibilityProblem(sheet, decision, at);
  if (contradiction) problems.push(contradiction);
  return problems;
}

const IDENTITY_IN_LINE =
  /<!--\s*tessl-factory:issue:\s*([A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+)#([1-9][0-9]*)\s*-->/;
const CLOSES_IN_LINE = /^[^A-Za-z0-9]*closes(?![A-Za-z0-9])/i;

/**
 * The GitHub issue a fact sheet names with no room for judgment: the branch
 * suffix is `issue-<n>`, one identity line names `<owner/name>#<n>` with the
 * same number, and no line begins with `Closes`. Null otherwise.
 */
export function plainIdentityIssue(sheet) {
  const branch = /^issue-([1-9][0-9]*)$/i.exec(sheet.branchSuffix ?? '');
  if (!branch) return null;
  const lines = sheet.descriptionLines ?? [];
  // Every identity marker counts, two on one line included.
  const identities = lines.flatMap((line) => [
    ...line.matchAll(new RegExp(IDENTITY_IN_LINE.source, 'g')),
  ]);
  if (
    identities.length !== 1 ||
    lines.some((line) => CLOSES_IN_LINE.test(line))
  )
    return null;
  const [, repository, number] = identities[0];
  return number === branch[1] ? `${repository}#${number}` : null;
}

/**
 * For a pull request whose issue the sheet names plainly, a decision that
 * contradicts the issue's read facts: a skip of an open issue that carries the
 * issue label, or a trigger of one that is closed or lacks it. Null otherwise,
 * and always null where identifying the issue takes judgment.
 */
export function eligibilityProblem(sheet, decision, at) {
  const jira = jiraIssue(sheet);
  if (jira && decision.issue === jira) {
    const facts = sheet.issues?.[jira];
    const active = facts?.tracker === 'jira' && facts.decision === 'active';
    const unaccepted = jiraDescriptionProblem(sheet);
    if (decision.decision === 'skip' && active && !unaccepted)
      return `${at} skips ${jira}, but Tessl answered active for it`;
    if (decision.decision === 'trigger' && !active)
      return `${at} triggers ${jira}, but Tessl answered ${facts?.decision ?? 'nothing readable'} for it`;
    if (decision.decision === 'trigger' && unaccepted)
      return `${at} triggers ${jira}, but ${unaccepted}, so the fixer would not take it as a Jira PR`;
    return null;
  }
  const issue = plainIdentityIssue(sheet);
  if (!issue || decision.issue !== issue) return null;
  const facts = sheet.issues?.[issue];
  if (facts?.tracker !== 'github') return null;
  const label = sheet.issueLabelFromDescription || sheet.githubIssueLabel;
  const eligible =
    facts.state === 'OPEN' && (facts.labels ?? []).includes(label);
  if (decision.decision === 'skip' && eligible)
    return `${at} skips ${issue}, but its fact sheet shows it open with the issue label ${label}`;
  if (decision.decision === 'trigger' && !eligible)
    return `${at} triggers ${issue}, but its fact sheet shows it ${facts.state === 'OPEN' ? `without the issue label ${label}` : 'closed'}`;
  return null;
}

// `Jira: <key>`, the line the fixer requires: the marker alone names no task.
const JIRA_LINE =
  /^[^A-Za-z0-9]*jira:[^A-Za-z0-9]*[A-Za-z][A-Za-z0-9_]*-[0-9]+(?![A-Za-z0-9_-])/i;

/**
 * Why a Jira PR's description is not one the fixer takes as a Jira PR: it has
 * no `Jira: <key>` line, or it has a `Closes` or identity line beside it. Null
 * when the description names the Jira task alone.
 */
export function jiraDescriptionProblem(sheet) {
  const lines = sheet.descriptionLines ?? [];
  const other = lines.find(
    (line) => CLOSES_IN_LINE.test(line) || IDENTITY_IN_LINE.test(line),
  );
  if (other) return `its description has the line ${JSON.stringify(other)}`;
  if (!lines.some((line) => JIRA_LINE.test(line)))
    return 'its description has no Jira: line naming a key';
  return null;
}

const JIRA_BRANCH_SUFFIX =
  /^jira-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}-\d+$/i;

/**
 * The Jira task a fact sheet's branch names, as its key in `issues`: the
 * whole Jira Implement suffix, upper-cased. Null for any other branch.
 */
export function jiraIssue(sheet) {
  const suffix = sheet.branchSuffix ?? '';
  return JIRA_BRANCH_SUFFIX.test(suffix) ? suffix.toUpperCase() : null;
}

// A GitHub issue: `#12` in the listed repository, or `owner/name#12`, the
// issue a multi-repository PR's identity line names in that repository.
const GITHUB_ISSUE = /^(?:([A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+))?#([1-9][0-9]*)$/;

/**
 * Whether quoted text names the issue: a Linear identifier anywhere in it,
 * ignoring case; a GitHub issue `#12` as `#12` or as a branch's `issue-12`;
 * and `owner/name#12` as that text, ignoring the case of the repository, or
 * as a branch's `issue-12`.
 */
export function namesIssue(text, issue) {
  const github = GITHUB_ISSUE.exec(issue);
  if (!github) return text.toUpperCase().includes(issue);
  const [, repository, number] = github;
  if (new RegExp(`\\bissue-${number}(?![0-9])`, 'i').test(text)) return true;
  if (!repository) return new RegExp(`#${number}(?![0-9])`).test(text);
  return (
    text.toLowerCase().includes(`${repository.toLowerCase()}#${number}`) &&
    new RegExp(`#${number}(?![0-9])`).test(text)
  );
}

/**
 * Whether a branch suffix is the whole name of the issue: `abc-45` for
 * `ABC-45`, `issue-12` for `#12` and for `owner/name#12`.
 */
export function isBranchSuffixFor(suffix, issue) {
  const github = GITHUB_ISSUE.exec(issue);
  if (github) return suffix.toLowerCase() === `issue-${github[2]}`;
  return suffix.toUpperCase() === issue;
}

/**
 * One decision's evidence for the result: the agent's choice, with the
 * issue's state, delegate id and entry time taken from the fact sheet.
 */
export function evidence(sheet, decision) {
  const facts = decision.issue === null ? null : sheet.issues[decision.issue];
  return {
    number: sheet.number,
    headSha: sheet.headSha,
    issue: decision.issue,
    issueSource: decision.issue === null ? null : decision.issueSource,
    issueSourceText: decision.issue === null ? null : decision.issueSourceText,
    state: facts?.state ?? facts?.decision ?? null,
    delegateId: facts?.delegateId ?? null,
    stateEnteredAt: facts?.stateEnteredAt ?? null,
    decision: decision.decision,
    reason: decision.reason,
  };
}

/**
 * Triggers each item, and retries each one whose call failed with its own
 * backoff, for `forMs` from its first attempt, until the end time. Calls
 * run one at a time, so while retries are due and PRs are still untried the
 * two take turns, and the PRs not yet tried still reach their first attempt.
 * Among due retries the one whose window ends first goes, and it takes an
 * untried PR's turn when its window would close before its next turn, so a PR
 * failing early still gets retries in its window under load. `call` returns
 * the item with `triggered` true or false. A call starts only when, run to its
 * timeout, it would end inside its item's window and by the end time. An item
 * is failed when its own window ran out without success, `cutShort` when the
 * end time came first, and `notReached` when no call for it could start.
 */
export async function triggerAll(
  items,
  call,
  policy,
  { clock, deadline, callMs },
) {
  const results = new Map();
  const untried = [...items];
  const retrying = [];
  // Whether a call starting at `at` would end inside the item's window and the end time.
  const fits = (entry, at) =>
    at + callMs <= entry.firstAt + policy.forMs && at + callMs <= deadline;
  // Stops retrying an item: failed when its own window is spent, cut short otherwise.
  const stop = (entry, at) => {
    retrying.splice(retrying.indexOf(entry), 1);
    const failed = { ...entry.result, attempts: entry.attempts };
    if (at + callMs <= entry.firstAt + policy.forMs) failed.cutShort = true;
    results.set(entry.item.number, failed);
  };
  const attempt = (entry) => {
    entry.attempts += 1;
    entry.result = call(entry.item);
    if (entry.result.triggered !== false) {
      results.set(entry.item.number, entry.result);
      return;
    }
    if (!retrying.includes(entry)) retrying.push(entry);
    entry.nextAt = clock.now() + entry.delay;
    entry.delay = Math.min(entry.delay * 2, policy.maxDelayMs);
    if (!fits(entry, entry.nextAt)) stop(entry, entry.nextAt);
  };
  let retriedLast = false;
  for (;;) {
    const now = clock.now();
    const due = retrying
      .filter((entry) => entry.nextAt <= now)
      .sort((a, b) => a.firstAt - b.firstAt)[0];
    const canStart = untried.length > 0 && now + callMs <= deadline;
    // Whether this retry would no longer fit after an untried PR's call run
    // to its timeout.
    const closing = due && !fits(due, now + callMs);
    if (due && (closing || !(canStart && retriedLast))) {
      retriedLast = true;
      if (fits(due, now)) {
        retrying.splice(retrying.indexOf(due), 1);
        attempt(due);
      } else stop(due, now);
    } else if (canStart) {
      retriedLast = false;
      const item = untried.shift();
      attempt({ item, attempts: 0, delay: policy.firstDelayMs, firstAt: now });
    } else if (retrying.length > 0) {
      await clock.sleep(
        Math.min(...retrying.map((entry) => entry.nextAt)) - now,
      );
    } else break;
  }
  return items.map((item) => {
    const result = results.get(item.number);
    if (!result) return { ...item, triggered: false, notReached: true };
    if (result.triggered !== false) return result;
    const { attempts, ...failed } = result;
    return attempts > 1
      ? { ...failed, reason: `${failed.reason} (${attempts} attempts)` }
      : failed;
  });
}

/**
 * The run's `launch-result.json`: succeeded with the output when every
 * trigger call succeeded, failed naming each PR whose call failed otherwise.
 */
export function launchResult({ output, failed, action }) {
  const counts = englishList([
    `decided ${output.decisions.length} conflicting factory pull requests`,
    ...triggeredClauses(output, action),
    `skipped ${output.skipped.length} of ${output.openPullRequests} open pull requests`,
  ]);
  if (failed.length === 0) {
    return {
      status: 'succeeded',
      summary: `The sweep ${counts}.`,
      output,
    };
  }
  return {
    status: 'failed',
    summary: `The sweep ${counts}; ${failed.length} trigger calls failed.`,
    reason: failed.map((item) => `#${item.number}: ${item.reason}`).join('; '),
  };
}

/**
 * The summary clauses for the sweep's `triggered` entries. A dry run made no
 * trigger call, so it gives only the number it would trigger. A real run
 * counts the trigger route's answers: `alreadyRecorded: false` is a new
 * request, `true` resends one the route already recorded for that head, and an
 * entry whose response carried no boolean `alreadyRecorded` is counted apart.
 */
function triggeredClauses({ dryRun, triggered }, action) {
  if (dryRun) return [`would trigger ${triggered.length}`];
  const count = (alreadyRecorded) =>
    triggered.filter((item) => item.alreadyRecorded === alreadyRecorded).length;
  const requests = (n, kind = '') =>
    `${n} ${kind}${n === 1 ? 'request' : 'requests'}`;
  const unknown = count(undefined);
  return [
    `made ${requests(count(false), `new ${action} `)}`,
    `resent ${requests(count(true))} already recorded for the same head commit`,
    ...(unknown > 0
      ? [
          `sent ${requests(unknown)} whose answer did not say whether it was new`,
        ]
      : []),
  ];
}

/** `a and b`, or `a, b, and c`. */
function englishList(clauses) {
  if (clauses.length <= 2) return clauses.join(' and ');
  return `${clauses.slice(0, -1).join(', ')}, and ${clauses.at(-1)}`;
}

/**
 * The triggers and the result, from what the listing wrote and the agent
 * decided. Throws, before any trigger call, when a decision is missing or
 * malformed, naming every problem. A dry run makes no trigger call. Nothing
 * runs past `until`.
 */
export async function triggerRounds({
  listing,
  listingSkipped,
  factSheets,
  decisions,
  trigger,
  clock,
  until,
  bounds,
}) {
  const problems = factSheets.flatMap((sheet) =>
    decisionProblems(sheet, decisions.get(sheet.number)),
  );
  const extra = [...decisions.keys()].filter(
    (number) => !factSheets.some((sheet) => sheet.number === number),
  );
  for (const number of extra)
    problems.push(`decisions/${number}.json has no fact sheet`);
  if (problems.length > 0)
    throw new Error(`the decisions are not ready: ${problems.join('; ')}`);

  const decided = factSheets.map((sheet) =>
    evidence(sheet, decisions.get(sheet.number)),
  );
  const toTrigger = decided
    .filter((item) => item.decision === 'trigger')
    .map(({ number, issue, headSha }) => ({ number, issue, headSha }));
  const urls = new Map(factSheets.map((sheet) => [sheet.number, sheet.url]));
  const action = listing.fixerAction;
  const { repository } = listing;
  const results = listing.dryRun
    ? toTrigger
    : await triggerAll(
        toTrigger,
        (item) => {
          const call = trigger(
            { ...item, repository, url: urls.get(item.number) },
            action,
          );
          if (!call.ok)
            return { ...item, triggered: false, reason: call.reason };
          return {
            ...item,
            triggered: true,
            requestId: requestId(repository, item.number, item.headSha),
            ...(typeof call.response?.alreadyRecorded === 'boolean'
              ? { alreadyRecorded: call.response.alreadyRecorded }
              : {}),
          };
        },
        bounds.triggerRetry,
        { clock, callMs: bounds.callTimeoutMs, deadline: until },
      );
  const unfinished = results
    .filter((item) => item.notReached || item.cutShort)
    .map(({ number, issue, reason, notReached }) => ({
      number,
      issue,
      reason: notReached ? NOT_REACHED_REASON : cutShortReason(reason),
    }));
  const decidedSkips = decided
    .filter((item) => item.decision === 'skip')
    .map(({ number, issue, reason }) => ({
      number,
      ...(issue === null ? {} : { issue }),
      reason,
    }));
  const output = {
    collectedAt: listing.collectedAt,
    dryRun: listing.dryRun,
    repository,
    baseBranch: listing.baseBranch,
    repositoryId: listing.repositoryId,
    openPullRequests: listing.counts.openPullRequests,
    counts: listing.counts,
    linearRequests: listing.linearRequests,
    githubIssueRequests: listing.githubIssueRequests,
    decisions: decided,
    triggered: results.filter((item) => item.triggered !== false),
    skipped: [...listingSkipped, ...decidedSkips, ...unfinished].sort(
      (a, b) => a.number - b.number,
    ),
  };
  return launchResult({
    output,
    action,
    failed: results.filter(
      (item) => item.triggered === false && !item.notReached && !item.cutShort,
    ),
  });
}

/** One `tessl action trigger` call, run to its timeout. */
export function commandTrigger(bounds) {
  return (item, action) => {
    const result = runCommand(
      'tessl',
      triggerArgs(
        {
          number: item.number,
          repository: item.repository,
          url: item.url,
          headRefOid: item.headSha,
        },
        action,
      ),
      { timeoutMs: bounds.callTimeoutMs },
    );
    if (!result.ok) return { ok: false, reason: result.reason };
    return { ok: true, response: parseJson(result.stdout) };
  };
}

/** Every JSON file in `dir`, keyed by its `<number>.json` name. */
function readNumbered(dir) {
  if (!existsSync(dir)) return new Map();
  return new Map(
    readdirSync(dir)
      .filter((name) => /^[0-9]+\.json$/.test(name))
      .map((name) => [
        Number(name.slice(0, -'.json'.length)),
        // A file that is not JSON reads as a string, which the checks name.
        parseJson(readFileSync(join(dir, name), 'utf8')) ?? 'not JSON',
      ]),
  );
}

/** What the listing wrote into `dir`, or an error when it wrote no listing. */
export function readListing(dir) {
  const listing = readJson(join(dir, 'listing.json'));
  if (!listing)
    throw new Error(`no listing in ${dir}: run list-conflicting-prs.mjs first`);
  if (typeof listing.fixerAction !== 'string' || !listing.fixerAction)
    throw new Error(`the listing in ${dir} names no fixer action`);
  if (typeof listing.repository !== 'string' || !listing.repository)
    throw new Error(`the listing in ${dir} names no repository`);
  const sheets = readNumbered(join(dir, 'facts'));
  const factSheets = listing.factSheets.map((number) => {
    const sheet = sheets.get(number);
    if (!sheet) throw new Error(`facts/${number}.json is missing from ${dir}`);
    if (typeof sheet.url !== 'string' || !sheet.url)
      throw new Error(`facts/${number}.json has no pull request url`);
    return sheet;
  });
  return {
    listing,
    listingSkipped: readJson(join(dir, 'listing-skipped.json')) ?? [],
    factSheets,
    decisions: readNumbered(join(dir, 'decisions')),
  };
}

async function main() {
  const until = parseUntil(flagValue('--until'));
  const bounds = boundsFrom(process.env.MERGE_CONFLICT_SWEEP_BOUNDS);
  const root = runCommand('git', ['rev-parse', '--show-toplevel']);
  if (!root.ok) throw new Error(`not in a clone: ${root.reason}`);
  const resultName = basename(flagValue('--result') ?? 'launch-result.json');
  const resultPath = join(root.stdout.trim(), resultName);
  const dir = DEFAULT_DIR;
  const result = await triggerRounds({
    ...readListing(dir),
    trigger: commandTrigger(bounds),
    clock: realClock,
    until,
    bounds,
  });
  writeJson(resultPath, result);
  process.stdout.write(
    `${result.status}: ${result.summary} Wrote ${resultPath}.\n`,
  );
  return result.status === 'succeeded' ? 0 : 1;
}

if (
  process.argv[1] &&
  resolve(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  main().then(
    (code) => process.exit(code),
    (error) => {
      process.stdout.write(`failed: ${error.message}\n`);
      process.exit(2);
    },
  );
}
