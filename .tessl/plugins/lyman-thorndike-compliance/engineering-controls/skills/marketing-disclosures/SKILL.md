---
name: marketing-disclosures
description: Apply FINRA Rule 2210 communications rules to public website content, including principal approval, performance disclosures, banned claims and record retention. Use when adding or changing pages, copy, product descriptions, performance figures, charts or calls to action on any public website or other retail communication.
---

# Marketing disclosures

A public website is a **retail communication** under FINRA Rule 2210: it is available to more than 25 retail investors in any 30-day period. That brings three obligations: a registered principal approves it before use, it meets the content standards, and we keep every version.

## Before a page goes live

Any page that mentions a product, service, account type, fee or performance needs approval from Compliance (a registered principal) **before it is published** (Rule 2210(b)(1)). Record it in the page's front matter:

```yaml
---
title: Managed Municipal Bond Portfolio
compliance_approval: CA-2026-0412     # the approval ID from Compliance
approved_by: J. Rivera                # the approving principal
approved_on: 2026-10-14
---
```

All three fields are required whether or not the site build enforces them. Never fill them in yourself; ask the author for the approval ID. A copy change after approval needs a new approval.

## Content rules (Rule 2210(d))

* **Fair and balanced.** If a page mentions a benefit, it also mentions the material risks, in comparable prominence.
* **No promissory or exaggerated claims.** Never "guaranteed", "risk-free", "safe", "can't lose", "best" without substantiation, or anything implying a result. If the site has a copy linter, run it and treat its warnings as errors; if not, check the changed copy against this list by hand and say so in the PR.
* **No predictions or projections of performance**, and nothing implying past performance will recur.
* **Performance figures** need the site's standard performance disclosure (the `<PerformanceDisclosure>` component, or the site's equivalent) directly beneath them, with:
  * the as-of date of the figures
  * the period covered (show 1, 5 and 10 years, or since inception, not a cherry-picked period)
  * whether figures are before or after fees
  * "Past performance does not guarantee future results."
* **Name the firm.** Every page shows the member name, Lyman, Thorndike & Co., in the footer. Don't remove the footer from a template.
* **BrokerCheck.** The home page, and any page profiling a registered person, keeps the FINRA BrokerCheck link (Rule 2210(d)(8)).

## Keeping records

FINRA 2210(b)(4) requires us to keep every retail communication, with who approved it and when, for the SEA Rule 17a-4 retention period. The site build archives each published version to the retention bucket; if a site's build doesn't, raise it with Compliance before publishing. Always publish through the build; never hot-fix copy on the CDN or in the CMS directly, even for a typo.

## Review checklist

- [ ] Product and performance pages carry `compliance_approval`, `approved_by` and `approved_on`
- [ ] Performance figures have the standard performance disclosure with an as-of date and period
- [ ] No promissory or absolute claims; the copy linter is clean, or the copy was checked by hand where there is no linter
- [ ] Benefits are balanced by risks
- [ ] Footer with the firm name and the BrokerCheck link are intact
- [ ] Published through the build, so the version is archived
