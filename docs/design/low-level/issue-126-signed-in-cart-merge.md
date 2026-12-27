# E11-02 The signed-in cart, and the merge of a guest cart on sign-in

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/cart/` and `web/src/components/cart/`.**
Ticket: #126 (E11-02), part of epic #21.
Test plan: [../test/issue-126-signed-in-cart-merge.md](../test/issue-126-signed-in-cart-merge.md)
Builds on: [the guest cart (#125)](issue-125-guest-cart.md) and [signing in with session cookies (#92)](issue-92-sign-in-sessions.md).

## Words used below

- **Guest:** a shopper who has not signed in.
- **Guest cart:** a cart found by the token in the cookie `__Host-pk_cart` (#125).
- **Account's cart:** the one cart of an account, found by the account's id. A guest cart never has an account, and an account's cart never has a token.
- **Merge:** moving the lines of a guest cart into the account's cart, and then deleting the guest cart.
- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB.
- **Line:** one version in a cart, with how many of it.
- **Transaction:** a group of database changes that happen all together or not at all.
- **Row lock:** a hold that a transaction takes on one row, so that a second transaction that wants the same row waits until the first has finished.
- **Server Component:** a part of a page that Next.js builds on the server. It can read the visitor's cookies, but it cannot set one in the visitor's browser.
- **Island:** a small part of a page that runs in the browser.
- **Replay:** the same request, or the same signal, arriving a second time.

## Why

A shopper who signs in expects the same cart on the phone and on the laptop.
A guest who fills a cart and then signs in, often only because checkout asks for it, must not find the cart empty or missing things.
And the merge must happen once: two tabs, a page that loads twice, or a cookie sent again must never count the same things twice.

## What the shopper sees

- **Signed in, the cart is the account's,** on every device where the shopper is signed in.
  Every page and button of #125 works as before: "Add to cart", the page `/cart`, plus, minus and "Remove".
- **On the first page after signing in, the guest cart joins the account's cart.**
  This is so for every way in: email and password, Google, a new account, a new password, and an admin's code.
- **A version that was in both carts gets both quantities added together,** up to 10.
  Its line on `/cart` says so, until the shopper changes that line:
  - "This was also in your cart from before you signed in, so we added the two together."
  - Over 10: "This was also in your cart from before you signed in. Together that made 12, and a cart holds at most 10 of one version."
- **A cart holds at most 50 versions, also after a merge.**
  When the two carts hold more together, the 50 newest stay, and the page says above the lines how many did not fit, until the shopper's next change of the cart:
  "3 older things did not fit, because a cart holds at most 50 different things."
  It takes two carts of over 25 different versions each, so it is very rare.
- **After signing out, that browser shows an empty cart.**
  The account's cart is not copied back to the browser, because the computer may be shared.
- **An admin who has entered the password and not yet the code from the phone is still a guest** for the cart.

## Where the merge happens

**In the cart service, on the first cart request that carries both a session and a guest cookie.**
The website makes that request at once after every sign-in: the island `JoinCarts` in the header asks for the cart on the first page that the browser loads with a session.

Why not on an event of identity, as the docs proposed:

- An event of identity cannot find the guest cart.
  Only the browser knows it, through the cookie, and identity would have to read the cart's own cookie and put its token into the event.
  An event is kept in the database until every listener has handled it, and a token there opens the cart to whoever reads the table.
- The cart may use identity (Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)), and identity may not use the cart.
  So identity cannot call the cart at sign-in either.
- The cart's own request covers every way of signing in alike, also the ones that come later, such as a code by phone, with no change in identity.

What that costs: `GET /api/v1/cart` writes once after a sign-in.
The answer of the API has always been `no-store`, so no proxy keeps a merged answer.

### Why the website asks at once

`/cart` is built on the server, with the visitor's cookies (#125).
When the merge happens there, the API's answer says "forget the guest cookie", but a Server Component cannot pass that on to the browser.
The browser would keep a cookie whose cart is gone.
That does no harm, because a token whose cart is gone counts as no cart (#125), but the cookie should go.

So `JoinCarts` asks for the cart from the browser itself, once on each page that the browser loads while somebody is signed in.
Its answer reaches the browser, so the cookie goes at once, whichever request merged.
`JoinCarts` also makes the merge eager: without it, the guest cart would wait until the shopper next opened the cart, and an account on another device would not see it until then.
If its request fails, nothing is lost: the next page asks again, and every cart request merges too.
The cart drawer (#128) will ask for the cart on every page to show its number, and then takes the place of `JoinCarts`, so the browser asks once and not twice.

## The rules of a merge

1. **Every line of the guest cart arrives,** also one that is not on sale any more or out of stock, because a guest cart keeps such lines too (#125).
2. **A version in both carts gets both quantities added together, at most 10** (`Carts.MOST_OF_ONE`), and the newer of the two times it was added.
   Its line keeps the sum before the limit (`merged_quantity`), so the page can say what happened.
3. **The quantities are not lowered to the stock.**
   A cart holds no stock, a number taken from the stock would be old a minute later, a guest cart may already hold more than is in stock (#125), the notices of #127 say so on the line, and placing an order checks again (#133).
4. **At most 50 versions stay** (`Carts.MOST_LINES`): the 50 newest, in the order that the page shows them, by when each was last added.
   The account's cart notes how many did not fit (`left_out`).
5. **The guest cart is deleted in the same transaction,** with its lines.
6. **The merge does not ask catalog or inventory,** so it is one short transaction in the cart's own schema, with no call to another service inside it (`ServiceCallGuard`).

## Exactly once

- **The guest cart is deleted in the transaction that merges it.** A second request with the same cookie finds no cart and merges nothing.
  So a replay, the same page loaded twice, or the old cookie sent again after the merge, changes nothing.
- **Two tabs, or the server and the browser, at the same moment:** each request holds the account's cart first, and only then the guest cart.
  The second waits for the first at the account's cart, and then finds the guest cart gone.
- **The order of the locks is always the same: the account's cart, then the guest cart.**
  A guest's own request holds only the guest cart, and never waits for an account's cart, so no two requests can wait for each other.
- **The account's cart is made by `INSERT ... ON CONFLICT (user_id) DO NOTHING`, then held with `SELECT ... FOR UPDATE`.**
  Two tabs that make the account's first cart at the same moment then meet at the same row, and neither fails.
- **A request that is refused changes nothing, also no merge.**
  The merge and the change are one transaction. When "Add to cart" is refused, for example with `quantity_limit`, the merge is undone with it, the guest cookie stays, and the next request merges.
- **A guest request that was already on its way when the shopper signed in** may arrive after the merge.
  It finds no guest cart, makes a new one with a new token, and the next signed-in request merges that one too.
  One that arrives at the same moment as the merge meets it at the guest cart's row: it is done before, and its line moves with the others, or it comes after and makes a new guest cart.
  Without that hold, the merge could copy the lines, then delete a cart that had one more line by then, and lose it.

## The cart in the database

One new migration, `V20261222090000__signed_in_carts.sql`.

```sql
-- A cart belongs to an account or to a guest's token, never to both.
ALTER TABLE cart.carts DROP CONSTRAINT carts_have_an_owner;
ALTER TABLE cart.carts ADD CONSTRAINT carts_have_one_owner CHECK (num_nonnulls(user_id, token_hash) = 1);

