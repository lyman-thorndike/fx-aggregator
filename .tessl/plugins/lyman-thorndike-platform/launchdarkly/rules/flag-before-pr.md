# Flag your own change before opening a pull request

When you've implemented a change and are about to open a pull request for it, decide whether it ships behind a LaunchDarkly flag first. This applies to the run that writes the change, not to a run answering review comments on a pull request that's already open.

1. Commit the change, then run the `should-flag-change` skill on the branch against its base. It reads committed work only. Its verdict is the decision, not your own read of the diff.
2. If the verdict is `suggested` or `reuse-existing`, and `needs_human` isn't set:
   - Create the flag with `launchdarkly-flag-create`, or use the existing flag it names, so that it serves the behaviour from before the change in every environment. That isn't always "off": see the rule on a new flag serving the old behaviour.
   - Put the change behind the repository's own flag interface, with the code's fallback also giving the old behaviour.
   - Add a test with the flag on (new behaviour) and one with it off (old behaviour), run them, and commit to the same branch.
   - Say in the pull request which flag guards which change.
3. Don't start a release (`flag-release`). Rolling a flag out needs release plans and a person's decision for each environment.
4. Leave the change unflagged, and say why in the pull request, when:
   - the verdict has `needs_human` set (quote its question),
   - the repository has no flag interface or LaunchDarkly SDK to put the change behind (don't invent one), or
   - creating the flag fails for any reason other than it already existing.
   Never claim a flag you didn't create and wire in.

Use these three skills directly rather than `flag-and-release-change`, which stops for approval between planning and implementing. The flag-check review on the pull request still runs independently; your own verdict doesn't replace it.
