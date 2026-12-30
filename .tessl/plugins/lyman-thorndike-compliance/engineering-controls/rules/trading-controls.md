The `algo-kill-switch` and `quote-throttling` skills have the full detail of these controls.

* Every order an algo generates, parent or child, goes through the single pre-trade risk check, `RiskGate.check(order)`, before it reaches a venue gateway. There is no other path to a venue.
* New quotes, amends and cancels all go through `QuoteThrottle.submit()`. Don't call the gateway directly.
* Never disable, skip or weaken a check to get a test or a client order through. Fix the test data.
* Don't add any other override path, flag or environment variable. A blocked order that genuinely needs to go out uses the override workflow (RTS 6 Art. 15(6)): one order, temporary, verified by Risk and authorised by a designated individual.
* Any change to order generation, order state, or gateway connectivity must pass the kill-switch scope and timing tests before merge.
