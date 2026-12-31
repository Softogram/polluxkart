---
name: polluxkart-design
description: Use before writing or changing any visual markup, Tailwind class, colour, font, spacing, icon, logo use, animation, copy string, or loading, empty or error state in `web/`, on the storefront or in admin. Covers the fixed PolluxKart theme and its exact tokens, how they map into Tailwind v4, dark text on teal and the owner's answers to the four other faint pairs, the shared look of the shop window, the four states, honest numbers, motion and focus rules, electronics storefront patterns, admin table rules and the writing voice. Pair it with polluxkart-frontend for the React and data side.
---

# PolluxKart: design system and UI writing

Draft written 2026-09-13.
Built so far (2026-12-24): the theme in `web/src/styles/globals.css` and the fonts (#49), the power p, the logo the owner chose, and its icons (#354, replacing the drawing of #51), the contrast test (#50), buttons, links, badges and form fields in `web/src/components/ui/` (#53), and the four states in `web/src/components/states/` (#52).

## Rule one: the theme is fixed (decided 2026-09-13)

**The existing PolluxKart colours, fonts and theme must not change.**
The owner ordered this on 2026-09-13.
Every value below is copied from the legacy site: `legacy/frontend/src/index.css`, `legacy/frontend/tailwind.config.js` and `legacy/frontend/src/components/brand/Logo.jsx`.
You may map these values into new files and new names.
You may never change a value, add a brand colour, or swap a font.

Design tools do not override this rule.
The vendored `ui-ux-pro-max` and `web-design-guidelines` skills may guide layout, UX patterns, spacing, component quality and accessibility.
They never choose palette or fonts.
If one suggests a palette or a font pairing, ignore that part.

A colour pair that fails contrast is solved by choosing a different pairing from this same palette, with the owner's approval, never by editing a token.

Sources of truth: `docs/design/high-level/design-system.md` and `web/src/styles/globals.css`.
If this skill disagrees with them, they win - update this skill, do not guess.

## Glossary

- **Token:** a named design value, such as `--primary`, used everywhere instead of a raw colour or size.
- **HSL:** a way to write a colour as hue (0 to 360 degrees round the colour wheel), saturation and lightness.
  The legacy tokens store three numbers like `174 72% 45%`, which are wrapped in `hsl()` when used.
- **Contrast ratio:** how different text is from its background, from 1:1 (invisible) to 21:1 (black on white).
- **WCAG AA:** the accessibility standard we meet.
  Normal text needs 4.5:1, while large text (about 24px, or 19px bold) and non-text parts such as focus rings need 3:1.
- **Four states:** loading, empty, no matches and error, which every list screen needs.

## The tokens (light mode, exact values)

Hex codes are rounded conversions for reading only, and the HSL value is the source.

| Token | HSL | About | Role |
| --- | --- | --- | --- |
| `--primary` | `174 72% 45%` | `#20c5b5` | Brand teal for primary fills and active states |
| `--primary-foreground` | `0 0% 100%` | white | Kept unchanged, and never used on teal: teal fills take `foreground` (#48) |
| `--primary-glow` | `174 72% 55%` | `#3adfce` | Gradient end and glow |
| `--primary-dark` | `174 72% 35%` | `#199a8d` | Darker teal |
| `--accent` | `90 60% 50%` | `#80cc33` | Lime accent, also shadcn hover and menu focus fills |
| `--accent-foreground` | `0 0% 10%` | `#1a1a1a` | Text on lime |
| `--accent-glow` | `90 65% 60%` | `#99db57` | Gradient end and glow |
| `--secondary` | `150 20% 95%` | `#f0f5f2` | Soft sage surface |
| `--secondary-foreground` | `174 40% 25%` | `#265954` | Text on sage |
| `--background` | `0 0% 100%` | white | Page |
| `--foreground` | `200 20% 15%` | `#1f292e` | Body text |
| `--card`, `--popover` | `0 0% 100%` | white | Surfaces |
| `--card-foreground`, `--popover-foreground` | `200 20% 15%` | `#1f292e` | Text on surfaces |
| `--muted` | `150 15% 96%` | `#f3f6f5` | Quiet surface |
| `--muted-foreground` | `200 10% 45%` | `#67777e` | Secondary text |
| `--border` | `174 20% 88%` | `#dae7e5` | Borders |
| `--input` | `174 20% 92%` | `#e7efee` | Input borders |
| `--ring` | `174 72% 45%` | `#20c5b5` | Focus ring |
| `--destructive`, `-foreground` | `0 72% 51%`, `0 0% 100%` | `#dc2828`, white | Danger |
| `--success`, `-foreground` | `142 72% 42%`, `0 0% 100%` | `#1eb857`, white | Success |
| `--warning`, `-foreground` | `38 92% 50%`, `0 0% 10%` | `#f59f0a`, `#1a1a1a` | Warning |
| `--chart-1` to `--chart-5` | `174 72% 45%`, `90 60% 50%`, `200 70% 50%`, `38 92% 50%`, `320 65% 52%` | | Admin charts |

- **Radius:** `--radius: 0.625rem`.
  `rounded-lg` is `var(--radius)`, `rounded-md` is `calc(var(--radius) - 2px)`, `rounded-sm` is minus 4px, `rounded-xl` is plus 4px, and `rounded-2xl` is plus 8px.
- **Shadows** use a teal-tinted ink:
  `sm` is `0 1px 2px 0 hsl(174 30% 20% / 0.05)`;
  `md` is `0 4px 6px -1px hsl(174 30% 20% / 0.08), 0 2px 4px -2px hsl(174 30% 20% / 0.06)`;
  `lg` is `0 10px 15px -3px hsl(174 30% 20% / 0.1), 0 4px 6px -4px hsl(174 30% 20% / 0.1)`;
  `xl` is `0 20px 25px -5px hsl(174 30% 20% / 0.1), 0 8px 10px -6px hsl(174 30% 20% / 0.1)`;
  `glow` is `0 0 20px hsl(174 72% 45% / 0.3)`;
  `accent-glow` is `0 0 20px hsl(90 60% 50% / 0.3)`.
- **Gradients:** `--gradient-primary` runs teal 45% to 55% lightness at 135deg, and `--gradient-accent` runs lime `90 60% 50%` to `90 65% 60%`.
  `--gradient-hero` runs teal at 8% opacity to lime at 5%, `--gradient-card` runs white down to `150 15% 98%`, and `--gradient-subtle` runs `150 20% 98%` down to white.
  The utilities are `gradient-primary`, `gradient-accent`, `gradient-hero`, `gradient-card` and `text-gradient` (teal to lime text).
- **Transitions:** `--transition-fast` 150ms, `--transition-base` 200ms and `--transition-slow` 300ms, all `cubic-bezier(0.4, 0, 0.2, 1)`.
  `--transition-bounce` is 500ms `cubic-bezier(0.68, -0.55, 0.265, 1.55)`, and the `hover-lift` utility rises 4px with `shadow-xl`.
- **Animations:** `fade-in` 0.5s, `slide-up` 0.5s (20px), `slide-down` 0.3s (-10px), `scale-in` 0.3s (from 0.95), `accordion-down` and `accordion-up` 0.2s, and the infinite `shimmer` 2s, `bounce-soft` 2s and `pulse-soft` 2s.
- **Fonts:** Space Grotesk (400, 500, 600, 700) for `h1` to `h6` and the wordmark, as `font-heading`.
  Inter (300 to 700) for everything else, as `font-body` and the default sans.
  Monospace is `source-code-pro, Menlo, Monaco, Consolas, 'Courier New', monospace`.

**Light mode only, as the live site is today.**
The legacy `.dark` token block is copied verbatim so its values are not lost.
No toggle ships, nothing adds the `dark` class, and components never use `dark:` variants.
Set `color-scheme: light` on `html`, or native controls can render dark.

Two legacy blocks are not theme and are not ported.
One is the Google Fonts `@import`, replaced by `next/font` with the same fonts.
The other is the `[data-debug-wrapper]` rules left by the Emergent builder.

## How the tokens map into Tailwind v4

Tailwind v4 reads design values from CSS `@theme` blocks instead of `tailwind.config.js`.
The mapping adds names only, never new values.
It is built (#49, 2026-12-20): read `web/src/styles/globals.css`.

- Keep the HSL values, and do not convert to `oklch` even though current shadcn defaults do, because a conversion is a rounding change.
- `@theme inline` is needed because the colour values point at `:root` variables.
- Shadows live directly in `@theme`, not in `:root`, because `--shadow-sm: var(--shadow-sm)` would point at itself and resolve to nothing.
- Tailwind's own colours, shadows, corners and fonts are removed, so `bg-white`, `shadow-2xl` or a bare `rounded` produce nothing.
- `bg-primary/90` still works, because Tailwind v4 mixes transparency into any colour value.
- Fonts load with `next/font/google` as the CSS variables `--font-space-grotesk` and `--font-inter`.
  They are the same typefaces, served from our own domain, so there is no layout jump and no third-party request.
- Gradients, `text-gradient` and `hover-lift` become `@utility` blocks with the legacy CSS unchanged.

## The one hard rule in components: tokens only

`pnpm lint` refuses everything in this list.

- Never write a hex value, `rgb()`, `hsl()` or an arbitrary Tailwind value such as `text-[13px]`, `bg-[#fff]` or `w-[347px]` in a component.
- Never use a Tailwind default colour (`bg-white`, `text-black`, `bg-gray-100`, `teal-500`).
  Use `bg-background`, `bg-card` and `text-foreground`.
- Spacing and type sizes come from the Tailwind scale (`p-4`, `text-sm`), which is part of the theme.
  Radii and shadows use only the legacy names above.
- If a value you need does not exist, add a named token in `globals.css` and record it in `design-system.md`.
  The legacy dialog overlay was `bg-black/80`, and is now `bg-scrim`.
- **The one exception is the logo artwork** in `Logo.tsx`, which writes the theme's colours as values, because its copies are files that know no style sheet. A test compares each with `globals.css`.

**The `accent` is lime here.**
Ghost and outline buttons turn lime under the mouse pointer, exactly as on the live site today, and so does a focused menu item of shadcn/ui.
Keep that.
Do not quietly repoint those hovers to `secondary` or `muted`, because that would change the theme.

## The logo

It is the power p, which the owner chose on 2026-12-24 (#354): the letter p drawn as a power button, an open ring with a stem down its left side, and a dot in the ring's gap, the star Pollux, switched on.
It is `Logo` in `web/src/components/brand/Logo.tsx`. Never change a path, a colour, a form or a size without the owner.
Its words are the shop's name from `shop.json`, and the second colour begins at the name's last capital letter (#352).
`LogoPicture` is the drawing alone, in one of its forms; the preview picture of a link and the iPhone's icon are painted with it.

- Its forms, all in the theme's colours: `tile` (a `--foreground` tile, the p `--primary`, the dot `--accent`) for the header, footer, admin, browser tab, emails and link preview; `square`, the same without round corners, for iPhones; `onDark` without the tile; `onWhite`, the p `--foreground` and the dot `--primary`; `oneColour`, all `--foreground`, for the invoice and print. Never add a colour or a form with a colour of its own.
- Icon sizes are small 28px, default 36px, large 48px and xlarge 64px.
  The wordmark is Space Grotesk bold, with "Pollux" in `text-foreground` and "Kart" in `text-primary`.
- `showText={false}` shows the icon alone. Screen readers then say the shop's name.
- Inside a link, give the link a name that says where it leads, such as `` aria-label={`${SHOP_NAME} home`} ``.
- The drawing names nothing inside itself (no `id`, no gradient), so any number of copies can stand on one page. Keep it that way.
- Files that cannot draw it hold a copy: `web/src/app/icon.svg`, the email's `api/notification/src/main/resources/pictures/logo.png`, the picture for Razorpay's payment window `web/src/lib/logo-for-razorpay.ts` (#378), `docs/design/brand/` and the maintenance page. `make logo` writes them after a change of the drawing, and `make ci` refuses a copy that differs.
- An email carries the logo inside itself (`cid:logo`), so it still loads nothing.
- A logo is exempt from contrast rules, so the second part of the name in teal is fine inside the logo and nowhere else.

## Contrast is measured, not eyeballed

Measured 2026-09-13 with the WCAG 2 formula on the exact tokens:

| Text on background | Ratio | Normal text (4.5) | Large text or UI (3.0) |
| --- | --- | --- | --- |
| `foreground` on `background` | 14.89 | pass | pass |
| `primary-foreground` (white) on `primary` | 2.15 | **fail** | **fail** |
| `foreground` on `primary` | 6.91 | pass | pass, and what every teal button shows (#48) |
| white on `primary-dark` | 3.49 | fail | pass |
| `primary` text on `background` | 2.15 | **fail** | **fail** |
| `secondary-foreground` on `background` | 7.93 | pass | pass, and what every link shows (#407) |
| `muted-foreground` on `background` | 4.67 | pass | pass |
| `muted-foreground` on `muted` | 4.30 | **fail** | pass |
| `foreground` on `muted` | 13.72 | pass | pass |
| `secondary-foreground` on `secondary` | 7.18 | pass | pass |
| `accent-foreground` on `accent` | 8.83 | pass | pass |
| white on `destructive` | 4.80 | pass | pass |
| white on `success`, or `success` text on `background` | 2.60 | **fail** | **fail** |
| `warning-foreground` on `warning` | 8.18 | pass | pass |
| `ring` (teal) against `background` | 2.15 | not text | **fail** |
| `primary-dark` against `background`, `muted`, `secondary` | 3.49, 3.22, 3.16 | not text | pass, and what the focus ring is (#407) |

### Dark text on teal (owner decision, 2026-12-23)

White text on the teal primary is about 2.2:1 and fails WCAG AA.
The owner chose dark `foreground` text on teal, about 6.9:1, answering #48 (`docs/platform/decisions.md`, "Dark text on the teal buttons").
The teal `Button`, the teal `Badge` and the count of the cart take `text-foreground`, in the shop and in admin.
`--primary-foreground` keeps its value, white, and is never put on teal: the contrast test and the browser tests refuse it.

### The four other faint pairs (owner decision, 2026-12-29, #407)

The owner answered them with the look of the shop, the shop window (`docs/platform/decisions.md`, "The look of the shop: the shop window"):

- **A link in a text:** `secondary-foreground` with a line under it, `foreground` under the mouse. Take `LINK` or `TextLink` from `web/src/components/ui/TextLink.tsx`, never `text-primary`.
- **A second line on a `muted` panel:** `foreground`, never `muted-foreground`.
- **Success:** a word in `foreground` beside a `success` sign, as `Badge` `success` and `Availability` draw it. Never white on green, and never green text.
- **The focus ring:** `primary-dark`, 2 pixels away from what it marks, from `globals.css`. `--ring` keeps its value and is not used.

The teal half of the shop's name in the logo stays teal, because a logo is exempt.

### The contrast test

`web/tests/contrast.test.ts` (#50) lists every text and background pair, and computes its ratio from `globals.css`.
It fails below 4.5, or below 3.0 for large text and outlines.
It also reads the class lists in `web/src`, and fails when a pair is not listed. Add the pair to `PAIRS`.
All five faint pairs of the first version are in `REFUSED`, and the test also refuses teal or green text and a teal ring alone, anywhere in `web/src` but the logo.
There is no list of pairs kept for now any more, and none comes back without an owner decision.
The browser tests also run axe's `color-contrast` rule on real pages, which catches pairs made with opacity, and let only the teal half of the shop's name through.

### The shared look (owner decision, 2026-12-29, #407)

Every page for shoppers is built from these, and `docs/design/low-level/issue-408-category-look.md` says how:

- `PAGE_WIDTH` from `web/src/components/ui/page-width.ts` for the width: 1,280 pixels with 32 at each side, 16 on a phone. Never `max-w-5xl` on a page for shoppers.
- The header of two rows on a laptop, with "All categories" (a `PanelButton` for the menu's `SidePanel`) and the categories by name.
- The sage footer, with who sells first on a white card.
- `NewsBar` above the header (#438): one sentence that an admin wrote, `background` on `foreground`, and no bar without one. Only for real news, never for "Hurry" or a countdown.
- Cards of products with the picture to the edges, the discount as `Badge` `accent` (lime) on its top left corner after the price in the page (`Price` `isOnCard`), and the heart on its top right corner. Their buttons are `size: 'wide'`.
- Tiles of categories in three columns, two on a phone, `rounded-xl`, rising by 4 pixels under the mouse, the name underlined in `primary-dark`.

## There are four states, and shipping only one is the bug

Use the shared components in `web/src/components/states/`:

- **Loading:** a skeleton shaped like the final content, with `aria-busy`, so nothing jumps when data arrives.
- **Empty:** nothing exists yet, so say that and say where to go instead.
- **No matches:** the filters matched nothing, so name the filters and offer "Clear filters".
- **Error:** a plain sentence, a retry action and the request id for support.

An empty state must not overstate its scope.
If only one tab or filter is empty, say which.

## Numbers must not lie

- No invented social proof: no "50K+ happy customers", no "Trusted by thousands", and no rating unless it comes from real data.
- No fake urgency: no countdown timers that reset, no "12 people are viewing this", and no "Only 2 left" unless it is real stock at that moment.
  The page of a product says only "In stock" or "Out of stock", and "We could not check the stock just now" when nobody could say (`Availability`, #121).
- A product with no reviews shows no stars and no rating.
  "No reviews yet" is fine, while five empty stars or "0.0" is not.
- A count that covers only a page or a partial read says so on screen.
- Admin rates with a zero denominator show a sentence, not `0%`.

## Motion and focus

- Honour `prefers-reduced-motion: reduce` globally in `globals.css`.
  This is built: every animation and transition ends at once, and `hover-lift` does not move.
  This is a behaviour rule, not a token change.
- Never remove the focus outline.
  `globals.css` gives every interactive element the same ring, in `primary-dark` with a gap of 2 pixels (#407). Components add nothing, but `-outline-offset-2` inside a list that scrolls, so the list does not cut it off.
- Anything interactive is a real `<button>` or `<a>`, a clickable `<div>` is a bug, and a button is never nested inside a link.
- Do not disable a control that answers a question.
  An out-of-stock variant chip stays selectable and shows "Out of stock", rather than being greyed out with no reason (built in #121, `VersionChoices`).
- Tap targets are at least 44px (`min-h-11 min-w-11`). `Button` and the form fields are.

## Electronics storefront patterns

- **Product card:** image, brand, name (two lines at most), two or three key specs, selling price, MRP struck through, discount percentage, a rating only when real reviews exist, and an always-visible add-to-cart button.
  The card title is the link, and the button sits beside it, not inside it.
- **Price block:** the selling price large, the MRP in `<s>` with a screen-reader label ("MRP ₹34,999"), the discount percentage from the API, and "Inclusive of all taxes".
  The UI never calculates any of these.
- **Variant chips** (storage, colour; built in #113 as `VersionChoices`) are links to the variant's URL.
  They work without JavaScript, can be shared, and update the page's URL.
  A combination that does not exist leads to the nearest one, and the chip says what else changes: "with 256 GB".
- **Specs table:** grouped by the attribute's group (Display, Performance, Battery, Connectivity), built as a real `<table>` with `<th scope="row">`.
  Values carry units, and a missing value says "Not specified" instead of leaving a blank cell. Use `Specifications` (#113).
- **Pictures of a product** are a `Gallery` (#113): side by side on a phone, to be swiped, so the price stays on the first screen. On a laptop the first one is large, and the others are small below it. Each opens as large as the screen.
- **Filters** (built in #112): brand, two typed prices, country of origin and filterable specs, each choice with its count from the API.
  They stand beside the products on a laptop and in a side panel on a phone. Nothing changes before "Show N results" is pressed.
  Applied filters show as removable chips above the products, and all filter state is in the URL.
- **Sort:** newest (the default), price low to high, price high to low, and country of origin, which the law wants (#109). The search adds "best match" (#110).
  There is no "popularity" or "bestseller" label without real data behind it.
- **Compare up to 4** (built in #115): a labelled box on each card, a bar at the bottom that counts, and a clear message when a fifth is added.
  The table marks rows that differ with a ground and the word "Different", and scrolls sideways on a phone while the names of the rows stay.
- **Something that stays at the bottom of the screen** joins the one band at the bottom, `BottomBars` in `web/src/components/store/` (#341), which is `sticky` in the flow of the page, so it never covers the footer or another bar. A page puts its own bar there with a portal into `PAGE_BAR`, as `PriceBar` does. The band measures its height into `--bottom-bars`, the room that the browser keeps clear for the focus. Never make a bar sticky on its own.
- **Delivery estimate by pincode** (built in #122): a labelled 6-digit input (`inputMode="numeric"`, `autoComplete="postal-code"`) under the stock line, and one sentence with the district, the state and the days, such as "Delivery to Lucknow, Uttar Pradesh in 2 to 4 days."
  Days, not dates: a date needs the shop's holidays and a cut-off time for orders, and nobody has given them.
  It is a client island, so the product page never reads a cookie, and the pincode is kept nowhere.
- **Cash on delivery** is offered where admins switch it on, area by area (owner decision, 2026-12-21; built in #327).
  After a check, and only where the pincode's area offers it, a second line says "Cash on Delivery is available." in the same status region as the days (`cashOf` in `web/src/lib/delivery.ts`). Never a sentence such as "available in serviceable areas" before a pincode is entered.
- **Trust row:** GST invoice, brand warranty (the real duration from the product), returns (the real window from store settings) and secure payment.
  Every claim must be true for that product.
- **Seller details and country of origin** appear on the product page, as polluxkart-commerce requires.
- **Mobile product page:** below `lg`, a bar with the price, the MRP and "Add to cart" stands in the band once the price block is out of sight (`PriceBar`, #341). For a version out of stock it says so and has no button.
- **Cart:** quantity steppers with 44px buttons, notices for changed prices and out-of-stock lines, and totals only from the quote.

## Admin screens

- Admin uses the same tokens, the same fonts and light mode only, because admin is not a second theme.
- Tables have compact rows, a sticky header, and money and counts right-aligned with `tabular-nums`.
- Status badges always carry the word, never colour alone.
- Filters and page number live in the URL, as on the storefront.
- Destructive or money-moving actions (cancel with refund, stock write-off) use the danger treatment plus a confirm dialog that names the order and the amount.
- The main admin user is the owner's father, so labels name the task ("Mark as shipped"), not the database field.

## The writing voice

- Plain, short sentences, explaining any technical word the first time a screen uses it.
- Say what happened and what to do next.
  "This pincode is outside our delivery area. Try another address." beats "Invalid pincode".
- Follow Indian conventions: ₹ with lakh grouping (from `Intl`), "pincode", "Cash on Delivery" and "GST invoice".
- No dark patterns in words: no confirm-shaming ("No thanks, I don't like saving money") and no pre-ticked boxes.
- No em dashes, only plain hyphens.

## Checklist before you open a pull request

- [ ] No token value changed, no colour or font added, and no palette suggestion from a design tool applied.
- [ ] No raw colour, `hsl()`, arbitrary Tailwind value or Tailwind default colour in a component.
- [ ] Any new named token (such as a scrim) is recorded in `design-system.md` with its legacy source.
- [ ] Light only, with no `dark:` variants and no theme toggle.
- [ ] Every new text and background pair is in the contrast pairs file, and the contrast test passes.
- [ ] Button, link, badge and focus colours come from the shared components, and no refused pair is used.
- [ ] The logo's drawing is unchanged, names nothing inside itself, and its copies pass `make logo`'s check.
- [ ] Loading, empty, no matches and error states exist for every list.
- [ ] No fake stats, fake urgency, invented ratings or unearned trust claims.
- [ ] Reduced motion honoured, focus ring visible, real buttons and links, and 44px tap targets.
- [ ] Add to cart is visible without hover on every product surface.
- [ ] Copy is plain, specific and free of em dashes.
- [ ] `make ci-web` passes locally, and `make ci-heavy` on GitHub, with axe on every page.
