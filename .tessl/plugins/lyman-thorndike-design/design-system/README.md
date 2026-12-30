# lyman-thorndike-design/design-system

Skills for teams building Lyman, Thorndike web front ends (the trader UI, client portal, research portal and public site) with the design system in this repo.

| Skill | Use it when |
| --- | --- |
| `brand-voice` | Writing any UI copy, client message, statement or error text |
| `design-tokens` | Styling a page, choosing colours or type, or reviewing CSS |
| `ui-components` | Building a page with Button, AccountCard, LedgerTable or Wordmark |
| `logo-usage` | Placing the logo, a favicon or an app icon |

Three rules are always in the agent's context, whether or not a skill loads. They hold the brand book's non-negotiables and point to the skills for detail:

| Rule | Covers |
| --- | --- |
| `rules/brand-voice.md` | The firm's name, tone, exact money and dates, button labels |
| `rules/visual-design.md` | Tokens only, surfaces, claret and brick, no shadows, radius, type, icons |
| `rules/components-and-logo.md` | Using the shared components and logo files instead of hand-built ones |

Each skill has a `verifiers/` folder: one verifier per instruction in the skill that can be checked in a file. `tessl change verify` has a judge check code against them, using the `verify` groups in this repo's `tessl.json`. From the repo root, `npm run lint:verifiers` checks them for free, `npm run verify:plan` shows what a full run would judge, and `npm run verify` and `npm run verify:all` run the judge (both spend Tessl credits).

Install it with `tessl install lyman-thorndike-design/design-system`. It's maintained by the design system team; changes to the brand book in this repo land here in the same PR.
