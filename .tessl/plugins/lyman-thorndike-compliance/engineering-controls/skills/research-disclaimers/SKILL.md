---
name: research-disclaimers
description: Apply FINRA Rule 2241 and SEC Regulation AC disclaimers and disclosure requirements to how equity research is published and distributed, including required disclosures, analyst certification, quiet periods, restricted-list checks and fair distribution. Use when changing how research reports are published, rendered, entitled, versioned or sent, wherever research is published.
---

# Research disclaimers and distribution

Equity research is regulated by FINRA Rule 2241 and SEC Regulation AC. These rules apply wherever research is published to clients.

## Every report page shows

1. **The analyst certification** (Regulation AC): that the views expressed accurately reflect the analyst's personal views, and whether the analyst received compensation related to the specific recommendation. It comes from the report's metadata; render it with the standard analyst-certification component (`<AnalystCertification>`). A report without a certification can't be published.
2. **The 2241 disclosures**, via the standard disclosures component (`<ResearchDisclosures>`): ratings definitions and distribution (the percentage of buy, hold and sell ratings, and of investment banking clients in each), the price chart with rating changes, and the firm's and analyst's conflicts (1% ownership, investment banking compensation, market making, analyst holdings). Rule 2241(c)(6) lets an electronic report link directly to the disclosures, but the link must be on the front page and prominent. Don't move it below the fold or into a menu.

Both components are mandatory on report pages. Never make them optional, collapsible-by-default, or conditional on the client type.

## At publish time

Run these checks when the report is published, not when it's uploaded; the lists change in between:

* **Restricted list:** if the subject company is on the restricted list (`RestrictedList.contains(issuer_id)`, served by the control room), block publication.
* **Quiet periods (2241(b)(2)(I)):** block research on an issuer for 10 days after an IPO the firm underwrote or dealt in, and 3 days after a secondary offering it managed or co-managed, unless Compliance has authorised a significant-news report. The issuer calendar is in `quiet_periods`.
* **Certification present** and disclosures current as of the last quarter-end.

A failed check blocks the publish and shows the author which check failed and why; the report stays in draft. The only override is the quiet-period significant-news exception: Compliance records its authorisation ID on the report (`compliance_override:`), and the publish log keeps it. There is no override for the restricted list.

## Distribution

* **No selective distribution.** A published report is released to every entitled client at the same time; internal trading desks don't see it first. Don't add early-access roles, preview links or staggered sends.
* **Entitlement is checked server-side** on every request. EU and UK clients see a report only if the entitlements service shows a research payment arrangement on file for them (MiFID II research rules).

## Records

Publication timestamps are records. Never edit a published report in place: publish a new version with its own timestamp, and keep the old one.

## Review checklist

- [ ] The analyst certification and 2241 disclosures render on every report page, linked from the front
- [ ] Restricted-list and quiet-period checks run at publish time, and a failure leaves the report in draft
- [ ] No early or selective access paths
- [ ] Entitlements, including the research payment arrangement, are checked server-side
- [ ] Corrections publish a new version; nothing edits a published report in place
