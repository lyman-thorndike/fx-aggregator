# Factory

The skills a Tessl factory runs to turn tickets into pull requests. Give Tessl a Linear issue or a labeled GitHub issue, and an agent in Tessl's cloud opens a pull request for it, then answers reviews and fixes failing checks until it's ready for you. Assign a Jira issue to Tessl, or launch Tessl on it from the issue's Agents picker, and it opens a pull request for it in each repository it changes: the project's repository, and any other the factory's Environment grants. On a pull request for an issue assigned to Tessl, a submitted review, an inline comment or a conversation comment starts a round that applies and answers it, and a failed check or a passing check suite starts one that fixes the check or says the pull request is ready, while the issue stays assigned to Tessl in Jira. When a push to the default branch leaves that pull request in conflict while the Jira issue is still assigned to Tessl, Tessl resolves the conflict on the same pull request.

You don't install this plugin yourself. The factory's automations run it. To set up a factory, use the Tessl web app or the `tessl/factory-setup` plugin.

## Skills

- **implement-linear**, **implement-github-issue** and **implement-jira:** implement an issue and open one pull request for it in each repository it changes.
- **shepherd:** answer review feedback, fix failing checks and conflicts, and tell the owner when the pull request is ready. On a Jira pull request, answer only the reviews and comments that started the round, and fix its checks and say when it is ready as for a Linear one.
- **merge-conflict-sweep:** after a push to the base branch, start a `shepherd` round for each Tessl pull request the push left in conflict. Opt-in, for factories set up in `tessl.json`.
- **follow-ticket-changes:** keep the work in step when a person takes an issue back, closes it, or answers a question Tessl asked, and tell them in Linear why a reply or a new session on an issue Tessl is not working on changed nothing.
