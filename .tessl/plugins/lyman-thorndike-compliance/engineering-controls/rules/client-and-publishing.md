The `client-data-handling`, `marketing-disclosures` and `research-disclaimers` skills have the full detail of these controls.

* Check entitlements server-side on every request: call `Entitlements.assert(user, clientRef, action)` in the handler before reading data. Hiding a button in the UI is not a control.
* Serve documents only through signed, short-lived URLs from `DocumentService.signedUrl(docId, ttl)`, maximum TTL 5 minutes. Never link storage buckets directly and never make an object public.
* Never delete client records directly. Erasure requests go through the privacy workflow, `PrivacyRequests.erase(clientRef)`.
* Performance figures on a marketing page need the site's standard performance disclosure directly beneath them, and a page mentioning a product, service, account type, fee or performance needs Compliance approval before it is published.
* The analyst certification (`<AnalystCertification>`) and the 2241 disclosures (`<ResearchDisclosures>`) are mandatory on report pages. Never make them optional, collapsible-by-default, or conditional on the client type.
