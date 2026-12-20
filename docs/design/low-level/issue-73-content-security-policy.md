# E04-05 What a browser may do on our pages

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/`. Waiting for review.**
Ticket: #73 (E04-05), part of epic #14.
Test plan: [../test/issue-73-content-security-policy.md](../test/issue-73-content-security-policy.md)

## Words used below

- **Content Security Policy:** a list that the server sends with a page. The browser then loads and runs only what is on it.
- **Nonce:** a random number, new for every answer. Only scripts that carry it may run.
- **Header:** a line of information that comes with an answer, and that people do not see.

## What was already decided

- The website builds its pages on the server (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- No setting makes a server laxer (delegated choice, 2026-12-19, "Settings that stop the program when they are wrong").
- Every page is built per visit, from kept answers (delegated choice, 2026-12-20, "How quickly shoppers see a change").

## The change

Suppose that somebody manages to get a script into a product text. Without a policy, it would run for every shopper, and could act in their name.
With it, the browser refuses: the script does not carry the number.

```
default-src 'self'; script-src 'self' 'nonce-<new every time>'; style-src-attr 'unsafe-inline';
object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'
```

`src/proxy.ts` makes the number, and sends the policy with every page. Next.js finds the number there and puts it on its own scripts.
[security.md](../../platform/security.md) explains each rule.

`next.config.ts` adds three more headers, with the same values as the API: no guessing of file types, no page addresses for other websites, and HTTPS only for 30 days.
The header that names Next.js is gone.

### One exception for looks

Next.js writes a small style on each picture, so a style on a single element is allowed. Whole style sheets inside a page are not.

### While developing

`pnpm dev` allows two more things, so that its window with errors works. A built website never does.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A visitor sends a policy of their own with the request | It is replaced by ours |
| A page breaks | The error page has the policy too, and its button works |
| A new library wants to load something from elsewhere | The browser stops it, and says so in its console |

## What later tickets must do

- **E13-01:** add Razorpay's addresses, on `/checkout` only.
- **E09-04 (#108):** add the address of product pictures, if they do not come through `/_next/image`. Uploads in admin go straight to the storage, so `/admin` needs its address.
- **E07:** Google sign-in starts with a link and not with a form. Pages with a secret in their address send `Referrer-Policy: no-referrer`.
- **E05-06:** the browser tests fail when the policy stops anything.

## Questions on the ticket, and how they were settled

The first three are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What a browser may do on our pages". The owner can change them.

1. **A weaker policy for catalog pages, or no kept pages?** Neither: the strict policy everywhere, and the API's answers are kept.
2. **Analytics at launch?** None.
3. **Collect reports?** No.
4. **`media.polluxkart.com` for pictures?** Not needed yet. It stays a proposal until the ticket that stores pictures (E09-04).
