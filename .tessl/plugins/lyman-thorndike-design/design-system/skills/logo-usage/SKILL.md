---
name: logo-usage
description: "Place the Lyman, Thorndike & Co. logo correctly: choose between the wordmark, stacked, reversed and monogram variants, size them and keep clear space. Use whenever a page, nav bar, email, statement, footer, favicon or app icon needs the firm's logo."
---

# Logo usage

The mark is typographic: "LYMAN, THORNDIKE" in Old Standard TT capitals, tracked 0.14em, in claret with the comma alone in verdigris. The files in `assets/logos/` have the letters converted to outlines, so they look the same everywhere. Always use the files or the `Wordmark` component; never re-type the name in a font.

## Picking a variant

| Variant | File | Use for |
| --- | --- | --- |
| `wordmark` | `wordmark.svg` | Navigation bars; anywhere wide and short |
| `stacked` | `wordmark-stacked.svg` | Mastheads, statements, letterhead (adds "& CO. · EST. 1812") |
| `reversed` | `wordmark-reversed.svg` | Footers and hero bands (paper on a claret band) |
| `monogram` | `monogram.svg`, or `monogram.png` (512px) where SVG isn't accepted | App icons, favicons, avatars, the corner of a statement; anywhere square |

```js
h(LymanThorndike.Wordmark, { variant: 'stacked', height: 56 })
```

`height` sets the size and the width follows; leave it off to take the variant's default.

## Rules

- Keep clear space of at least the cap height on every side.
- The monogram is never smaller than 24px.
- Prefer the SVG. Use `monogram.png` only where SVG isn't accepted (favicons and touch icons, app stores, avatars), and scale it down, never up.
- Never recolour, stretch, outline or re-set the files, or add a crest.
- Large claret fields appear only as the reversed band and the monogram square.
- In the dark theme, use `reversed` or `monogram`. The claret `wordmark` and `stacked` files don't read on the dark page, and you never invert or recolour them to fix that.
