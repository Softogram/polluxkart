# Test plan: E11-02 The signed-in cart, and the merge of a guest cart on sign-in

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22). Every row passed.**
Ticket: #126 (E11-02).
Design: [../low-level/issue-126-signed-in-cart-merge.md](../low-level/issue-126-signed-in-cart-merge.md)

## Words used below

- **Guest cart:** a cart found by the token in the cookie `__Host-pk_cart`.
- **Account's cart:** the one cart of an account, found by the account's id.
- **Merge:** moving the lines of a guest cart into the account's cart, then deleting the guest cart.
- **Replay:** the same request, or the same cookie, arriving again.
- **IDOR (insecure direct object reference):** reaching somebody else's data by changing an id in a request.
- **Stand-in:** a pretend service in a test, such as the stand-in for Google, which believes whatever somebody says about themselves.
- **Axe:** a program that looks for mistakes that keep people with a disability out.

## The API (`make ci-api`)

`SignedInCartTest` and `CartMergeTest` in `api/app`, and `SignInMergesTheCartTest` beside the tests of identity, through the whole program and a real PostgreSQL.
Every request goes through every filter, as a browser sends it, with `Browser`.
`ServiceBoundariesTest` and `ServiceDependenciesTest` see what the cart uses of identity by themselves.

### The account's cart

| Id | Case | Expected |
|---|---|---|
| T1.1 | A signed-in shopper adds 2 of a version | 200 with the line. One cart in the database, with the account and without a token. No cookie of the cart is set |
| T1.2 | The same account on a second device | The same cart, and an add, a change and a removal there show on the first |
| T1.3 | A signed-in read, the account has no cart and the browser no guest cookie | An empty cart, and nothing written |
| T1.4 | Every refusal of #125, signed in: 11 of one, a 51st version, a version not on sale, out of stock, a line that is not there | The same codes as for a guest |
| T1.5 | A signed-in shopper from an internet connection that has made 100 guest carts this hour | Their add passes: the limit is for new guest carts only |
| T1.6 | Shopper B sets, removes and reads the version that is in A's cart | B's `PATCH` is 404 `not_in_cart`, B reads an empty cart, A's line is unchanged |
| T1.7 | An admin who has entered the password and not the code adds to the cart | A guest cart with a cookie, as for anybody who is not signed in |
| T1.8 | The job `guest_cart_cleanup`, with an account's cart nobody changed for 400 days | It stays (since #125) |

### The merge

| Id | Case | Expected |
|---|---|---|
| T2.1 | A guest with 2 of black and 1 of blue signs in to an account that holds 3 of black, and reads the cart | Black with 5 and `mergedQuantity` 5, blue with 1 and none. One cart left, the account's. The answer forgets the guest cookie with `Max-Age=0` and the same `Path`, `Secure`, `HttpOnly` and `SameSite` |
| T2.2 | 7 as a guest, 5 in the account | 10, and `mergedQuantity` 12 |
| T2.3 | The account has no cart yet | The account's cart holds the guest's lines, with their times, and no `mergedQuantity` |
| T2.4 | The same read again, and the old guest cookie sent again by a copy of the browser | Nothing changes. Each answer forgets the cookie again |
| T2.5 | Two reads with both cookies at the same moment, five rounds | One merge each round: the quantities are those of one merge |
| T2.6 | A read and an add at the same moment, right after sign-in | One merge, and the add counted once |
| T2.7 | Two browsers, each with its own guest cart, sign in to one account that has no cart, at the same moment | Both carts merged, into one account's cart, and neither request fails |
| T2.8 | A guest line of a product that is not sold any more, and one of a version out of stock | Both arrive, as they were |
| T2.9 | 30 versions in the account and 30 others as a guest, at known times, and the first request after sign-in adds one more of the newest | The 50 newest stay, and `leftOut` is 10 in the answer of the add and in the next read |
| T2.10 | After T2.9, a change of a line | `leftOut` is 0 again |
| T2.11 | After a merge, a change of the merged line; and a change of another line | The first takes its `mergedQuantity` away, the second leaves it |
| T2.12 | An add of 3 of a version, right after sign-in, which would make 12 after the merge | 409 `quantity_limit`. Nothing changes, also no merge, and the cookie is not forgotten. The next read merges |
| T2.13 | Right after sign-in, a `PATCH` and a `DELETE` of versions that only the guest cart holds, as from a tab that was open before | The `PATCH` sets the merged line. The `DELETE` takes it out, and it does not come back |
| T2.14 | A guest cart that nobody changed for 30 days and 1 second, then a sign-in | Not merged. The cookie is forgotten |
| T2.15 | A signed-in read with a guest cookie whose cart is gone, and an account without a cart | An empty cart, nothing written, and the cookie forgotten |
| T2.16 | A guest add that arrives after the merge, without the session, as one that was on its way | A new guest cart with a new token, and the next signed-in read merges it |
| T2.17 | An admin who has not entered the code, with a guest cart, then enters it | The guest cart stays a guest cart before the code, and merges after it |
| T2.18 | After a merge, the session ends (sign-out) | The browser reads an empty cart, and the account's cart is still there |
| T2.19 | A merge of 1 line and one of 30 lines | The same number of statements in the cart's schema, and no call to catalog or inventory inside the transaction |
| T2.20 | The database itself: a cart with an account and a token, a cart with neither, `left_out` 0, `merged_quantity` 1 and 21 | Each is refused by its constraint |
| T2.21 | The log of a merge | One line `guest_cart_merged` with the numbers of lines, and no token |
| T2.22 | A guest add that was sent before the sign-in, at the same moment as the first signed-in read, five rounds | Nothing is lost: the line is in the account's cart, or in a new guest cart that the next request merges |
| T2.23 | A guest add that holds the guest cart, with a new line not yet saved, when the merge comes. The test holds the row itself, so the moment is certain | The merge waits, and the new line arrives in the account's cart too |
| T2.24 | The account holds black, then blue, and the guest a newer black | Black comes first, with the guest's newer time |

