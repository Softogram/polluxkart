# E11-05 The wishlist

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/cart/`, `api/catalog/`, `web/src/components/product/WishlistHeart.tsx`, `web/src/lib/known-wishlist.ts` and `web/src/app/(shop)/(account)/account/wishlist/`.**
Ticket: #129 (E11-05), part of epic #21.
Test plan: [../test/issue-129-wishlist.md](../test/issue-129-wishlist.md)
Builds on: [signing in with session cookies (#92)](issue-92-sign-in-sessions.md), [the signed-in cart (#126)](issue-126-signed-in-cart-merge.md) and [the cart drawer and the count (#128)](issue-128-mini-cart-drawer.md).

## Words used below

- **Wishlist:** the products that a shopper saved for later, to look at again or to buy.
- **Wish:** one product in a wishlist.
- **Product and version:** a product is a phone such as the Galaxy A56. A version (SKU) is one thing that can be bought, such as the black one with 128 GB.
- **Heart:** the button with a heart on it, on the page of a product and on each card in a list. It puts the product into the wishlist, or takes it out.
- **Client island:** a small part of a page that runs in the browser, inside a page that the server built. The rest of the page stays the same for everybody.
- **Kept page:** a page whose answers from the API the website keeps and shows to everybody, such as the page of a product. It never reads a cookie.
- **Session:** what tells the API who is signed in, from a cookie that no script can read (#92).
- **CSRF (cross-site request forgery):** a trick in which another website makes the shopper's browser send a request to our API with the shopper's cookie. Every change needs a token from our own page (#64).
- **IDOR (insecure direct object reference):** reading or changing somebody else's data by putting another id into a request.
- **Return address:** the page that the sign-in page leads back to afterwards, in `?next=`.
- **sessionStorage:** a small store in the browser that belongs to one tab and ends with it.
- **Name of a button:** what a screen reader says for it.
- **Status region:** a part of a page that a screen reader reads out by itself when its text changes (`role="status"`).
- **Row lock:** a hold that a transaction takes on one row, so a second transaction that wants it waits.

## Why

A shopper who is not ready to buy wants to find a product again, on the phone and on the laptop.
The first version kept such a list in the browser of a guest, so it was lost with the browser and did not follow the shopper to another device.
A wishlist says what somebody wants, which is personal data: nobody else may see or change it.

## What was decided before

- Sign-in at launch is email and password plus Google (owner decision, 2026-09-13).
- The store's colours, fonts and theme are fixed (owner decision, 2026-09-13).
- Pages for everybody never read a cookie; what differs for a shopper runs in the browser after the page arrived (#121, #128).
- A shopper never sees how many units are left (delegated choice, 2026-12-21).
- Only the page of a product says "In stock" or "Out of stock", never a card, because a card would need the stock of every product of a list (delegated choice, 2026-12-21).

## Questions on the ticket, and how they were settled

None of the six is very important in the sense of the owner's rule (money, the law, the owner's accounts, something that cannot be undone, or what the shop is).
Each took the recommended option, as a delegated choice of 2026-12-22 in [decisions.md](../../platform/decisions.md), "The wishlist".
The owner can change any of them.

1. **A wishlist needs sign-in.** No wishlist for guests, as the docs proposed.
   A guest wishlist would be lost with the browser, would need a second merge like the cart's (#126), and would keep personal data in a browser that may be shared.
   Also possible: a guest wishlist in the browser, merged at sign-in.
2. **A signed-out shopper who presses the heart is sent to sign in, and comes back to the same page with the product saved.**
   The return address is a page of ours only (`pageAfterSignIn`).
   The product waits in the tab's sessionStorage, for 30 minutes at most, and the tab saves it once the shopper is signed in.
   Also possible: send them to sign in, and let them press the heart again afterwards.
3. **A wish is a whole product, not one version.**
   A shopper who saves a phone has often not chosen the colour yet, and the product's page shows every version.
   Also possible: save one version, which needs a heart for each version and a choice before saving.
4. **A wishlist holds at most 100 products.**
   One question to catalog answers for all of them, as for the cart's 50 lines, and the 101st is refused with `wishlist_full`.
   Also possible: no limit, which makes the page and the copy of a shopper's data grow without end.
5. **Each wish shows today's price, and "No longer sold" for a product that is not on sale any more.**
   It says nothing about stock, as a card in a list says nothing: the stock of every version of 100 products is too much for one page, and the product's page and the cart say it.
   A wish that is no longer sold stays until the shopper removes it, as a line in the cart does.
   Also possible: "Out of stock" on each wish, from a question to inventory for every version.
6. **No sharing at launch.**
   A link to share would show the wishlist to everybody who gets the link, and links travel.
   Also possible: a link to share, after the owner decides what such a link may show.

From building it:

7. **The heart's name says what pressing it will do,** "Add Galaxy A56 to your wishlist" or "Remove Galaxy A56 from your wishlist", and the heart is filled while the product is in the wishlist.
   It has no `aria-pressed`: the ARIA Authoring Practices say that a toggle button whose name changes confuses, because a screen reader would say "Remove from your wishlist, pressed".
   The ticket asked for the name and for the state, and the name carries both.
8. **"Move to cart" puts the product's one version into the cart, and then takes the wish out.**
   For a product with several versions on sale, the wish has "Choose a version", a link to its page, because the wishlist cannot know which one the shopper wants, exactly as a card (#125).
   When the cart refuses, for example because the version is out of stock, the wish stays and says why.
9. **Adding a product that is in the wishlist already changes nothing,** and it keeps its place in the list.
10. **The answer of every request is the whole wishlist,** as the cart's is, so the hearts and the page show each answer without asking again.

## What the shopper sees

- **On the page of a product,** a heart beside the name.
  **On every card in a list,** a heart in the top corner of the picture.
  An empty heart says that the product is not in the wishlist, a filled one that it is.
- **Pressing it while signed in** puts the product into the wishlist, or takes it out.
  A screen reader hears "Added to your wishlist." or "Removed from your wishlist.", and the page shows nothing more, because the heart shows it.
  When it fails, the reason stands beside the heart, also to the eye.
- **Pressing it while signed out** leads to the sign-in page.
  After signing in, the shopper is back on the same page, and the product is in the wishlist: "Saved to your wishlist."
- **Before our script has run,** and without JavaScript, the heart is there and does nothing, as "Add to cart" does.
- **The wishlist** is at `/account/wishlist`, and the account page and the footer's "Your account" link to it.
  Each wish has its picture, its brand, its name as a link to its page, today's price, and buttons:
  "Move to cart" for a product with one version on sale, "Choose a version" for one with several, and "Remove".
  A product that is not on sale any more says "No longer sold", without a price and without a way into the cart.
  The newest wish stands first.
- **An empty wishlist** says so, and how to fill it: "Press the heart on any product to save it here."

## The cost

- **The page of a product and a list cost nothing more on the server.** No cookie is read there, and the answers that the website keeps do not change for anybody.
- **The browser asks for the wishlist once on each page it loads that shows a heart, and only when somebody is signed in.**
  It asks as the cart drawer asks for the count (#128), and the back button asks again for a page from the back-forward cache.
  Every heart of the page reads the same answer.
- **The first-load scripts of a page grow by the heart and its store,** a few kilobytes, measured by `pnpm test` against the budget of 180 KB.
- **A read of the wishlist is one query in the cart's schema and one question to catalog,** however many wishes it holds.

## How it is built

### The database

One new migration in the cart's schema, `V20261222140000__create_wishlists.sql`.

```sql
CREATE TABLE cart.wishlists (
    user_id    uuid        PRIMARY KEY,
    created_at timestamptz NOT NULL
);

