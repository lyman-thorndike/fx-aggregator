# Lyman Thorndike visual design

The look is a counting-house, staid and conservative but never the first choice: no navy and gold, no Garamond or Caslon, no ship, eagle or crest. The `design-tokens` skill has the full palette, type scale and spacing.

- Use the CSS custom properties from `tokens/tokens.css` (`var(--claret)`). Never hard-code a colour, font or spacing value.
- `paper` is the page. `card` and `vellum` are the only other surfaces.
- There is a `dark` theme under the same token names. Style only with the custom properties, so screens work in both, and switch themes with `ThemeToggle` or `setTheme()`.
- Claret is spent once per screen: the logo, the one primary button, the ledger double rule. Never body text, a page background or a negative number.
- Brick means loss or error and nothing else, always with a minus sign or icon.
- Rules, not shadows: no drop shadows anywhere. Corners are square by default; nothing exceeds `--radius-md` (4px).
- Old Standard TT only at 22px and up, never bold. Public Sans for all UI, body and figures.
- Money uses tabular numerals, right-aligned, in the `figure` style.
- Few icons: 1.5px strokes, square caps, `ink` or `ink-muted`, never filled. Prefer a word to an icon.
