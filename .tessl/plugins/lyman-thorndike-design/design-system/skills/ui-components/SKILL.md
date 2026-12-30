---
name: ui-components
description: Build Lyman, Thorndike screens with the design-system components (Button, AccountCard, LedgerTable, Wordmark) and the money() formatter. Use when building or changing any page in a Lyman Thorndike web front end, and before writing a new button, account card, transaction table or logo by hand.
---

# UI components

Use the design system's components before writing your own. They live in the design-system repo: `src/bundle.js` (React 18, sets `window.LymanThorndike`), `src/bundle.css`, types in `src/index.d.ts`, and guidelines plus a live preview in `components/<Name>/`.

## Loading

Load in this order: `tokens/tokens.css`, `src/bundle.css`, React 18 and ReactDOM 18, then `src/bundle.js`. Serve `assets/logos/` and set `window.LymanThorndikeAssets` to its URL if it isn't at `/assets/logos`.

```js
var L = window.LymanThorndike, h = React.createElement;
// or: const { Button, AccountCard, LedgerTable, Wordmark, ThemeToggle, money } = window.LymanThorndike;
```

## Button

`variant` is `primary` (claret), `secondary` (outlined) or `quiet` (a verdigris text link). You provide the label and `onClick`; `disabled` dims it and blocks clicks.

- One `primary` per screen, for the action the screen exists to do.
- `secondary` for real alternatives beside it ("Request revision"). `quiet` for Cancel, Back and other low-stakes actions, and for links inside text. Cancel is always `quiet`, never `secondary`.
- Labels are short verbs in sentence case.

```js
h(L.Button, { variant: 'primary', onClick: approve }, 'Approve transfer')
```

## AccountCard

One account's summary. Lay several in a grid `space-6` apart.

| Prop | | What |
| --- | --- | --- |
| `name` | required | The account's name |
| `balance` | required | A number in dollars |
| `type` | optional | Label above the name, e.g. "Trust account" |
| `number` | optional | Only the last four digits show |
| `change` | optional | Signed and coloured for you |
| `changeLabel` | optional | Default "this quarter" |
| `asOf` | optional | A spelled-out date |

```js
h(L.AccountCard, { type: 'Trust account', name: 'Abbott Family Trust',
  number: '0042194417', balance: 4218630.12, change: 12406.55, asOf: '27 October 2026' })
```

## LedgerTable

Transactions with a running balance, closed by the claret double rule.

| Prop | | What |
| --- | --- | --- |
| `rows` | required | `{date, description, amount}`, amount in dollars and negative for debits, dates numeric (10/27/2026) |
| `opening`, `openingDate` | optional | Add an opening-balance row and start the running balance |
| `closingLabel` | optional | Renames the total row (default "Closing balance") |

It scrolls sideways on narrow screens; don't wrap it in another scroller.

```js
h(L.LedgerTable, { opening: 4206223.57, openingDate: '10/01/2026', rows: [
  { date: '10/03/2026', description: 'Dividend, municipal bond fund', amount: 18420.00 },
  { date: '10/09/2026', description: 'Trustee fee, third quarter', amount: -6250.00 }] })
```

## ThemeToggle

The Light / Dark switch, for screens where people may want the dark theme (the trader UI first).

| Prop | | What |
| --- | --- | --- |
| `includeSystem` | optional | Adds a System option that follows the OS |
| `onChange` | optional | Reports the choice, for example to save it to the user's profile |
| `label` | optional | Renames the group for screen readers (default "Colour theme") |

- Place one in the user or settings menu, not on every screen.
- It sets `data-theme` on `<html>` and remembers the choice in `localStorage` (`lt-theme`).
- To avoid a flash of the wrong theme, add the head snippet from `components/ThemeToggle/README.md`, and call `LymanThorndike.initTheme()` once after the bundle loads.
- From code, use `setTheme("paper" | "dark" | "system")`, `getTheme()`, `getResolvedTheme()` and `onThemeChange(fn)`. Don't set `data-theme` yourself.

```js
h(L.ThemeToggle, { includeSystem: true })
```

## Wordmark

The logo. See the `logo-usage` skill.

## money(n, signed)

Formats USD exactly with a true minus sign; `signed` adds "+" to positives. Use it for every money figure you render outside these components.

```js
L.money(4218630.12)        // "$4,218,630.12"
L.money(-5833.45)          // "−$5,833.45"
L.money(12406.55, true)    // "+$12,406.55"
```

## Don't

- Don't restyle components with overrides that add shadows, rounding or new colours.
- Don't build a second button, card or table style. If a component is missing, say so and propose adding it to the design system.
