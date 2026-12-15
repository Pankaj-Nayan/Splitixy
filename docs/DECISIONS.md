# Decisions

Choices made during the UI redesign / Trip Planner / Recurring Expenses work where a
requirement conflicted with the existing code, or where the brief left room.

## D1 — Uncommitted work-in-progress committed separately (2026-12-15)

The working tree held an uncommitted partial redesign plus the templates that the committed
budget, insights and payment-history controllers render. With the owner's approval it was
committed as-is (`44d56d6`) before any new work, and `.idea/` was untracked (`71fc907`).

## D2 — Design reference screenshot unavailable

The brief asked for the Cassette Labs Frontdesk screenshot as visual inspiration. The owner
did not have it, so the design system follows the written brief only: warm ivory paper with
a faint 32px CSS grid, charcoal-plum ink, muted plum accent, lavender/blush secondaries,
hairline warm-grey borders, serif display headings, no glow, gradients or glassmorphism.

## D3 — No Bootstrap to override

The templates do not use Bootstrap (verified: no Bootstrap CSS/JS or class usage), so none was
added. All styling is in `tokens.css` → `components.css` → `style.css` → page stylesheet.

## D4 — Fonts loaded from Google Fonts; self-hosted font removed

The brief specifies Google Fonts for Plus Jakarta Sans and Instrument Serif. The previously
self-hosted Plus Jakarta Sans (`static/css/fonts/`) and its `@font-face` rules were removed so
there is one font source. Trade-off: visitors' browsers contact `fonts.googleapis.com` /
`fonts.gstatic.com`. To self-host again, download both families into `static/css/fonts/` and
replace the `<link>` in `fragments/layout.html :: assets` with `@font-face` rules in
`tokens.css`.

## D5 — Existing class names kept as aliases

Templates and JS depend on class names such as `.app-button`, `.pay-button`,
`.reminder-button`, `.status-message`, `.payment-dialog`, `.payment-toast`, `.is-loading`,
`.is-visible`. `components.css` defines the canonical components (`.btn`, `.btn-primary`,
`.alert`, `.modal`, `.toast` …) and styles the old names identically, so no markup or script
contract had to change.

## D6 — Images

Removed as unused copyrighted character art: `celebi.png`, `darkrai.png`, `eevee.png`,
`gardevoir.png`, `greninja.png`, `lucario.png`, `lugia.png`, `mew.png`, `necrozma.png`,
`oshawott.png`, `scizor.png`, `snorlax.png`, `yveltal.png` (none was referenced by any
template or stylesheet). Also removed the unreferenced `energy-cracks.svg`.
`splitixy-mark.svg` had already been replaced by `images/brand/splitixy-*.svg` in `44d56d6`;
those original geometric marks were recoloured to the plum palette.
