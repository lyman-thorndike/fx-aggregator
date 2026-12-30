---
name: design-tokens
description: Apply Lyman, Thorndike colour, type, spacing and radius tokens correctly. Use when styling any Lyman Thorndike web front end (trader UI, client portal, research portal, public site), picking a colour, background, border, font or spacing value, or reviewing CSS for brand fit. Not for choosing components (use ui-components), placing the logo (logo-usage) or writing copy (brand-voice).
---

# Design tokens

`tokens/tokens.json` in the design-system repo is the source: every token's value and a usage note. `tokens/tokens.css` publishes the colours, families, spacing and radius as CSS custom properties. Always use the custom properties (`var(--claret)`, `var(--space-6)`); never hard-code a hex value. When you need an exact value, read it from `tokens.json` rather than from memory. If no token fits, use the closest one and say which and why; never invent a value or a token name, since only the tokens in `tokens.json` exist.

```css
/* Yes */ background: var(--card); border: 1px solid var(--hairline); padding: var(--space-6);
/* No  */ background: #fbf9f4;     border: 1px solid #d6d0c3;
```

## Colour

The palette is a counting-house's: oxblood ledger bindings, verdigris copper, Quincy granite, uncoated paper.

| Token | Use it for | Never |
| --- | --- | --- |
| `paper` | The page, always | Replace with pure white |
| `card`, `vellum` | The only other surfaces: cards and statements (`card`); table headers, sidebars, quiet panels (`vellum`) | — |
| `ink`, `ink-muted` | Text; secondary text, captions, timestamps | — |
| `claret` | The brand: wordmark, the primary button (hover `claret-deep`), the ledger double rule under totals. One emphasis per screen | Body text, page backgrounds, negative numbers, more than one claret action per screen |
| `verdigris` | Links, focus rings, positive figures | — |
| `verdigris-light` | Verdigris on claret only | On paper |
| `brick` | Losses and errors, and nothing else, always with a minus sign or icon | Colour alone to signal meaning |
| `granite` | Control borders and input outlines | — |
| `hairline` | Ledger rules and dividers | Control borders (too light) |
| `on-claret` | Text on claret: the primary button's label | Text anywhere else |

## Dark theme

There are two themes: `paper` (the default) and `dark`, an opt-in that is offered first in the trader UI. The token names are the same in both, and only the values change under `[data-theme="dark"]`, so styling with `var(--…)` is all it takes to support both. Never write a separate dark stylesheet or `prefers-color-scheme` rules of your own. Check that a screen reads in both themes. Statements, letters and client records stay on paper. Switching is the `ThemeToggle` component's job (see `ui-components`).

## Type

- `--font-display` (Old Standard TT): only at 22px and up, never bold.
- `--font-sans` (Public Sans): all UI, body and figures.
- The named styles (`display`, `heading`, `subhead`, `body`, `figure`, `label`) are specs under `type` in `tokens.json`, not custom properties: read each one's size, line height and weight there and set them yourself.
- Money uses tabular numerals, right-aligned, in the `figure` style: `font-variant-numeric: tabular-nums; text-align: right;`
- Labels are capitals with 0.08em tracking.

## Shape and space

- **Rules, not shadows.** Separate with `hairline` rules and surface changes. No drop shadows anywhere.
- Corners are square (`--radius-none`) by default; controls take `--radius-sm`; nothing exceeds `--radius-md`.
- Spacing steps: `space-1` 4px, `space-2` 8px, `space-4` 16px, `space-6` 24px, `space-10` 40px. Page sections sit `space-10` apart.
- The signature detail: the ledger double rule, two `hairline` (or `claret` for emphasis) rules 4px apart, marking totals and the end of a statement. `LedgerTable` draws it for you; to draw it elsewhere, see `references/ledger-double-rule.md`.

## Iconography

Few icons, thin and quiet: 1.5px strokes, square caps, in `ink` or `ink-muted`. Prefer a word to an icon. No filled icons and no illustrations of piggy banks, coins, ships or handshakes.

## Reviewing

Check for: hard-coded colours (they break the dark theme too), text on claret that isn't `on-claret`, any shadow, radius over 4px, bold display type, claret used twice on one screen, brick without a sign or icon, money without tabular numerals.
