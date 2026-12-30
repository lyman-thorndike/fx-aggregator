# Drawing the ledger double rule by hand

`LedgerTable` draws the double rule under its closing balance. Draw it yourself only for a total or statement end that isn't in a `LedgerTable`.

It is two 1px rules 4px apart: `hairline`, or `claret` for the one emphasised total on a screen. Stack two gradients on the total row, so no extra elements or borders are needed:

```css
background:
  linear-gradient(var(--claret), var(--claret)) 0 0 / 100% 1px no-repeat,
  linear-gradient(var(--claret), var(--claret)) 0 4px / 100% 1px no-repeat;
```

Swap `--claret` for `--hairline` for an ordinary total. Use the custom properties, not hex values, so the rule follows the dark theme.