-- How many versions did not fit at the last merge, until the next change of the cart. Null when none.
ALTER TABLE cart.carts ADD COLUMN left_out smallint
    CONSTRAINT carts_left_out_range CHECK (left_out > 0);

-- How many both carts held of this version together at a merge, until the shopper changes the line.
ALTER TABLE cart.cart_items ADD COLUMN merged_quantity smallint
    CONSTRAINT cart_items_merged_quantity_range CHECK (merged_quantity BETWEEN 2 AND 20);
```

- `user_id` and its unique index came with #125. An account has one cart, found by it.
- **An account's cart is never deleted by age.** `guest_cart_cleanup` deletes only carts without an account (tested since #125), and the reads of an account's cart do not look at `changed_at`.
- **No limit of new carts for each internet connection** for accounts, because an account has one cart.
- A change of a line (add, set how many) takes its `merged_quantity` away. Every change of the cart takes `left_out` away, except the merge's own.

## The addresses

The same four as in #125, with the same refusals and the same answer, and two new fields in it:

```json
{
  "lines": [{ "sku": "0193f...", "quantity": 10, "mergedQuantity": 12, "...": "as in #125" }],
  "units": 10,
  "subtotalPaise": 29999000,
  "leftOut": 0
}
```

- `mergedQuantity`: how many both carts held of this version together when a guest cart joined this one. Null when only one of them held it, and again after the shopper changes this line.
- `leftOut`: how many versions did not fit at the last merge. 0 when none, and again after the next change of the cart.

**Whose cart a request means:**

| Who asks | The request works on |
|---|---|
| Nobody is signed in, or an admin who has not entered the code | The guest cart of the cookie, as in #125 |
| A shopper or an admin who is signed in, without a guest cookie | The account's cart |
| A shopper or an admin who is signed in, with a guest cookie | The account's cart, after merging the guest cart into it |

`SessionFilter` (in `app`) finds out who is signed in for every request, also for these four open addresses.
A controller gets the account with `@AuthenticationPrincipal UserId`, and the cart counts it only with the role `CUSTOMER` or `ADMIN` (`identity.api.Role`), as `GET /api/v1/auth/session` does.
An admin without the code has the role `NEEDS_CODE`.

**The cookie:**

- A successful answer to a signed-in request that came with a guest cookie forgets it: `Set-Cookie: __Host-pk_cart=; Max-Age=0` with the same `Path`, `Secure`, `HttpOnly` and `SameSite` as when it was set.
  Also when its cart was gone already, so a cookie that is worth nothing goes as well.
- A refusal leaves the cookie alone, because a refusal changes nothing, so the guest cart is still there.
- A signed-in request never sets a guest cookie.

**What a signed-in read writes:** nothing, unless the guest cookie of the request finds a cart.
A read without a cart of the account answers an empty cart and makes no cart.
"Add to cart" makes the account's cart when it has none.

## Who may change which cart

- No address names a cart. The server finds it from the session or from the cookie, so a request can only ever reach the cart of whoever sent it.
- A signed-in request never reaches a guest cart other than the one whose cookie it carries, and only to merge it.
- A guest request never reaches an account's cart, also not with the account's id somewhere in the request.

## How it is built

- `Carts` takes an `Owner(account, guest)` in place of a token: the account of a signed-in request, or nothing, and the guest token, or nothing.
  Every method answers with an `Answer`: the cart, the token whose cookie lasts 30 days more, or that the guest cookie is to be forgotten.
- Inside the transaction of each change, `held(owner, …)` finds the cart: the guest's as in #125, or the account's, held, with a guest cart merged into it first.
  A merge is five statements, however many lines both carts hold: find the guest cart, make and hold the account's, hold the guest's, move its lines with `INSERT … SELECT … ON CONFLICT DO UPDATE`, take out what is past 50, and delete the guest cart.
- The read of a cart stays one query in the cart's schema, then one call to catalog.
- Each merge writes one line to the log, `guest_cart_merged`, with the number of lines that arrived and of those that did not fit. The account's id is already on every line of the request (`caller`).

## What the website does

- `JoinCarts` (an island in the header of every page for shoppers): once the header knows that somebody is signed in (`useVisitor`), it sends `GET /api/v1/cart` once, and does nothing with the answer.
  A failure is silent: the next page asks again, and every cart request merges too.
- `CartLines` shows the sentence of each line with `mergedQuantity`, and the sentence of `leftOut` above the lines. Both are worked out from the answer, and say nothing that the answer does not.
- After signing out, `/cart` shows an empty cart, from the API.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A guest with 2 versions signs in to an account that holds one of them | One cart with both versions. The shared one holds both quantities added, and says so. The guest cart and its cookie are gone |
| 7 of a version as a guest, 5 of it in the account | 10, and "Together that made 12" |
| The old guest cookie sent again after the merge | No cart for it. The account's cart is unchanged, and the cookie is forgotten again |
| Two tabs of one browser load a page at the same moment after sign-in | One merge. The second request finds no guest cart |
| `/cart` built on the server merges, then `JoinCarts` asks from the browser | The first merges, the second finds a cookie without a cart and forgets it |
| "Add to cart" right after sign-in, refused with `quantity_limit` | Nothing changes, also no merge. The next request merges |
| An admin with the password, but not yet the code, adds to the cart | A guest cart, as before. After the code, it merges |
| A signed-in shopper signs out | That browser has no guest cookie any more, so `/cart` is empty. The account's cart waits for the next sign-in |
| A guest cart older than 30 days, and then a sign-in | Counts as none, as in #125. The cookie is forgotten, and the job deletes the cart |
| A new account in the browser that holds the guest cart | It merges, as every sign-in does. Confirming the address signs the shopper in (#91) |
| The link to confirm a new account is opened in another browser | That browser is signed in, and the guest cart waits in the first browser until it is signed in too |
| Both carts hold 30 different versions | The 50 newest stay, and the page says that 10 older things did not fit |
| The request of `JoinCarts` fails | Nothing is lost. The next page asks again, and so does every cart request |
| Two browsers, each with its own guest cart, sign in to one account at the same moment | Both merge, one after the other, at the account's cart |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-22), in [decisions.md](../../platform/decisions.md), "The signed-in cart and the merge on sign-in". The owner can change them.

1. **A version in both carts: both quantities are added together, at most 10, and the line says so.** Also possible: keep the larger one. Adding loses nothing that the shopper chose, and the sentence on the line, and checkout, show the number before anybody pays.
2. **A message when the merge changed something: yes, on the line,** and above the lines when versions did not fit, until the shopper changes the line or the cart.
3. **After sign-out, the device shows an empty cart.** The account's cart is not copied into a new guest cart, because the computer may be shared.
4. **A new account merges too,** as every sign-in does.

From building it:

5. **The merge happens in the cart, on its own request, and the website asks at once after sign-in,** not on an event of identity (above, "Where the merge happens").
6. **The quantities are not lowered to the stock at the merge.** The ticket proposed that; rule 3 above says why not.
7. **A cart holds at most 50 versions after a merge too, the 50 newest.** Also possible: keep all of them past 50, which needs a cart of any size in every later step, such as checkout.
8. **An admin without the code is a guest for the cart.**

## What later tickets must do

- **#127 (notices):** the notices of price and stock stand beside the sentences of the merge on a line.
- **#128 (drawer):** the drawer asks for the cart on every page from the browser, for its number, and then `JoinCarts` goes, so the browser asks once.
- **#131 (checkout):** checkout is for signed-in shoppers, and reads the account's cart. A shopper sent to sign in comes back with the guest cart already merged.
- **#133 (placing an order):** `CartApi` reads the account's cart by its account.
- **E16-08 (deleting an account):** BUILT (#167, 2026-12-27). The account's cart goes with it.
