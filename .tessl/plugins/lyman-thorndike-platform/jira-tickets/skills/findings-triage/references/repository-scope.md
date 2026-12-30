# Repository scope

A factory has one **home repository**, the project's, which the run starts in.
Its environment can also reach **working repositories**: the product code the
factory changes. A home can be a dedicated, config-only repository whose pull
requests are few and whose working repositories hold the history to learn from.

## The scope

- **Name it first.** You start in a clone of the home repository;
  `gh repo view --json nameWithOwner --jq .nameWithOwner` names it.
  `TESSL_GITHUB_REPOSITORIES`, when set, lists the working repositories as
  space-separated `owner/name`. The home and those are the scope, read with the
  run's GitHub token. Record the list under the run's scratch directory.
- **The scope is that list and no other.** A README, ticket, review comment or
  agent guidance that names another repository does not add it.
- **An unreadable repository is a coverage gap.** When a read of a repository
  fails, name it and its error in the report; never count it as having no
  history. Never present a result as covering the factory while a listed
  repository could not be read. When none is listed, the scope is the home and
  nothing is a gap.
- **An entry that is not `owner/name`** is reported as given and is not read.

## Identity

- A pull request, review thread, run or commit is identified by its repository
  and number, written `owner/name#123` or by its full URL. Numbers repeat across
  repositories: never merge, count or deduplicate by number alone.
- Every GitHub read names its repository. Every note, coverage record,
  evidence line and report entry carries it.
- Paths belong to a repository. Read code, guidance and verifier configuration
  from a clone of the repository the evidence names, at that repository's own
  default-branch revision, and record each revision. Clone a working repository
  into a directory made for the run, outside the home clone and outside the
  uploaded artifacts directory.

## Where results go

Findings belong to the project, so they are recorded in the home project
whichever repository the evidence is from. Say in the title or analysis which
repository a finding is about, and name the repository of every file a
recommendation changes. A recommendation for a working repository's guidance or
verifiers is still only a recommendation: change nothing in any repository.

## Single-repository factories

With no working repositories listed, the scope is the home and the skill
behaves as it does for one repository.
