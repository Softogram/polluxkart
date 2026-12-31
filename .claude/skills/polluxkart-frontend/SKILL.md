---
name: polluxkart-frontend
description: Use before writing or reviewing any code in `web/` - a storefront page, a cart, checkout or account screen, an admin screen, an API call, a form, a route's rendering or caching mode, SEO metadata, or a frontend test. Covers the Next.js App Router layout, the one typed API surface, rendering and cache rules per route, URL state, errors read by code, forms, the four list states, SEO, CSP, accessibility, performance budgets and what must pass before a pull request. Pair it with polluxkart-design for anything visual and polluxkart-commerce for anything touching money, stock or orders.
---

# PolluxKart: frontend architecture

Draft written 2026-09-13.
Built so far (2026-12-21): the app in `web/` with one empty page per route group (#69), the API clients in `web/src/lib/api/` (#70), the basic components in `web/src/components/ui/` (#53), the four states in `web/src/components/states/` (#52), the kept catalog answers (#72), the security policy (#73), what search engines see (#74), forms with the two pages for a new account (#91), the first admin pages, for categories (#105), brands (#106), products (#107) and their pictures (#108), the search (#110), the header and footer (#118), the front page (#111), the pages of categories (#112) and brands (#114) with their filters, the page of a product (#113), what search engines and WhatsApp read of it (#116), the comparison (#115), the sitemap (#117), the stock of each version with its receipts, adjustments and history (#119), the page of the versions that run low (#120), whether each version is in stock on the page of a product (#121), and the checkout with every amount from the quote (#131), and the page that opens Razorpay's window for an order (#138). Everything else under `web/` is planned.

The storefront, the customer account area and the admin screens are one Next.js app in `web/`.
Next.js is a React framework that can render pages on the server.
Its App Router is folder-based routing, where each folder under `web/src/app/` becomes a URL.
The backend is Spring Boot in `api/`, in the same repository, so an API change and the screen that uses it ship in one pull request.

Sources of truth this skill summarises: `docs/platform/architecture.md`, `docs/design/high-level/design-system.md` and `docs/services/<service>/README.md`.
If anything here disagrees with them, they win - update this skill, do not guess.

## Glossary

- **Server component:** a React component that runs only on the server and sends HTML, so its code never reaches the browser.
- **Client island:** a small component marked `'use client'` that runs in the browser inside an otherwise server-rendered page.
- **OpenAPI spec:** a machine-readable list of every API endpoint and its request and response shapes, generated from the Spring Boot code.
- **Problem Details (RFC 9457):** the standard JSON error shape our API returns, with our own stable `code` field added.
- **Cache tag:** a label attached to cached data, so one call can throw away everything carrying that label.
- **CSP (Content Security Policy):** a response header telling the browser which scripts may run.
  A nonce is a random value, new on every request, that marks our own inline scripts as allowed.
- **JSON-LD:** structured data in a `<script type="application/ld+json">` tag that tells search engines what a page is about.
- **LCP and CLS:** Largest Contentful Paint (how quickly the main content appears) and Cumulative Layout Shift (how much the page jumps while loading).
- **Stand-in API:** `standInApi()` in `web/src/test/api.ts`, which gives a test the API's answers without an API (#75).

## Stack (decided 2026-09-13)

- Next.js, latest stable at scaffold time, App Router only, with no `pages/` directory.
- TypeScript with `strict: true`, no `any`, and no `@ts-ignore` to make a screen compile.
- pnpm with the lockfile committed, on Node 26. pnpm fetches that Node itself (`devEngines` in `package.json`), so run everything through `pnpm`, never `npm` or a bare `node`.
- TypeScript stays on 6 until `typescript-eslint` supports 7.
- Tailwind CSS v4 with the fixed tokens from polluxkart-design.
- Basic components of our own in `web/src/components/ui/`, on the browser's own elements: `<select>`, `<input type="checkbox">`, `<dialog>` (#53).
  Use shadcn/ui on Radix only where the browser has nothing that fits, such as a menu, and copy in only what a screen uses.
  An unused component is dead code somebody later copies as a pattern.
- Forms use our own `useForm` and the browser's own checks (#91). react-hook-form and zod are not installed. Bring them in only for a form that cannot do without, such as a product with many variants in admin.
- TanStack Query (server data in the browser) and TanStack Table are not installed. Bring them in only for an admin page that cannot do without, such as a large table that changes while somebody looks at it (#105).
- Tests use Vitest, Testing Library and our own stand-in for the API, plus Playwright with axe for end-to-end.

Next.js caching APIs changed between versions 14, 15 and 16.
We do not use its newer way, Cache Components (`cacheComponents`, `'use cache'`): a missing product would answer with status 200, and the website could not be built without the API (#72).
Before relying on a name used below (`revalidateTag`, `proxy.ts`, the image `preload` prop), check it against the installed version's docs in `web/node_modules/next/dist/docs/`, and fix this skill if it moved.

## Layout

```
web/src/
├── app/
│   ├── (shop)/         layout.tsx, which puts ShopFrame around all of these:
│   │   (store)/        /, c/[slug], p/[slug], search, brands/[slug], compare,
│   │                   cart, checkout, orders/[number]/confirmation,
│   │                   orders/[number]/pay
│   │   (auth)/         login, register, verify email, reset password
│   │   (account)/account/
│   │   (legal)/        about, contact, grievance, terms, privacy, returns-refunds, ...
│   ├── admin/
│   ├── internal/revalidate/route.ts
│   └── sitemap.ts, robots.ts, not-found.tsx, error.tsx, global-error.tsx
├── components/         ui/, brand/, states/, store/, admin/
├── lib/
│   ├── api/            schema.d.ts (generated), browser.ts, server.ts, catalog.ts,
│   │                   errors.ts, keys.ts
│   ├── country.ts      countryName, which turns IN into India, only on the server
│   └── format.ts       formatPaise, paiseOf for forms, and paiseToDecimalString, the only money-to-text code
├── styles/globals.css
└── test/               the stand-in for the API, and made-up data for tests
```

The revalidate route lives under `/internal/`, not `/api/`, because Caddy sends every `/api/*` request to Spring Boot.
Caddy refuses `/internal/*` from the internet, and the API calls it over the private Docker network with a shared secret.
Do not name the folder `_internal`, because App Router folders starting with `_` are private and never become routes.

## One API surface: pages and components never call `fetch`

Everything goes through `web/src/lib/api/`.
A page or component that calls `fetch`, or builds an API URL by hand, is a bug. `pnpm lint` refuses it.

- `schema.d.ts` is generated by `openapi-typescript` from `api/openapi/openapi.json` with `make gen-api`, and is never hand-edited. A test fails when it is out of date.
- `browser.ts` is an `openapi-fetch` client for client components.
  It calls same-origin `/api/v1/...`, so the session cookie goes along automatically. It adds the CSRF header on every mutation, gets the token when there is none, and tries once more when the API refuses an old one.
  Every change goes through it.
- `server.ts` starts with `import 'server-only'`.
  It can only read. It forwards the visitor's `Cookie`, address and request id to `API_INTERNAL_URL` (`http://api:8080` inside Docker), and only dynamic routes may use it.
- `catalog.ts` also starts with `import 'server-only'`. It can only read, and it never reads or forwards cookies.
  Its answers are kept and shown to everyone, so each call names what the answer shows: `catalogApi('category:phones').GET(...)`.
  Catalog pages use only this client and `live.ts`, so a personalised answer can never reach another visitor.
- `live.ts` (#121) is for an answer that is the same for everybody but changes too often to be kept, such as whether a version is in stock: `liveApi.GET('/api/v1/availability', ...)`.
  It is asked anew for every page, never sends a cookie, passes on the visitor's address and request id so the API's rate limit counts it, and gives up after 3 seconds.
  A page that uses it must still open when it fails, and say what it could not check.
- `errors.ts` turns every failure into one `ApiError` shape, described below.

`openapi-fetch` returns `{ data, error, response }` instead of throwing.
Wrap every call in `unwrap`, which gives the data or throws `ApiError`, so no screen ever inspects a `Response`.
It passes on errors that are not about the API: Next.js throws its own to steer how a page is built, and catching them breaks the build.

**Types are generated, not written.**
If the spec marks a field optional that is always present, fix the Spring Boot annotation in `api/` and regenerate.
Never widen a type in `web/` to make a screen compile.
The tests fail when the committed spec or `schema.d.ts` is out of date.

**No silent fallback to mock data (decided 2026-09-13).**
The legacy homepage rendered products from `legacy/frontend/src/data/products.js` that did not exist in the database, and customers saw them as real.
If an endpoint fails, the screen shows the error state.
It never shows sample products, placeholder prices or a default rating.
Mock data exists only in test fixtures under `web/src/test/`.

**No invented reviews or ratings.**
A product with zero reviews shows no stars and no rating number.
The legacy site showed a default 4.5, which Indian consumer rules treat as a fake review.

**The UI never computes money.**
Line totals, discounts, delivery, GST and the grand total come from `POST /api/v1/checkout/quote` and are displayed as returned.
The frontend does no arithmetic on any `*Paise` field, and `pnpm lint` refuses `+`, `-`, `*`, `/`, `%` and `++` on any name that ends in `Paise` or `paise` outside `format.ts` (#131). A comparison such as `feePaise === 0` is allowed.
The only code that touches a paise value is `web/src/lib/format.ts`, which turns it into text for display (`formatPaise`) or for JSON-LD (`paiseToDecimalString`), and reads the amount that an admin typed (`paiseOf`).
The discount percentage next to an MRP also comes from the API, and the rules are in polluxkart-commerce.

**The checkout** (`web/src/app/(shop)/(store)/checkout/`, #131) reads the address book on the server, then the cart and the quote from the browser (`askForQuote` in `web/src/lib/checkout.ts`).
Its choices stand in the address of the page (`checkoutWith`, `chosenIn`), and the address form leads back to it with `?for=checkout`.
The quote's `problems` say what stops the order, and `problemNotes` puts each in words with the way to put it right.

## A screen's request count must not grow with the catalog

The number of API calls a page makes must stay the same whether the shop has 3 categories or 300, and 10 products or 10,000.

- The home page reads its sections in a fixed number of calls, never one call per category row.
- A listing returns its facets (filter options with counts) in the same response as the products.
- A product card never fetches its own price, stock or rating. A list asks for the stars of all its products in one call, `ratingsOf` in `web/src/lib/reviews.ts`, and hands them to `ProductGrid` (#396).
- Compare reads up to 4 products in one batch call, and the cart reads all its lines in one call.
- The page of a product asks for the stock of all its versions in one call, up to 100 versions (`stockOf` in `web/src/lib/availability.ts`, #121).
- `sitemap.ts` asks for one part of the products after another, never for all at once (#117).
- The low-stock page asks catalog for the versions on sale and inventory for their numbers, 100 at a time, because neither service may ask the other. It stops after 5,000 versions and says so (#120). It and the low-stock tile of the dashboard at `/admin`, which reads the same way in a `Suspense` part of its own (#163), are the only admin reads whose calls grow with the shop.

The API limits each visitor's address (600 requests a minute), so a page that asks too much can lock its own shopper out.
Calls that the web container makes for itself are not limited, so there a burst hits the database directly.

**Test the request count, not just the rendering.**
Run the page's data loader against `standInApi()` with 2 categories and with 20, and compare `api.calls.length`. `web/src/test/api.test.ts` shows how.

## Rendering and caching per route (#72)

**Every page is built when somebody asks for it. What the API said about the catalog is kept.**
Building a page from kept answers takes milliseconds, a missing product gets a real 404, and one strict security policy covers every page.
Never make a page static or keep a finished one.

| Routes | Data | Reads cookies | Indexed |
| --- | --- | --- | --- |
| `/`, `/c/[slug]`, `/p/[slug]`, `/brands/[slug]` | Kept, via `catalog.ts`. The stock on `/p/[slug]` is asked every time, via `live.ts` (#121) | Never | Yes |
| `/c/[slug]` and `/brands/[slug]` with a filter, an order or a page | Asked every time, via `server.ts`: there is no end to such addresses (#112) | Passed on, changes nothing | Only with `page` alone |
| `/search` | Asked every time, via `server.ts`: what people type has no end, and the API must limit each visitor (#110) | Passed on, changes nothing | `noindex, follow` |
| `/compare` | Asked every time, via `server.ts`: there is no end to such addresses (#115) | Passed on, changes nothing | `noindex` |
| `(legal)` pages | None | Never | Yes |
| `/cart`, `/checkout`, `/orders/.../confirmation`, `/orders/.../pay`, `/account/*`, `(auth)` | Asked every time, via `server.ts` | Yes | `noindex` |
| `/admin/*` | Asked every time, via `server.ts` | Yes | `noindex` plus `X-Robots-Tag` |

- **Catalog pages never read cookies.**
  They are the same for everyone, and wait for nothing that belongs to one visitor.
  The signed-in user's name and the cart count are client islands that call the browser client after load.
- **Tags:** `product:<slug>`, `category:<slug>`, `brand:<slug>`, `products`, `home`, `search`, `seller` and `news-bar`. Name every one that the answer shows.
  `products` stands for all pages of products at once. The API reports it when a brand, a category or a specification gets another name (#113).
  `seller` stands for who sells, in the footer of every page, read with `sellerIfAny()` from `@/lib/seller` (#171).
  `news-bar` stands for the sentence above the header of every page, read with `newsIfAny()` from `@/lib/news-bar` (#438).
  After a change, the API calls `POST /internal/revalidate` with `REVALIDATE_SECRET` and the tags.
  The next visitor waits for a fresh answer, so no page shows an old price once the change is saved.
  Without any news an answer is renewed after five minutes, in case the news got lost.
- **Read once per page.** When `generateMetadata` and the page need the same answer, wrap the loader in React's `cache`.
- **Read filters with `filtersIn`** from `web/src/lib/filters.ts`, for the API call and for the canonical address.
  The same filters in any order share one kept answer, and what adverts add to an address (`utm_source`) is left out.
- **`next build` must pass with no API running.**
  `tests/addresses.test.ts` builds the website with an address where nothing answers.
- **One image for staging and production.**
  Anything that differs between them (Razorpay key id, media host) is read on the server at runtime and passed down as props, never baked in through a `NEXT_PUBLIC_*` variable.
- **Admin** pages ask the API first, and `PageFailed` leads everybody to where they belong. That is only a convenience.
  The real guard is the API, which refuses every `/api/v1/admin/**` call from a customer.
- A `next` redirect parameter after login is accepted only when it is a relative path on our own site, so the login page cannot send people to another website.

## State that someone would want to keep lives in the URL

Category filters, sort order, page number, search query, the products of a comparison and the selected variant live in URL search params, not `useState`.
That makes a filtered listing shareable on WhatsApp, and it survives a reload or the back button.
Use `useState` only for things nobody would bookmark, such as an open drawer or a half-typed pincode.
Update the URL with `router.replace` for filter changes, so each checkbox click does not add a history entry.

## Errors are read by code, never by status number or message text

The API returns Problem Details with a stable `code`, a `requestId` and, for validation failures, an `errors[]` list of field problems.
`ApiError` in `web/src/lib/api/errors.ts` carries `code`, `status`, `requestId` and `fieldErrors`.

- `explain(error)` in `explain.ts` returns a plain sentence.
  Showing a raw code, a status number or the API's `detail` text to a shopper is a bug.
- Branch on `code`, using the names the spec declares.
  For example, `price_changed` asks for a fresh quote and names both totals, `out_of_stock` marks the cart line, and a signed-out code sends the shopper to log in.
- The code `unreachable` means that no answer came, and it gets its own sentence: "We could not reach PolluxKart. Check your connection and try again."
- An unknown code, and `unreadable_answer` (something other than the API answered), gets a generic sentence plus the request id, so support can find the log line.
- A new error code without a sentence in `explain.ts` fails the type check.

**Expected failures are rendered, not thrown.**
In production, Next.js replaces the message of an error thrown in a server component with a generic one plus a `digest`, so the `code` and `requestId` never reach `error.tsx`.
Catch the error in the page of one visitor and return `<PageFailed error={error} page="/account" />`.
It shows the sentence and the request id, sends a signed-out visitor to sign in and back, and passes on what is not an error of the API.
A page that is kept for everyone (a product, a category) lets the error through instead, so that Next.js goes on showing the last good copy.
`error.tsx` and `global-error.tsx` are the last resort for unexpected crashes, and they show the `digest`.
What breaks unexpectedly is reported by itself (#178, `src/instrumentation-client.ts`, `error.tsx` and `src/instrumentation.ts`), so never add a call for it. A new first folder of an address belongs into `PAGES` in `src/lib/api/report-in-browser.ts`, and a test says so.
A missing product (`product_not_found`) calls `notFound()`, which renders `not-found.tsx` with a real 404 status.
**Never put a `loading.tsx` above such a page.** The answer would start with status 200 before anybody knows that the product is missing. Wrap only the slow part in `<Suspense>`, after the product was found.

The address to return to after signing in comes from the link, so anybody can write it. Read it only with `pageAfterSignIn` from `web/src/lib/sign-in.ts`, which refuses other websites.

## Forms

- `useForm(names, send)` from `web/src/components/ui/useForm.ts` checks a form, sends it, and puts every mistake at its field. `RegisterForm.tsx` is the example to follow.
- After somebody signs in or out, go on with `openAnew(page)` from `web/src/lib/open-anew.ts` and never with the router. It loads the page from the beginning, so nothing stays that was made for the visitor before.
- A page whose address carries a secret reads it with `useSecretOfTheLink()`. A form that sends an email ends with `LookIntoYourInbox`.
- Write a date or time with `readableMoment` from `web/src/lib/dates.ts`, on the server, and pass the text to a client component. A browser may write it differently, and React would find two texts for one page.
  The rules stand in the HTML of the fields (`required`, `type="email"`, `minLength`, `pattern`), and the API validates everything again.
- The names of the fields are those of the API, also dotted paths (`address.pincode`). `send` hands the values to `browserApi` as they are, so a renamed API field breaks the build instead of the form.
- Show `mistakes.fields.<name>` at the field and `mistakes.form` in a `FormAlert` above the form. Nothing is dropped.
- An error code that is about one field, such as `password_too_common`, goes into `FIELD_OF` in `explain.ts`.
- A password field is a `PasswordInput`, which can show what was typed. Never ask for a password twice.
- A length that the API also checks has a test that compares the two, as `RegisterForm.test.tsx` does.
- What takes the place of a form after sending starts with a `NewTitle`, which takes the focus, so a screen reader reads it out. Inside a page that keeps its own heading, use `<Empty takesFocus>` or `<NewTitle level={2}>`.
- A button that is pressed and stays on the page, such as "Place order" or the cart's quantity buttons, says that it cannot be pressed with `aria-disabled` and ignores the press, and never uses `disabled`: a disabled button drops the focus, and Tab goes on from the footer. When a button that had the focus is replaced, move the focus to what took its place.
- A secret in a link stands after the `#`, as in `/verify-email#...`, so it never reaches a log or another website.
- Every input sits in a `Field`, which gives it a visible label and connects the hint and the error: `<Field label="Pincode" error={...}>{(field) => <Input {...field} />}</Field>`. Placeholders are not labels.
- The submit button is `<Button type="submit" pending={...}>`. It takes no second press and shows progress.
- `ConfirmDialog` asks before something that cannot be undone or that moves money. Name the order and the amount.
- A file of the API to download is a `DownloadButton` from `web/src/components/ui/`, never a link (#158). It keeps the focus, takes one press at a time, and says in words why there is no file.
- Order placement sends an `Idempotency-Key` created once per attempt and reused on retry, plus `expectedTotalPaise` from the quote on screen.
  After a `price_changed` response, ask for a fresh quote, show it, and make a new key for the next press (the checkout page does, #133).
  Details are in polluxkart-commerce.

**A list of products with filters** is always `ProductList` (`web/src/components/product/`, #112). It brings the filters, what is chosen, the count, the cards and the pages, works without JavaScript, and leads from a page behind the last one to the first.

- A list is known by its `Place` in `web/src/lib/api/product-list.ts`. Read the address with `chosenAt`, ask with `findProducts`, and write every address with `addressOf`.
- A new kind of list is one more `Place`. `listPage` and `metadataOfList` (`listPage.tsx` there) make the whole page of a list that search engines may list. They decide what is kept, and what search engines see. `web/src/app/(shop)/(store)/brands/[slug]/page.tsx` is the example to follow.
- A few products without filters use `ProductGrid` alone. Give it `heading="h3"` below a heading of its own, and `first` when the products are what a page begins with.

**A link to a product** always comes from `pageOfProduct(slug, choices)` in `web/src/lib/product-page.ts` (#113). The choices are those of the filters, such as `colour:Blue`, so a list hands on what somebody looks for.

- `versionFor(product, asked)` says which version an address means. Use it wherever a price of that address is shown, so that all say the same.
- A page that shows a product also lets somebody choose it: `<CompareBox slug name category />` (#115), as `ProductCard` does. It stands beside a link, never inside it. A new kind of page with products joins `WITH_PRODUCTS` in `CompareBar.tsx`, or the bar is not there.
- What is ticked lives in `web/src/lib/chosen-to-compare.ts`, and `/compare` follows its address. Write that address with `comparisonOf`.
- `shownProduct(slug)` reads a product once for a page and its title, and answers "not found" itself.
- A stand-in product for tests is `GALAXY` in `web/src/test/product.ts`. In a browser test, `sell()` takes several `versions` and `pictures`.

**The header and the footer** stand around every page in `(shop)/` (#118), so a page never brings its own. Only `app/not-found.tsx` does, for addresses without a page. A page in `(shop)/` that calls `notFound()` gets `app/(shop)/not-found.tsx`, inside the frame.

- What the header must know about the visitor, the browser asks after the page has arrived, as `useVisitor()` does. Call `askWhoIsHere()` after something that changes who is signed in, when the page stays.
- `categoriesIfAny()` is for a menu, which may be missing. `shownCategories()` is for a page that needs them, and throws. All parts of a page share one answer.
- `SidePanel` is a button with a panel at the side. With `staysOnLaptop` it is a part of the page there, and needs no button. It works without JavaScript, because the buttons say `command` and `commandfor`.
- A link joins the footer together with its page, never before.
- In a browser test, say where a link stands, such as `page.getByRole('main').getByRole('link', ...)`. The header and the footer have links with the same names.

## There are four list states, and shipping only one is the bug

Import them from `web/src/components/states/`, and never hand-roll them.

- **`Loading`** around `Skeleton` boxes with the final layout's dimensions, so nothing jumps.
  Route-level ones live in `loading.tsx`, but not above a page that can be missing (see above).
- **`Empty`:** nothing exists yet, for example a new category with no products.
  The title says exactly what is empty, and `next` leads on.
- **`NoMatches`:** the filters matched nothing.
  It names the filters, each with the address without it, and "Clear filters" leads to the same page without any. Keep the category in that address.
- **`Failed`:** the sentence that says what happened, "Try again", and the request id as "Reference".
  Without `onRetry`, the server builds the page again, so a server component can use it too.

"Nothing exists yet" and "your filters matched nothing" send people to different places, so they are never the same component.

## Admin screens

Built in #105: `web/src/app/admin/categories/` is the example to follow.

- Every page stands in `AdminFrame`, inside the frame of `layout.tsx` with the menu (#424), and a new area joins one group of `GROUPS` in `areas.ts`. A test fails for a page that stands in no area.
- A page in look B starts with `PageTitle` (where you are, the title, one quiet line), and puts its parts in boxes with `rounded-xl`, a border and `bg-card`.
- The page reads with `serverApi`. A small client component changes something with `browserApi`, and then calls `router.refresh()` or goes to another page with `router.push()`. A list whose buttons change it uses `useListChange`.
- `DeleteButton` in `web/src/app/admin/` asks first, deletes what the page is about, and goes back to the list. When the API refuses, it says why (#106).
- **A form sends the `version` that it shows** as `?version=`. After 409 `concurrent_update` it keeps what was typed and says that somebody else was faster.
- Anything with no undo (cancel with refund, stock write-off) uses the shared confirm dialog, never a bare button.

For a page that uses TanStack Query one day:

- Query keys come from the `keys` factory in `web/src/lib/api/keys.ts`, never inline arrays, so related screens invalidate together.
- After a mutation, invalidate every prefix whose data changed.
  Shipping an order changes the order list, the order detail, stock and invoices.
- Paginated lists use `placeholderData: keepPreviousData`, so paging does not flash a skeleton.

## SEO

- Every page exports `metadata` (or `generateMetadata`) with its own `title` and a `description` of 40 to 160 characters. The root layout adds "| PolluxKart", the canonical address without anything that adverts added, and the preview picture.
  Add a new page to the test of titles in `web/tests/addresses.test.ts`. Never an em dash.
- A page waits for its `metadata`, because `htmlLimitedBots` in `web/next.config.ts` matches everybody (#109). So `generateMetadata` asks for nothing that the page does not need as well.
- A page with a picture of its own for link previews says `openGraph: { ...PREVIEW, images }` (`web/src/lib/preview.ts`), because Next.js takes nothing from the layout when the page has an `openGraph`.
  Each picture of a product has a `preview` for this (#116): the whole picture on white, 1200x630, at most 300 KB, because WhatsApp drops larger ones. Never put a price into a preview, because apps keep it for weeks.
- Product pages carry JSON-LD `Product` with `Offer` (price from `rupeesOf`, such as `"2999.00"`, `priceCurrency` `INR`) and `BreadcrumbList`. `dataOf` in `web/src/lib/product-data.ts` makes it (#116).
  `availability` comes from the same answer as the line under the price, and is left out when nobody could say (#121). `aggregateRating` joins with real reviews (#160). Everything in it must stand on the page too, above all the price.
- JSON-LD is always written by `ForSearchEngines`, never by hand. It writes every `<` as `\u003c`, so a product name cannot close the script tag.
- `sitemap.ts` lists every product, category and brand on sale by itself (#117). Any other page for everybody joins `PAGES` there.
- Pages of one visitor, search and compare carry the header `X-Robots-Tag: noindex`, from one list in `web/next.config.ts`.
  They are not forbidden in `robots.ts`: a search engine that may not open a page never reads that header, and can still list its address.
- `robots.ts` lets search engines in only at `SHOP_ADDRESS`. Staging and other copies forbid everything.
- **Never write the shop's name or address.** Take `SHOP_NAME` and `SHOP_ADDRESS` from `@/lib/shop`, in tests too.
  They come from `shop.json`, the owner is choosing new ones, and `make ci` refuses a file that writes them (#352).
- A filtered category page is `noindex`, and its canonical address is the page without filters, so crawlers do not index endless combinations (E09-08).

## Images

- **A picture of a product is always `ProductPicture`** (`web/src/components/product/`, #108). It is an `<img>` and not `next/image`: three sizes are ready in our storage, so the website's server has nothing to compute.
- **A category's picture, icon or parcel is always `CategoryFace`** (`web/src/components/store/`, #437), in a sage box of a fixed size, for a tile or a row of the menu. Both take their files with `filesOf`.
  A list of faces puts one `<FaceDrawings categories place />` at its top, which draws each icon once, and a face points at it. Whatever stands once for every category is in the front page twice, as a tile and as a row of the menu, so keep it small: the speed test measures the front page in a shop of more than a hundred categories.
- **A number with its word is `countOf`** from `web/src/lib/counts.ts`, such as "1 product" and "1,20,000 products".
- Give it a real `sizes`, or the browser loads a file that is too large. It stands in a square, whole and on white.
- The one LCP picture of a page (the largest thing that a shopper sees first, such as the main photo) gets `first`. Nothing else does.
- Alt text comes from the API, where it is required. It is empty only when the text beside the picture says the same.
- A browser shows pictures from our own address and from `MEDIA_ADDRESS` only (`web/src/proxy.ts`).
- Anything else, such as a drawing for the front page, uses `next/image` from our own files, with `width`, `height` and `sizes`.
- `web/src/lib/jpeg.ts` makes a JPEG of any picture that somebody chose. Use it for every upload.

## Content Security Policy (#73)

- **One strict policy for every page,** written in `web/src/proxy.ts`. Every answer gets a new nonce, and Next.js puts it on its own scripts.
  It allows our own files and the pictures of products only: no other website's script, picture, frame or form target.
- It is enforced everywhere, also on staging. There is no report-only switch, because no setting makes a server laxer (#59).
- **Another company's address joins only on the page that needs it.** Razorpay's script, frame and the addresses it talks to come to `/orders/<number>/pay` alone (#138), from `RAZORPAY_CHECKOUT`, and the stand-in's single address on this machine.
- Never write `'unsafe-inline'` or `'unsafe-eval'` for scripts. A script of ours inside a page (JSON-LD needs none) gets the nonce.
- Keep every page built per visit. A page that is kept ready-made has no nonce, and its scripts stop working.
- Look at the browser's console after adding a library. The policy reports there what it stopped.

## Accessibility

- Anything clickable is a real `<button>` or `<a>`, and a clickable `<div>` is a bug.
- Never nest a button inside a link.
  A product card's title is the link to the product page, and the add-to-cart button sits beside it, not inside it.
- Icon-only buttons (cart, wishlist, close, quantity plus and minus) have an `aria-label`.
- Add to cart is always visible, including on touch screens, never hover-only.
  The legacy listing hid it until mouse hover, so phone users could not add from listings.
- Tap targets are at least 44 by 44 CSS pixels.
- Every page has one `<main>` and one `<h1>`. A state that fills the whole page, such as `Failed` in `error.tsx`, gets `isPage`.
- The whole checkout works with a keyboard alone, and a Playwright test proves it.
- axe finds nothing on any page that a browser test opens, and `pnpm lint` refuses a clickable `<div>`, a field without a label and a picture without a text.

## Performance budgets (Lighthouse, mobile)

- Performance at least 90, and SEO 100.
- LCP at most 2.5 s, and CLS at most 0.1.
- Storefront first-load JavaScript at most 180 KB gzip. `pnpm test` measures every page under `src/app/` except admin. React and Next.js alone take about 130 KB.
- A file with `'use client'` brings everything that it imports. So put a small part that every page needs, such as `Failed.tsx`, in its own file.

Keep them by default rather than by tuning later.
That means server components unless interaction needs the browser, fonts through `next/font`, sized skeletons and images, no TanStack Query outside admin, and Checkout.js only on `/orders/<number>/pay`, loaded after the page has started.

## Tests

- **Fixtures are contract-shaped.**
  Type each fixture against `components['schemas'][...]` from `schema.d.ts` with `satisfies`, including fields that can be null.
  A fixture invented to make a screen pass proves only that the screen renders that fixture.
- **Mocks are written from the interface,** not from what one test needs.
- Every storefront and admin list screen has a render test for each list state: loading, empty, no matches and error.
- Every page that lists catalog data has a request-count test.
- A test checks every sentence of `explain`: no code, no number, no technical word.
- Async server components are awkward to render in Vitest, so test their data loaders with `standInApi()` and cover the rendered page in Playwright.
- Playwright runs with `retries: 0` on the compose stack, so a flaky test gets fixed, not retried.

## Checklist before you open a pull request

- [ ] No `fetch` or hand-built API URL outside `web/src/lib/api/`.
- [ ] `schema.d.ts` regenerated with `make gen-api` if the API changed, and committed.
- [ ] No mock data, placeholder product, invented rating or fake review outside `web/src/test/`.
- [ ] No arithmetic on money: every amount comes from the API and goes through `web/src/lib/format.ts`.
- [ ] Catalog pages do not read cookies or use `server.ts`, and personal data never goes through `catalog.ts`.
- [ ] Request count does not grow with the number of categories or products, and a test proves it.
- [ ] Filter, sort, page and variant state is in the URL.
- [ ] Errors branch on `code`, new codes have an `explain` entry, and the error state shows the request id.
- [ ] Every list has loading, empty, no matches and error states.
- [ ] Metadata, JSON-LD and the Open Graph image are checked on new catalog pages.
- [ ] Real buttons and links, labelled icon buttons, 44px tap targets, and a working keyboard path.
- [ ] Visual rules from polluxkart-design are followed, with tokens only and the contrast test passing.
- [ ] `make ci-web` passes locally, then `make ci`, and `make ci-heavy` on GitHub.
- [ ] You say which command you ran, and never claim CI is green if it did not run.
- [ ] Work happened in your own worktree from a fresh `origin/development`, with explicit paths staged, and the pull request targets `development`.