CREATE TABLE cart.wishlist_items (
    user_id    uuid        NOT NULL CONSTRAINT wishlist_items_wishlist_fk REFERENCES cart.wishlists (user_id) ON DELETE CASCADE,
    product_id uuid        NOT NULL,
    added_at   timestamptz NOT NULL,
    CONSTRAINT wishlist_items_pk PRIMARY KEY (user_id, product_id)
);
REVOKE UPDATE ON cart.wishlist_items FROM pk_app;
```

- `wishlist_items` is keyed by the account and the product, as `data-model.md` says, so one product stands once in one wishlist, whatever the code does.
- `wishlists` is the one row of an account that every change holds first. A limit of 100 cannot be a rule of a table, and two adds at the same moment would otherwise both count 99 and both add.
- No foreign key to `identity` or `catalog`: they are other services.
- **`pk_app` may not change a wish, only add and delete one.** A wish has nothing that changes.
  The row of `wishlists` keeps the right to change, because PostgreSQL lets only who may change a row hold it with `FOR UPDATE`.
- Nothing in it is ever older than the account: a wishlist goes with its account (#167).

### Catalog: the products of a wishlist

The cart may ask catalog (Rule 7), so a new question joins `CatalogApi`:

```java
/** The most products of one question. */
int MOST_PRODUCTS = 100;

