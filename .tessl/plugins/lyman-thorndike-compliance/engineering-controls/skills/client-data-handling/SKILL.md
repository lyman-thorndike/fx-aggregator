---
name: client-data-handling
description: Handle client personal and financial data under GLBA (Regulation S-P) and GDPR, including logging, document access, analytics, entitlements and retention. Use when working on statements, documents, user profiles, search, logging, analytics, exports or error reporting in any service that stores or serves client data.
---

# Client data handling

Client data is confidential. For US clients, the Gramm-Leach-Bliley Act and the SEC's Regulation S-P require us to safeguard customer records and information; for EU and UK clients, GDPR requires data minimisation, purpose limitation and security by design (Articles 5, 25 and 32). In code, that comes down to the rules below.

## What counts as client data

Names, addresses, emails, phone numbers, tax IDs, account numbers, balances, holdings, transactions, statement and document contents, document file names, and anything that identifies a client when combined with the rest.

## Rules

1. **Never log client data.** Not in application logs, error messages, exception traces, metrics labels, traces or error-reporting tools. Log the internal `client_ref` (an opaque ID) and the request ID. Use the logging library's `redact()` for any object that might hold client data; don't log whole request or response bodies.
2. **Serve documents only through signed, short-lived URLs** from the document service (`DocumentService.signedUrl(docId, ttl)`, maximum TTL 5 minutes). Never link storage buckets directly, never make an object public, and never put a document's name or contents in a URL.
3. **Check entitlements server-side on every request.** Call `Entitlements.assert(user, clientRef, action)` in the handler before reading data. Hiding a button in the UI is not a control.
4. **Analytics records behaviour, not people.** Page views and feature use only, with the client identifier hashed (`hashClientRef()`). No form contents, balances, search terms or document names in analytics events.
5. **Collect only what the feature needs.** A new field holding client data needs a note in the PR on why it's needed and how long it's kept. Add it to the repo's data inventory, `data-inventory.yaml` at the repo root.
6. **Exports and downloads** go through the export service, which watermarks and logs who exported what. Don't add a CSV endpoint that bypasses it.
7. **Retention and erasure.** Delete or anonymise data when its retention period in `data-inventory.yaml` ends. Erasure requests (GDPR Art. 17) go through the privacy workflow (`PrivacyRequests.erase(clientRef)`), which knows what records we must keep by law. Never delete client records directly.

## If client data may have leaked

Tell the Privacy Office at once, before fixing anything that might destroy evidence. The notification clocks start when we become aware: GDPR gives 72 hours to notify the supervisory authority (Art. 33), and Regulation S-P requires notice to affected customers within 30 days.

## Review checklist

- [ ] No client data in logs, errors, traces, metrics or analytics; `redact()` used where needed
- [ ] Documents served by signed URLs, TTL 5 minutes or less
- [ ] `Entitlements.assert` called server-side before data is read
- [ ] Analytics events carry only a hashed client ref
- [ ] New client data fields are in `data-inventory.yaml` with a purpose and retention
- [ ] Retention jobs delete or anonymise on schedule; erasure goes through `PrivacyRequests.erase`
- [ ] Suspected leaks go to the Privacy Office before any fix
