# A new flag serves the behaviour from before the change

This applies to any run that creates a LaunchDarkly flag, or puts a change behind an existing one: an implementing run, a run answering a "needs a flag" review comment, or anything else.

Before you create or wire a flag, work out which variation gives the behaviour users have today, before your change. That variation is the one the flag must serve, in every environment, until a person decides to roll the change out. "Off" is not automatically safe:

- **New behaviour** (a new feature or path): the old behaviour is the off variation, so create the flag with targeting off.
- **Behaviour that already exists** (the flag can take something away), or **a kill switch** (off means "stop doing this"): today's behaviour is the on side. Either make that value the off variation when you create the flag, or turn targeting on with the default rule serving it.

The fallback value in code, used when LaunchDarkly can't be reached, must be the same old behaviour.

Then read the flag back in every environment, with your LaunchDarkly tools, and confirm which variation each one actually serves. Don't say a flag is done, in a pull request or anywhere else, until that check matches the old behaviour. If you can't make it match, say so plainly rather than leaving a flag that changes behaviour as soon as it's deployed.