/** What a shopper sees of these products now, each once, in the order asked, with one query and one question to media. */
List<CatalogProduct> products(List<ProductId> products);
```

- `ProductId` is a new record in `catalog.api`. It is not in `shared-kernel`, because only services that may use catalog need it (decisions.md, "The backend modules").
- `CatalogProduct` holds the id, whether it is on sale (published, with at least one version switched on), its address, name and brand, the lowest price of its versions on sale with that version's MRP and discount, whether another version costs more, its one version when exactly one is on sale, and its first picture.
  A product that is not on sale has no price.
- **A product that was ever on sale is never deleted** (`catalog.products`, "From then on an order may name it"), and only such a product can be wished for, so every wish keeps its product.
- The answers of the page of a product and of a card name the product's `id` too, so the heart knows what to send. It is a UUIDv7, which is no secret.

### The addresses

All three belong to the cart service, like `/api/v1/cart`, and only somebody who is fully signed in may call them: a shopper, or an admin who entered the code.
A stranger gets 401 `unauthenticated`, and an admin without the code 403 `totp_required`.
A refusal of the state of the shop, such as `wishlist_full`, is 409, as every `FAILED_PRECONDITION` is.
**No address names a wishlist:** the account comes from the session, never from the address or the body. So a request can only ever reach the wishlist of whoever sent it.

| Request | What it does | Refuses |
|---|---|---|
| `GET /api/v1/wishlist` | The wishlist, newest first. Writes nothing | |
| `POST /api/v1/wishlist/items` with `{"product": "<id>"}` | Puts the product in. Once in, it stays where it is | `validation_failed` without a product, `product_not_on_sale` for one that is not on sale or that catalog does not know, `wishlist_full` for the 101st |
| `DELETE /api/v1/wishlist/items/{product}` | Takes it out. One that is not there is fine, so a second press does no harm | |

Each answers the whole wishlist, `no-store` as every answer of the API:

```json
{
  "items": [
    {
      "product": "0193f...",
      "slug": "samsung-galaxy-a56",
      "name": "Galaxy A56",
      "brand": "Samsung",
      "picture": { "files": [], "alt": "Galaxy A56, the box" },
      "onSale": true,
      "pricePaise": 2999900,
      "mrpPaise": 3499900,
      "discountPercent": 14,
      "severalPrices": true,
      "onlyVersion": null
    }
  ]
}
```

Every change of the CSRF rules holds for them: a `POST` or `DELETE` without the token is 403 `csrf_invalid`.

### In the cart service

- `Wishlists` (in `cart.internal`) does the work. An add asks catalog first, outside any transaction, whether the product is on sale.
  Then, in one transaction, it makes and holds the account's `wishlists` row (`INSERT ... ON CONFLICT DO NOTHING`, then `SELECT ... FOR UPDATE`), counts the wishes, and adds the product with `ON CONFLICT DO NOTHING`.
  So 100 is a limit also for two adds at the same moment.
- A removal holds the same row, so it waits for an add of the same account.
- A read makes no row, and the answer of a change is a read after the transaction, with one question to catalog.
- `CartDataApi.wishlistOf(user)` gives the wishlist with the names of its products to the copy of a shopper's data (#166), which adds a part `wishlist`.

### On the website

- `web/src/lib/known-wishlist.ts` holds what the browser knows of its wishlist, as `known-cart.ts` does for the cart: the answer of the newest request, so a read that left before a press never brings back the old state.
  `askForWishlist`, `addToWishlist` and `removeFromWishlist` pass their answers through it.
- `WishlistHeart` (a client island) reads `useVisitor()` and the known wishlist.
  Once somebody is known to be signed in, the first heart of the page asks for the wishlist once (`wishlistOfThisPage`).
  If the tab holds a product to save after sign-in, that request is the add of it, and its answer is the wishlist too.
- `ProductCard` puts a heart over the corner of its picture, above the link that covers the card, never inside it.
  The page of a product puts one beside its name, outside the price block that `PriceBar` watches.
- `/account/wishlist` is built for every visit with `serverApi`, as `/cart` is, and uses `PageFailed`, which sends a signed-out visitor to sign in and back.
  Its list is a client island that starts from the server's answer and then follows the known wishlist, so a removal shows at once.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The heart is pressed twice quickly | The button is off from the press until the answer, so one press is one request |
| A wish is added on the laptop | The phone shows it on its next page, because each page asks once |
| The same product is added twice, also from two devices at once | One wish, and it keeps its first place |
| Two adds at once with 99 wishes | One is added and one refused with `wishlist_full` |
| The product stopped being sold after it was saved | The wish stays, says "No longer sold", and has no price and no way into the cart |
| The product is not on sale when the heart is pressed | `product_not_on_sale`, and the reason beside the heart |
| The session ends while the page is open | The answer is `unauthenticated`, and the heart sends the shopper to sign in and back |
| Signed out, the heart is pressed, and the shopper never signs in | The tab forgets the product after 30 minutes, or when it closes |
| Signed out, the heart is pressed, and the shopper makes a new account and confirms it in another tab | That tab has no product waiting, so it is not saved, and the shopper presses the heart again |
| The wishlist cannot be read on a page with hearts | Every heart stays empty and works: a press adds or removes, and its answer shows the truth |
| `/account/wishlist` cannot be read | `PageFailed` with the sentence and the reference |
| The database does not answer | 500 `internal_error` with the reference, like every address, and nothing changed: catalog is asked before the wishlist changes |
| "Move to cart" for a version that is out of stock | The cart refuses with `out_of_stock`, and the wish stays and says so |
| "Move to cart" succeeds and the removal fails | The product is in the cart and still in the wishlist, and the wish says that it could not be removed |
| Another shopper sends a request with somebody's product id | It changes their own wishlist only. No address can name another's |
| An admin who has not entered the code | 403 `totp_required`, as everywhere |

## Not covered, on purpose

- Price-drop and back-in-stock alerts (E20-06).
- A guest wishlist, and sharing (questions 1 and 6).
- A count of wishes in the header. The account page leads there.

## What later tickets must do

- **E16-08 (deleting an account):** BUILT (#167, 2026-12-27). It deletes `cart.wishlists` of the account, and the wishes go with it.
- **E20-06 (alerts):** an alert may read the wishlist through `CartDataApi` or a new method of its own on cart's interface.
- **#131 (checkout) and later:** nothing; the wishlist never takes part in an order.
