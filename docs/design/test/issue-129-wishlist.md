# Test plan: E11-05 The wishlist

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22). Every row passed.**
Ticket: #129 (E11-05).
Design: [../low-level/issue-129-wishlist.md](../low-level/issue-129-wishlist.md)

## Words used below

- **Wish:** one product in a wishlist.
- **Heart:** the button that saves a product into the wishlist, or takes it out.
- **IDOR (insecure direct object reference):** reading or changing somebody else's data by putting another id into a request.
- **CSRF token:** the value from our own page that every change must repeat, so that another website cannot send it (#64).
- **Read-back:** reading the table after a request, to see that the request really wrote what it says.
- **Stand-in API:** `standInApi()` of the website's tests, which answers like the API without one.
- **Status region:** a part of a page that a screen reader reads out by itself when its text changes.
- **Axe:** a program that looks for mistakes that keep people with a disability out.
- **Planted mistake:** a small wrong change to the code, made on purpose, to see that a test fails for it.

## The addresses: `api/app/src/test/java/com/polluxkart/cart/WishlistTest.java`

Every request goes through every filter of the program, with the session cookie and the CSRF token of the shopper, against PostgreSQL 18.

| Id | Case | Expected |
|---|---|---|
| T1.1 | A shopper saves a phone with two versions | 200, one item with the product's id, address, name, brand, picture, `onSale` true, the lower price of the two, its MRP, 14% off, `severalPrices` true and `onlyVersion` null. The table holds one row of that account and product. `GET /api/v1/wishlist` answers the same |
| T1.2 | The shopper takes it out, and presses again | 200 `{"items":[]}` both times. The table holds no wish, and the row of `wishlists` stays |
| T1.3 | A first look at the wishlist | 200 `{"items":[]}`, `Cache-Control` with `no-store`, and no row in `wishlists`: a read writes nothing |
| T1.4 | The same product saved twice, with another between | Two wishes, the other first, and the first keeps the time when it was first saved |
| T1.5 | The same product saved from two devices of one account at the same moment | Both 200, one wish, and each device sees and changes the same wishlist |
| T1.6 | A product with one version | `onlyVersion` is the id of that version, and `severalPrices` false |
| T1.7 | A saved product is archived | It stays, with its name and `onSale` false, and with no price, no MRP, no discount and no `onlyVersion`. Saving it again is refused with `product_not_on_sale`, and it can still be taken out |
| T1.8 | A draft, an id that catalog does not know, the id of a version in place of a product | 409 `product_not_on_sale` each, and no row anywhere |
| T1.9 | No product, and a product that is not an id | 400 `validation_failed`, and 400 `malformed_body`. A removal of a product that is not an id is 400 |
| T1.10 | A stranger, and an admin who entered only the password, at each of the three addresses | 401 `unauthenticated`, and 403 `totp_required` |
| T1.11 | An admin with the code | 200: an admin is a shopper too |
| T1.12 | A change from another website, without the CSRF token, to save and to take out | 403 `csrf_invalid`, and the table is as before |
| T1.13 | IDOR: shopper B reads, takes out A's product, and names A in the address and in the body | B sees an empty wishlist, A's wish stays, and B's save makes a wish of B's own |
| T1.14 | 99 wishes, then a 100th, a 101st, and the 100th again | 200, 409 `wishlist_full`, 200 with no new wish. 100 rows. After a removal the 101st fits. Another account is not counted |
| T1.15 | 99 wishes, then ten saves of ten products at the same moment, from ten tabs, five rounds | Each round: exactly one 200, nine `wishlist_full`, and 100 rows |
| T1.16 | A read of 1 wish and of 100 | The same number of statements in the schemas `cart`, `catalog` and `media` |
| T1.17 | The rules of the tables | A second wish of the same product fails on `wishlist_items_pk`, a wish without a wishlist on `wishlist_items_wishlist_fk`, an `UPDATE` of a wish as `pk_app` with "permission denied", and deleting a wishlist deletes its wishes |

The reachability check: the only writes are the rows of `wishlists` and `wishlist_items`, and T1.1, T1.2, T1.4 and T1.14 send the real requests that cause them and read the tables back.

## What catalog answers: `api/app/src/test/java/com/polluxkart/catalog/CatalogProductsTest.java`

| Id | Case | Expected |
|---|---|---|
| T2.1 | Six ids asked: a cover, an unknown id, a phone, a draft, the cover again, an archived phone | Four products, each once, in the order asked first, and the unknown one left out |
| T2.2 | The phone has three versions: one at ₹31,999, a cheaper one at ₹27,999 with an MRP of ₹29,999, and a cheaper one still that is switched off | The price ₹27,999, the MRP of that same version, 6% off, `severalPrices` true, `onlyVersion` null, and the first picture |
| T2.3 | The cover with one version | `onlyVersion` is its version, `severalPrices` false |
| T2.4 | The draft and the archived phone | `onSale` false, no price, no MRP, no discount, no `onlyVersion`. The archived one keeps its picture, the draft has none |
| T2.5 | No id at all | An empty answer, with no query |
| T2.6 | 1 product and 100 | One query of `catalog` and one of `media` each |
| T2.7 | 101 ids | Refused, as every question of more than 100 |
| T2.8 | The page of a product, and its card in a list | Both name the product's `id`, so the heart knows what to save |

`ProductListsTest` and `ProductPageTest` list the exact fields of a card and of a page, now with `id`.

## Who may call what, the contract and the copy of the data

- `WhoMayCallWhatTest` calls the three new addresses as every kind of visitor: they are in the list for whoever is signed in.
- `ServiceContractsTest` sends `CatalogApi.products` and `CartDataApi.wishlistOf` through JSON and back, with every field.
- `ApiDescriptionTest`: the committed description holds the three addresses and the field `id`.
- `DataExportTest`: each of two shoppers saves a product, and each copy holds only its own wish, with the product's number, name, brand and when it was saved, and nothing of the other. An account with nothing has an empty `wishlist`, and the part is explained.
- `DataExportsTest`: a wishlist that fails gives no half file, and the request does not count.

## What the browser knows: `web/src/lib/known-wishlist.test.ts`

| Id | Case | Expected |
|---|---|---|
| T3.1 | A read leaves, a save follows, and the read's answer comes back last | The save's answer stays known |
| T3.2 | The page's own wishlist arrives while a read is out | The page's stays, and the read's answer is dropped |
| T3.3 | Two hearts on a page, then a new answer about the visitor, as after the back button | One read for both, and one more for the new answer |
| T3.4 | A stranger | No request of the wishlist at all |
| T3.5 | `isWished` | True for a product in it, false for one not in it, and false while nothing is known |

## The heart: `web/src/components/product/WishlistHeart.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T4.1 | A product not in the wishlist | Named "Add Galaxy A56 to your wishlist", empty, no `aria-pressed`, 44 pixels |
| T4.2 | A product in it | Named "Remove Galaxy A56 from your wishlist", and filled |
| T4.3 | Two hearts | One read |
| T4.4 | A press to save | One `POST` with the product, the heart fills, and only a screen reader hears "Added to your wishlist." |
| T4.5 | A press to take out | One `DELETE` of the product, the heart empties, "Removed from your wishlist." |
| T4.6 | `product_not_on_sale`, `wishlist_full`, `rate_limited` | The sentence of each, visible beside the heart on a card, and the heart stays empty |
| T4.7 | The read failed | The heart is empty and works, and a press shows the truth |
| T4.8 | A stranger presses | The product is kept in the tab for 30 minutes, and the browser goes to `/login?next=` with the page and its query. No request of the wishlist |
| T4.9 | The session ended while the page was open | The save answers `unauthenticated`, and the heart does as T4.8 |
| T4.10 | A kept product, after sign-in | One request, the save of it, "Saved to your wishlist.", the heart filled, and the tab forgets the product |
| T4.11 | A kept product that cannot be saved | The sentence of the refusal, then a read of the wishlist |
| T4.12 | A kept product older than 30 minutes | It is forgotten, and only the read leaves |
| T4.13 | Two quick presses | One request |
| T4.14 | A kept product, and two hearts on the page | Only the heart of that product says "Saved to your wishlist.", and the other stays empty |

`ProductList.test.tsx` checks that a card's heart stands outside the link of the card and after it, so it is above the link's cover.
The test of the page of a product checks that the heart stands beside the name and outside the price block, and the regions of price and stock are found without the heart's.

## The page of the wishlist: `web/src/app/(shop)/(account)/account/wishlist/WishList.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T5.1 | Three wishes | The heading "Your wishlist", each with its brand, its name as a link to its page, "From ₹29,999", the MRP and 14% off, and no MRP where it is the price |
| T5.2 | One version, and several | "Move to cart Clear Case" as a button, and "Choose a version Galaxy A56" as a link to its page |
| T5.3 | A product no longer sold | "No longer sold", no price, nothing to buy, and "Remove" |
| T5.4 | No wish | "Your wishlist is empty", "Press the heart on any product to save it here." and "Go shopping" to `/` |
| T5.5 | "Remove" | One `DELETE`, the wish goes, the page says so, and the keyboard is on the heading |
| T5.6 | "Move to cart" for a cover on offer | One `POST` to the cart with the version and the price shown, not the MRP, then one `DELETE` of the wish, "Clear Case is in your cart now." and a link to the cart |
| T5.7 | The cart refuses with `out_of_stock` or `not_on_sale` | The wish stays with the sentence, and no `DELETE` leaves |
| T5.8 | The cart takes it, and the wish cannot be taken out | The wish says that it is in the cart and still here, with a link to the cart |
| T5.9 | "Remove" is refused | The wish stays with the sentence |

The four states of a list: loading is `loading.tsx`, empty is T5.4, and a failure is `PageFailed`, which sends a signed-out visitor to sign in and back.
A wishlist has no filters, so it has no state of no matches.
`ShopFrame.test.tsx` checks that the footer links to `/account/wishlist` under "Your account".
`tests/addresses.test.ts` builds the website and opens `/account/wishlist` with its title and heading, without a running API.
The page joins the pages that search engines must not list, through `/account`.

## In real browsers: `web/e2e/wishlist.spec.ts`

On a phone and a laptop in Chromium and an iPhone in WebKit, with axe and `look()` on every page on the way.

| Id | Case | Expected |
|---|---|---|
| T6.1 | A stranger presses the heart on the page of a product | The sign-in page, and after signing in the same page, the heart filled, and "Saved to your wishlist." |
| T6.2 | The list of the category | The card's heart is filled too |
| T6.3 | The account links to the wishlist | One wish with its price |
| T6.4 | "Move to cart" | The wishlist is empty, and the cart holds the product |
| T6.5 | A signed-in shopper saves from a card, and takes it out again after the back button | The page of the wishlist shows it, and then is empty |

## What fails, and what the shopper gets

- **The database does not answer:** 500 `internal_error` with the reference, and nothing changed, because catalog is asked before the wishlist changes. Nothing new is tested, as for every address.
- **The read of the hearts fails:** T4.7.
- **The cart refuses a move:** T5.7.

## Planted mistakes

Each was made by hand, and a test failed for it, and then it was undone.
Their scripts are not in the repository.
One more could not be caught, and need not be: a product not on sale with a price on the page of the wishlist. The API never sends a price for such a product (T1.7, T2.4), so the page cannot show one.

| Change | Caught by |
|---|---|
| The limit counts to 101, or there is none | T1.14, T1.15 |
| A wish that is in already counts again | T1.14 |
| No lock of the account's row before counting | T1.15 |
| A read or a removal of every account's wishes | T1.13, and the copy of the data |
| The three addresses open to strangers | T1.10, `WhoMayCallWhatTest` |
| A product not on sale may be saved, or anything at all | T1.7, T1.8 |
| No product is refused as malformed | T1.9 |
| Saving again moves a wish to the top | T1.4, and the database refuses it (T1.17) |
| The oldest first | T1.4 |
| `pk_app` may change a wish | T1.17 |
| Wishes outlive their wishlist | T1.17, and the tests' own cleaning |
| The read asks catalog once for each wish | T1.16 |
| The MRP of the dearest version, or switched-off versions count | T2.2 |
| A draft is on sale | T2.4, T1.8 |
| A product not on sale keeps its price or its one version | T2.4 |
| The same product twice in the answer | T2.1 |
| No limit of 100 for catalog | T2.7 |
| The copy of the data has no wishlist | `DataExportTest` |
| The heart's name stays the same when it fills, or it never fills, or says `aria-pressed` | T4.1, T4.2 |
| A press always adds | T4.5 |
| A second press while waiting | T4.13 |
| A refusal only for a screen reader | T4.6 |
| A stranger's press is sent, the product not kept, or the way back is the front page | T4.8 |
| An ended session is a mistake | T4.9 |
| Every heart says that the kept product was saved | T4.14 |
| A late read wins over a later save | T3.1 |
| Each heart asks, a stranger asks, or the back button asks nothing | T3.3, T3.4, T4.3 |
| The kept product stays, never runs out, is never saved, or is kept for 30 seconds | T4.8, T4.10, T4.12 |
| No read after a kept product that was refused | T4.11 |
| A card or the page of a product without a heart, or the heart under the card's link | `ProductList.test.tsx`, the test of the page |
| "Move to cart" keeps the wish, or takes it out when the cart refuses | T5.6, T5.7 |
| "Move to cart" sends the MRP as the price seen | T5.6 |
| "Move to cart" for a product with several versions | T5.2 |
| The keyboard is lost after a removal | T5.5 |
| The page keeps the server's wishlist after a change | T5.5 |

## Not covered, and why

- **A wishlist shared by link** is not built (see the design).
- **Deleting an account** deletes its wishlist, and #167 tests it ([issue-167-account-deletion.md](issue-167-account-deletion.md)).
- **A product deleted from catalog:** a product that was on sale is never deleted, and only such a product can be saved.
