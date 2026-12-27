# web: the shop, the account pages and admin

One Next.js app. Next.js is a framework on top of React that builds pages on the server, so shoppers, search engines and link previews get finished pages.
So far it holds the pages for a new account (#91), for signing in and out (#92), for the list of devices (#93) and for a new password (#94, #95), and one empty page for every other group of addresses.

## Run it

You need [pnpm](https://pnpm.io/installation), which installs the libraries.
You do not need Node.js in a certain version: pnpm fetches the right one for this folder only.

```bash
POLLUXKART_WEB_AT=host.docker.internal:3000 make up
cd web
pnpm install
cp .env.example .env
pnpm dev
```

Open http://localhost:8000, and changes show at once.
The first command starts the API and a door in front of both, as [infra/compose](../infra/compose/README.md) explains.
Port 3000 also answers, but there the browser finds no API.

| Command | What it does |
|---|---|
| `pnpm dev` | Runs the website while you work |
| `pnpm test` | Builds the website, starts it and asks for its pages |
| `pnpm browsers` | Fetches the browsers for the next line, once (about 200 MB) |
| `pnpm e2e` | Uses the running shop in real browsers. `POLLUXKART_SHOP` says where it is, if not at https://localhost:8443, and `POLLUXKART_MAIL` where its emails are, if not at http://localhost:8025 |
| `pnpm typecheck` | Checks the types, without building |
| `pnpm lint` | Checks the rules in `eslint.config.mjs`, also that no test is skipped, and the form of the code |
| `pnpm format` | Brings the code into that form (spaces, quotes, line breaks) |
| `make gen-api`, in the folder above | Writes the API's types again, after a change in `api/` |
| `pnpm build`, then `pnpm start` | Builds and runs it the way the server does |

The first install takes a few minutes, because it also downloads Node.js.
Use pnpm here and not npm, which does not fetch the right Node.js.
`make ci-web` in the folder above runs all checks, as `make ci` does before a pull request.

### When a check stops you

- **A browser test:** its last lines name a command that starts with `pnpm exec playwright show-trace`. It opens every step of the test with a picture.
- **"brings at most 180 KB of scripts":** the page named sends too much JavaScript to a shopper's phone. Often a component with `'use client'` imports something large, or could run on the server.
- **`web-vulnerabilities`:** a library has a known security hole. Update it with `pnpm update <name>`.
  If there is no fix yet, and the hole cannot be reached in our website, add its number to `pnpm-workspace.yaml`, with the date and the reason above it:

```yaml
audit:
  ignore:
    # 2026-12-20: only matters for X, which we do not use. Look again with the next version.
    - GHSA-xxxx-xxxx-xxxx
```

Every setting is in `.env.example`. The website does not start when one is missing or wrong, and says which.

## Asking the API

A page never calls `fetch`, and never shows made-up data when a call fails. It uses one of three clients in `src/lib/api/`:

| Client | Where | Knows who is asking |
|---|---|---|
| `catalogApi` | Server, for pages that everyone sees | No, so one visitor's data can never be shown to another |
| `serverApi` | Server, for pages of one visitor, such as the account | Yes, it passes on the visitor's cookies and address |
| `browserApi` | Client components, and everything that changes something | Yes, the browser adds the cookie |

```ts
const health = await unwrap(serverApi.GET('/api/v1/health'))
```

What `catalogApi` reads is kept for all visitors. So each call names what the answer shows, and the API reports a change under the same name:

```ts
const phones = await unwrap(catalogApi('category:phones').GET(...))
```

`unwrap` gives the data, or throws an `ApiError` with a `code`, the `status`, the `requestId` and the `fieldErrors` of a form.
Two codes do not come from the API: `unreachable` (no answer came) and `unreadable_answer` (something else answered, such as a proxy).

The addresses and fields come from the API's own description. After a change in `api/`, run `make gen-api` and commit `schema.d.ts`. A test fails when it is behind.

## When something breaks

An error that nobody caught is told to our own API, which passes it on to Sentry, a company that collects errors (#178). You need to do nothing for it:

- `src/instrumentation-client.ts` hears of errors in the browser, `src/app/error.tsx` of those that took the page away, and `src/instrumentation.ts` of those on the server.
- It tells the kind of the error, the page's first folder, and where in our code it happened. Never the error's message, and never the address.
- **A new first folder of an address** belongs into `PAGES` in `src/lib/api/report-in-browser.ts`. A test fails when it is missing.
- The build writes a source map next to each script, which says which line of our code each place came from. They are public, as our code is.

## Forms

`useForm` in `src/components/ui/` checks a form, sends it and says what is wrong with which field:

```tsx
const { form, mistakes, pending } = useForm(['email', 'password'], async (values) => {
  await unwrap(browserApi.POST('/api/v1/auth/register', { body: values }))
})
```

Write the rules into the HTML of each field, such as `required` or `minLength={8}`, and give the fields the names that the API uses.
`RegisterForm.tsx` is an example with everything in it. A new error code of the API also needs its sentence in `src/lib/api/explain.ts`.

## Where a page belongs

Each folder under `src/app/` is an address. A folder in brackets only groups pages, and is not part of the address.
Every page for shoppers stands in `(shop)/`, which gives it the header and the footer (`ShopFrame`).

| Folder | Addresses | Built so far |
|---|---|---|
| `(shop)/(store)/` | `/`, `/c/<category>`, `/p/<product>`, `/brands/<brand>`, `/search`, `/compare`, `/cart`, `/checkout`, `/orders/<number>/confirmation`, `/orders/<number>/pay` | `/`, `/c/<category>`, `/p/<product>`, `/brands/<brand>`, `/search` |
| `(shop)/(auth)/` | `/login`, `/register` and the pages for email links | `/login`, `/login/code`, `/register`, `/verify-email`, `/forgot-password`, `/reset-password` |
| `(shop)/(account)/` | `/account` and everything below it | `/account`, `/account/addresses`, `/account/security` |
| `(shop)/(legal)/` | `/about`, `/contact`, `/terms`, `/privacy` and the others | `/about` |
| `admin/` | `/admin` and everything below it | `/admin`, `/admin/categories`, `/admin/brands`, `/admin/products` with versions and pictures, and the stock of each version |
| `internal/` | For our own API only, never for browsers | `/internal/revalidate` |

An address without a page answers "not found", so do not add a page before its ticket.
A link to an address that does not exist fails the type check.

How to write pages is in `.claude/skills/polluxkart-frontend/SKILL.md`.
The documentation of the installed Next.js version is in `node_modules/next/dist/docs/`.