### Every way of signing in

| Id | Case | Expected |
|---|---|---|
| T3.1 | A guest with a cart signs in with email and password, and reads the cart | Merged, as in T2.1 |
| T3.2 | The same with Google, at the stand-in | Merged |
| T3.3 | A guest with a cart makes a new account and confirms it, in the same browser | Merged |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T4.1 | `JoinCarts` when the header learns that somebody is signed in | One `GET /api/v1/cart`, and nothing on the page |
| T4.2 | `JoinCarts` for a stranger, and before anybody knows | No request |
| T4.3 | `JoinCarts` whose request fails | Nothing on the page, and no error |
| T4.4 | A line with `mergedQuantity` equal to its quantity | "This was also in your cart from before you signed in, so we added the two together." |
| T4.5 | A line with `mergedQuantity` 12 and quantity 10 | "This was also in your cart from before you signed in. Together that made 12, and a cart holds at most 10 of one version." |
| T4.6 | A line without `mergedQuantity` | No sentence |
| T4.7 | `leftOut` 1, 3 and 0 | "1 older thing did not fit…", "3 older things did not fit…", and nothing, not even an empty paragraph |
| T4.8 | A change whose answer has no `mergedQuantity` and `leftOut` 0 | The sentences go, as the answer says |
| T4.9 | The header of every page for shoppers | Holds `JoinCarts` |

## The whole shop (`make ci-e2e`)

`cart-merge.spec.ts`, on an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T5.1 | A shopper's account holds one of a product, put there on another device | The cart of that device shows it |
| T5.2 | A guest adds that product and another one, opens the cart, and signs in from the link in the header with email and password | Back on `/cart`: both products, the shared one with 2 and its sentence |
| T5.3 | After T5.2 | The browser holds no cookie `__Host-pk_cart` any more |
| T5.4 | The other device opens its cart again | The same lines |
| T5.5 | The shopper signs out and opens the cart | "Your cart is empty" |
| T5.6 | A guest with a cart signs in with Google, at the stand-in, as a new account | The cart holds the guest's line, and the cookie is gone |

## Seen failing

56 mistakes were planted one after another, each in a copy of the code, 38 in the API (`m126.py`) and 18 in the website (`w126.py`).
50 of the first 55 were noticed at once.
Five showed a gap, now closed:

- Taking the older time of a line that both carts held went unseen, because no test placed the times so that the order shows. T2.24 does.
- Merging without holding the guest cart went unseen, because the test of an add at the same moment (T2.22) never hit the few milliseconds where it loses a line. T2.23 holds the guest cart from the test itself, so the moment is certain.
- A signed-in removal that did nothing, for a browser without a guest cookie, went unseen. T1.2 now removes on the second device.
- In the website, the page checked again what `mergeNote` and `leftOutNote` decide, so a mistake in either could never show, and a sentence for every line left empty paragraphs that no test saw. The page now relies on the two, and T4.7 looks for empty paragraphs. The 56th mistake, an empty paragraph on every line, is noticed.

## Not covered

- Two tabs at the same moment in a real browser. T2.5 and T2.6 send the requests at the same moment, which a browser cannot be made to do on time.
- A merge past 50 versions in a real browser. The API tests cover it (T2.9).
- Signing in with a new password after a reset, and with an admin's code, in a real browser. Both end in a page that the browser loads, as T5.2 does, and T2.17 covers the code in the API.
