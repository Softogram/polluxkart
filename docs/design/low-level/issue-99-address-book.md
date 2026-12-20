# E07-09 The shopper's name and addresses

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/` and `web/src/app/(account)/account/`. Waiting for review.**
Ticket: #99 (E07-09), part of epic #17.
Test plan: [../test/issue-99-address-book.md](../test/issue-99-address-book.md)

## Words used below

- **GST (Goods and Services Tax):** the Indian tax on a sale. An order that stays in our own state has two halves of it (CGST and SGST), and an order to another state has one whole (IGST).
- **State code:** the number of a state for GST, such as 27 for Maharashtra.
- **Pincode:** the six-digit postal code.
- **Default address:** the one that checkout offers first.

## Why

The first version sent real orders to a made-up "John Doe" in Mumbai. Checkout will take an address from this book and from nowhere else.

## The change

A shopper can say their name, and keep up to 20 addresses. One is always the default, as soon as there is any.

| Field | Rule |
|---|---|
| Full name | Of whoever takes the parcel. 1 to 100 characters |
| Mobile number | An Indian one: ten digits, the first is 6, 7, 8 or 9 |
| Flat, house number, building | 1 to 100 characters |
| Street and area | Optional, up to 100 |
| Landmark | Optional, up to 100 |
| Pincode | Six digits, the first is not 0 |
| Town or city | 1 to 50 characters |
| State | One of the 28 states and 8 union territories |

The API tidies what people type before it checks it: `+91 98765 43210` becomes `9876543210`, `411 045` becomes `411045`, and spaces at the ends go away.

### The addresses of the API

| Address | What it does |
|---|---|
| `GET /api/v1/me` | Also gives the name now |
| `PUT /api/v1/me/name` | Changes or removes the name |
| `GET /api/v1/me/addresses` | All of them, the default one first |
| `POST /api/v1/me/addresses` | Adds one |
| `PUT /api/v1/me/addresses/{id}` | Changes one as a whole |
| `POST /api/v1/me/addresses/{id}/default` | Makes it the default |
| `DELETE /api/v1/me/addresses/{id}` | Deletes it |

Somebody else's address answers 404 `address_not_found`, as one that does not exist does. Each query asks for the user too.

### Why there is always exactly one default

No row says "I am the default". Each row keeps when it was last chosen. The one that was chosen last is the default, and if nobody ever chose, the oldest one is.
So two can never be the default, and none can be missing: not after the default one is deleted, and not when two browsers choose at the same moment.

### For other services

`ShoppersApi` gives a copy of one of the shopper's own addresses, and how to reach the shopper. An order keeps that copy, so a later change never touches an order or an invoice.
`IndianState` is in the shared kernel, because identity, order and invoice need it. It knows the state code.

### On the website

`/account` has a field for the name. `/account/addresses` shows the list, with one page to add an address and one to change it.
The list of devices and the list of addresses share `useListChange`: do the work, say what happened, load the list again.

### A mistake from before that the checks found

Before its first change, the website fetches a token that proves that the change comes from our own page (#64). It read the token from the cookie that came with the answer. Safari shows a script a new cookie a moment too late: in 43 of 400 tries with its engine, by up to 9 milliseconds. The change then went out without the token and was refused. The second try worked, so shoppers noticed nothing as long as the cookie was there by then.
Now the answer itself holds the token, and nobody waits for the cookie.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two browsers add the twentieth address at the same moment | There may be 21. That harms nobody |
| An address was deleted on another device | "This address does not exist any more", and the list is loaded again |
| A state that does not exist | 400 `malformed_body`. The website offers only real ones |
| The state does not fit the pincode | Not noticed yet. E10-04 brings the list of pincodes |
| Invisible signs in a name | Line breaks and control characters become a space. The signs that Indian scripts need to join letters stay |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What a shopper tells us about themselves". The owner can change them.

1. **What may a shopper change?** The name. Their phone number stands with each address, and not a second time in the profile. The email address cannot be changed at launch.
2. **Is a phone number required, and only an Indian one?** Yes to both.
3. **Which extra fields?** A landmark. No second phone number, and no label such as "Home".
4. **Does the pincode fill in city and state?** Not yet. E10-04 brings the list that this needs.
5. **How many addresses?** 20.

## What later tickets must do

- **E10-04 (pincodes):** fill in city and state, and refuse a state that does not fit the pincode, because the tax depends on it.
- **E12-02 (checkout):** choose an address from the book. It can use `AddressForm` for a new one.
- **Order and invoice:** copy the address from `ShoppersApi`.
- **#103 (emails):** greet by name when there is one. Never in the first email, where a stranger may have typed it.
- **E16-07 and E16-08 (data export and deletion):** the name and the addresses belong to both.
- **E20-01 (phone sign-in):** a confirmed phone number of the shopper.
