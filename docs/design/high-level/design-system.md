# Design system

Parent: [high-level/](README.md) | Index: [docs/](../../README.md)

**Status: the fixed theme is an owner decision (2026-09-13). The teal buttons have dark text (owner decision, 2026-12-23, #48), and the owner answered the other four faint pairs with the look of the shop, the shop window (owner decision, 2026-12-29, #407). The patterns and rules below are PROPOSED and confirmed in their tickets.**

## The rule that overrides everything else on this page

**The store's colours, fonts and theme stay exactly as they are (owner decision, 2026-09-13).**
Only the logo changes before launch (owner decision, 2026-12-23): the owner chose the power p on 2026-12-24 (#354), drawn in colours of the theme only.
The first plan proposed three new visual directions; the owner rejected that.
The rebuild improves layout, usability, accessibility and speed, never the brand's look.
Design tools and skills may shape layout, components, spacing rhythm and accessibility; if one suggests a palette or font, ignore it.

## Where the theme comes from

The source of truth is the first version's theme, carried over value for value:
- `legacy/frontend/src/index.css` (the colour tokens, shadows, gradients, transitions)
- `legacy/frontend/tailwind.config.js` (fonts, radius, token names)
- `legacy/frontend/src/components/brand/Logo.jsx` (the sizes of the logo and the words beside it; its drawing is replaced by the power p of #354)

When `legacy/` is deleted at launch, these values will already live in `web/src/styles/globals.css`, which becomes the source of truth.

## Colour tokens (HSL values, unchanged)

| Token | Value | Used for |
|---|---|---|
| `primary` | `174 72% 45%` | Teal brand colour: primary buttons, links, highlights |
| `primary-foreground` | `0 0% 100%` | Kept unchanged, and no longer used on teal: the teal buttons take `foreground` (see the contrast pairs below) |
| `primary-glow` | `174 72% 55%` | Gradient end, hover glow |
| `primary-dark` | `174 72% 35%` | Darker teal |
| `accent` | `90 60% 50%` | Lime accent |
| `accent-foreground` | `0 0% 10%` | Text on accent |
| `accent-glow` | `90 65% 60%` | Accent gradient end |
| `secondary` | `150 20% 95%` | Soft sage surfaces |
| `secondary-foreground` | `174 40% 25%` | Text on secondary |
| `background` | `0 0% 100%` | Page background |
| `foreground` | `200 20% 15%` | Body text |
| `card` / `popover` | `0 0% 100%` | Surfaces |
| `card-foreground` / `popover-foreground` | `200 20% 15%` | Text on surfaces |
| `muted` | `150 15% 96%` | Muted surfaces |
| `muted-foreground` | `200 10% 45%` | Secondary text |
| `border` | `174 20% 88%` | Borders |
| `input` | `174 20% 92%` | Input borders |
| `ring` | `174 72% 45%` | Focus ring |
| `destructive` | `0 72% 51%` | Errors, destructive actions |
| `destructive-foreground` | `0 0% 100%` | Text on destructive |
| `success` | `142 72% 42%` | Success states |
| `success-foreground` | `0 0% 100%` | Text on success |
| `warning` | `38 92% 50%` | Warnings |
| `warning-foreground` | `0 0% 10%` | Text on warning |
| `chart-1` to `chart-5` | `174 72% 45%`, `90 60% 50%`, `200 70% 50%`, `38 92% 50%`, `320 65% 52%` | Admin charts |

## Other tokens (unchanged)

| Token | Value |
|---|---|
| Radius | `0.625rem` (with `sm`, `md`, `xl`, `2xl` derived as in the original) |
| Heading font | Space Grotesk |
| Body font | Inter |
| Shadows | `shadow-sm` to `shadow-xl`, `shadow-glow`, `shadow-accent-glow` as defined in the original |
| Gradients | `gradient-primary`, `gradient-accent`, `gradient-hero`, `gradient-card`, `gradient-subtle` as defined in the original |
| Transitions | fast 150 ms, base 200 ms, slow 300 ms, bounce 500 ms, with the original easing curves |
| Dialog background | `scrim`, black at 80% (written as `bg-black/80` in the original) |
| Mode | **Light only**, as the live store is today. Dark tokens exist in the original but no toggle ships. |

## How the tokens move into Tailwind v4

Built in `web/src/styles/globals.css` (#49).
It declares the same values as CSS variables and gives them names for Tailwind with `@theme`, so class names like `bg-primary` and `text-muted-foreground` keep working.
A test compares every value with the first version's files.

Components never use raw colours or sizes, only tokens.
Fonts are self-hosted through Next.js font loading instead of a render-blocking stylesheet import, which changes how they load, not how they look.
The logo is the power p (#354): the letter p drawn as a power button, with the star Pollux as a dot in the ring's gap.
It is drawn once, in `web/src/components/brand/Logo.tsx`, in five forms of the theme's own colours: on a tile of `--foreground` with the p in `--primary` and the dot in `--accent`; the same as a square for iPhones; on a dark band; on white, with the p in `--foreground` and the dot in `--primary`; and in `--foreground` alone, for the invoice and print.
It names nothing inside itself, so two logos on one page cannot take each other's colours, as the first version's gradients could.
`make logo` writes its copies (the browser tab, the picture inside emails, the picture in Razorpay's payment window, `docs/design/brand/`), and `make ci` refuses one that differs: [../low-level/issue-354-logo.md](../low-level/issue-354-logo.md).

## The contrast pairs (asked 2026-09-13 in #48, all answered by 2026-12-29)

Contrast ratio measures how easily text stands out from its background.
The accessibility minimum (WCAG AA) is 4.5 to 1 for normal text and 3 to 1 for large text and focus outlines.
Every token pair in the theme was measured on 2026-09-13, and these pairs, which the first version used, fall short:

| Pair | Ratio | Where it appears | Answer |
|---|---|---|---|
| White (`primary-foreground`) on teal (`primary`) | about 2.2 to 1 | Primary buttons | **Dark `foreground` text on teal, 6.91 to 1** (owner decision, 2026-12-23). Also on the teal badge and the count of the cart |
| Teal (`primary`) text on white | about 2.2 to 1 | Links | **`secondary-foreground` with a line under it, 7.93 to 1** (owner decision, 2026-12-29). The "Kart" of the wordmark stays teal, because a logo is exempt |
| `muted-foreground` on `muted` | about 4.3 to 1 | A second line on a soft grey panel | **`foreground`, 13.72 to 1** (owner decision, 2026-12-29) |
| White on `success`, or `success` text on white | about 2.6 to 1 | Success badges and messages | **A word in `foreground` beside a `success` sign, 14.89 to 1 for the word** (owner decision, 2026-12-29) |
| Teal focus ring (`ring`) on white | about 2.2 to 1 | Keyboard focus outline | **`primary-dark` with a gap of 2 pixels: 3.49 to 1 on white, 3.22 on `muted`, 3.16 on sage** (owner decision, 2026-12-29) |

Every answer swaps the pairing within the existing palette, so no colour of the theme changes.
The answers are in [decisions.md](../../platform/decisions.md), "Dark text on the teal buttons" and "The look of the shop: the shop window".
A test measures every text and background pair that the site uses, and refuses all five faint pairs in the code: as a pair in one class list, and as teal or green text or a teal ring alone.
axe refuses them on real pages, and lets through only the teal half of the shop's name in the logo.

## The shared look (owner decision, 2026-12-29, #407)

The owner picked option B, the shop window, and every page for shoppers is built from its shared pieces: [../low-level/issue-408-category-look.md](../low-level/issue-408-category-look.md).

- **Width:** `PAGE_WIDTH`, 1,280 pixels with 32 at each side on a laptop and 16 on a phone.
- **Links in a text:** `LINK` or `TextLink`, deep teal with a line.
- **News bar (#438):** above the header, dark with white text and a megaphone, only while an admin has written a sentence of real news. It scrolls away with the page and never moves.
- **Header:** two rows on a laptop, the logo with the search and what is the visitor's, then "All categories" and the categories by name. One row and the search on a phone.
- **Footer:** sage, with who sells first on a white card.
- **Cards of products:** the picture to the card's edges, the discount in lime on its top left corner and the heart on its top right one.
- **Tiles of categories:** three in a row and two on a phone, `rounded-xl`, rising by 4 pixels under the mouse. Their pictures, icons and numbers come with #436 and #437.

## The four states every list and page shows

| State | What the shopper sees |
|---|---|
| Loading | A skeleton shaped like the content, never a lone spinner |
| Nothing yet | A friendly empty state with one next step, such as "Browse phones" |
| No matches | What was searched or filtered, and a way to clear filters |
| Error | A plain message, a retry, and the request id for support |

## Storefront patterns for an electronics store

- Grouped specifications table (display, performance, camera, battery) driven by each category's specification fields.
- Filters by brand, price range and filterable specifications; a panel at the side on phones; all filter state in the URL.
- Compare up to four products from one category, with differences highlighted (built in #115).
- Variant chips (storage, colour) that update the URL and the images.
- MRP struck through beside the selling price, with the discount percentage.
- Delivery estimate for a pincode, and a cash on delivery badge when available.
- A trust row: GST invoice, brand warranty, return window, secure payment.
- Add to cart always visible on touch screens, never only on hover.
- Ratings shown only when real verified reviews exist.

## Honesty and accessibility rules

- No invented numbers, counters, urgency or reviews. See [../../product/compliance.md](../../product/compliance.md).
- Real `<button>` and `<a>` elements; no buttons nested inside links; labels on every icon-only button.
- Tap targets at least 44 by 44 pixels.
- Visible focus rings in `primary-dark`, 2 pixels away from what they mark (owner decision, 2026-12-29).
- Motion reduced when the device asks for reduced motion.
- Every product image has meaningful alternative text.

## See also (do not follow recursively)

- [../../platform/testing.md](../../platform/testing.md) - accessibility and performance checks
