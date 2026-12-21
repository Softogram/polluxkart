# E14-03 Couriers and their tracking links

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/shipping/` (the couriers, the tracking page, the link and the manual provider) and `web/` (`/admin/couriers`).**
Ticket: #148 (E14-03), part of epic #24.
Test plan: [../test/issue-148-couriers-and-tracking-links.md](../test/issue-148-couriers-and-tracking-links.md)
It is the first code of the shipping service.

## Words used below

- **Courier:** a company that carries parcels, such as Delhivery or Blue Dart.
- **Tracking number:** the number that a courier gives a parcel, so that anybody can follow where it is. Couriers in India also call it the AWB, the air waybill.
- **Tracking page:** the page on a courier's website that shows where one parcel is. Its address holds the tracking number, such as `https://courier.example/track/1234567890`.
- **Template:** the address of a tracking page with `{number}` where the tracking number goes, such as `https://courier.example/track/{number}`. The shop keeps one for each courier.
- **Tracking link:** the address that a shopper follows, made from the template and the tracking number of their parcel.
- **Host:** the part of a web address that names the website, such as `courier.example`. A browser goes to the host, so the host decides whose page a shopper sees.
- **Percent-encoding:** the way a web address writes a sign that would otherwise mean something to the browser. A `/` becomes `%2F`, a space `%20`.
- **Shipping provider:** whoever books the parcels and knows where shoppers can follow them. At launch that is the shop itself ("manual"). Shiprocket, a company that books many couriers through one account, may follow later.
- **Hidden:** a courier that is no longer offered for new parcels. It stays in the list, and the links of parcels that it carried keep working.
- **Version:** a number that grows with every change, so that two admins cannot overwrite each other without noticing.
- **Migration:** a file of SQL that changes the tables of the database once, when a new version of the shop starts.

## Why

The owner decided on 2026-09-13 that shipping is manual at launch ([decisions.md](../../platform/decisions.md), "Shipping: manual at launch").
The shop books a courier itself, and an admin records the courier and the tracking number when an order leaves (#149).
The shopper then gets a link to the courier's tracking page in the "your order has shipped" email and on the order page.

That link sends a shopper off our website.
A typing mistake in an address, or a tracking number with a `/` or a `#` in it, could send them to the wrong page, or to somebody else's website.
So an admin never writes a link by hand.
They write the courier's template once, the shop checks it, and every link is made from it by the same code.

## The change in one paragraph

Admins keep the list of couriers on `/admin/couriers`.
Each courier has a name and, if the courier has one, a tracking page with `{number}` where the tracking number goes.
The shop refuses a template that does not begin with `https://`, holds `{number}` other than once, puts it inside the name of the website, or is no web address at all.
A courier is never deleted: an admin hides it, and can offer it again.
A box "Try a tracking number" shows the link that a shopper would get, so an admin can check a courier before its first parcel.
Every change is in the history of changes.

## The table

### `shipping.couriers`

| Column | What it holds |
|---|---|
| `id` | A `uuid`, made by the database |
| `name` | 1 to 60 letters, such as "Delhivery", shown to shoppers. Unique without regard to case |
| `tracking_page` | The template, or empty when the courier has no tracking page |
| `status` | `OFFERED`, or `HIDDEN` for a courier that is not offered for new parcels |
| `version` | Grows with every change of the name or the tracking page |

The data model named the column `tracking_url_template`.
It is `tracking_page` here, the word that admins read on the screen.

### What the database refuses itself

Our own code checks all of it first, so an admin reads what is wrong.
The database refuses the same, whatever the code does:

- a name that is empty or longer than 60 letters, and a name that another courier has in any letters;
- a tracking page longer than 500 signs, with a space or any sign outside plain printable ASCII (the 94 signs from `!` to `~`);
- a tracking page that does not begin with `https://`, that has `{number}` other than once or another curly bracket, that has no `/`, `?` or `#` between the website and `{number}`, or that has an `@` in the name of the website;
- a status that is not `OFFERED` or `HIDDEN`.

The shop's database login, `pk_app`, may read, add and change couriers, and **may not delete one**.
So a courier that a parcel names is always there, even after a mistake in our code.

## The tracking page

`TrackingPage.of(text)` reads what an admin typed, in this order, and stops at the first rule that it breaks:

1. Spaces at the ends are taken away. What is empty then means "no tracking page".
2. It begins with `https://`, in small letters. Otherwise `tracking_page_not_https`.
3. It holds `{number}` exactly once, and no other `{` or `}`. Otherwise `tracking_page_without_number`.
4. It holds only the 94 printable signs of ASCII, and with a sample number in place of `{number}` it is a web address that Java reads by the strict rules of web addresses, with a host and no user name before an `@`. Otherwise `tracking_page_invalid`. This refuses spaces, `\`, `<`, `>`, `"`, `|` and signs outside ASCII.
5. `{number}` stands after the end of the name of the website: after the first `/`, `?` or `#` behind `https://`. Otherwise `tracking_page_number_too_early`.

The form limits it to 500 signs (`validation_failed`, field `trackingPage`).
Each of the four codes is about the field `trackingPage`, so the admin reads it under that field.

Why rule 5: in `https://{number}.courier.example/` or `https://courier.example{number}` the tracking number would become part of the name of the website.
A number such as `.evil.example` could then send a shopper to another website.

## The tracking link

`TrackingPage.linkFor(number)` puts the tracking number where `{number}` stands.

- **The number is percent-encoded as one piece.** Letters `A` to `Z` and `a` to `z`, digits, `-`, `.`, `_` and `~` stay as they are. Every other sign becomes `%` and two capital hex digits for each of its bytes in UTF-8.
  So `/` becomes `%2F`, `?` `%3F`, `#` `%23`, `&` `%26`, `%` `%25`, `+` `%2B` and a space `%20`.
  Java's `URLEncoder` is not used: it writes a space as `+`, which only a form understands, and in a path a `+` stays a `+`.
- **This is safe both in the path and after the `?`,** because nothing that is left can end a part of the address.
- **The built link is checked once more before anybody sees it:** Java reads it again, and its scheme must be `https` and its host the template's own host. Otherwise the shop fails with an error of its own, and logs it, rather than show the link. With rule 5 and the encoding this cannot happen, so it is a second door.

## The tracking number

`TrackingNumber.of(text)` tidies what was typed, as every form does (spaces at the ends and invisible signs go, several spaces become one).
It is 1 to 40 signs; otherwise `tracking_number_invalid`.
Every other sign is allowed, because the link encodes it.
#149 stores the number in the same way.

## The shipping provider

All shipping work goes through `ShippingProvider`, in `shipping.internal`:

```java
public interface ShippingProvider {
  /** What a shopper reads about a parcel: who carries it, its number, and where to follow it. */
  Tracking tracking(Courier courier, TrackingNumber number);
}
```

`ManualShippingProvider` is the one at launch.
It makes the link from the courier's tracking page, or gives no link when the courier has none.
`Tracking` holds the courier's name, the number and the link, which may be empty.

A Shiprocket adapter later implements the same interface and finds the link in Shiprocket's answer, and nothing that calls it changes (E20-02).
The interface has only what #148 needs; #149 adds what booking a parcel needs.

## The admin endpoints

All under `/api/v1/admin/shipping/couriers`, for admins with their code only (the admin sweep of #100 covers them by their address).

| Method and address | What it does | Answer |
|---|---|---|
| `GET` | Every courier: the offered ones first, each part by name | `{items: [{id, version, name, trackingPage, status}]}` |
| `POST` | Adds one: `{name, trackingPage}`, the page may be empty | 201 `{id}` |
| `GET /{id}` | One courier | As one item of the list |
| `PUT /{id}?version=N` | Its new name and tracking page | 204 |
| `PUT /{id}/status` | `{status: "OFFERED"}` or `{status: "HIDDEN"}` | 204 |
| `GET /{id}/tracking?number=X` | What a shopper would read for a parcel with this number | `{courier, trackingNumber, link}`, the link `null` when the courier has no page |

- A name that another courier has, in any letters: 409 `courier_exists`, on the field `name`. Also when two admins add one name at the same moment: one of them gets 201.
- An old version: 409 `concurrent_update`, as everywhere else.
- A courier that does not exist: 404 `courier_not_found`.
- A save that changes nothing, and a status that is already so, change nothing: no new version and no entry in the history.
- A hidden courier still answers `GET /{id}/tracking`, because parcels that it carried keep their link.
- There is no `DELETE`.

### Why the status is not in the form

The status changes with one button, and does not count up the version.
So an admin who hides a courier does not make another admin's open form fail, and saving that form does not show the courier again, because the form does not hold the status.

## The history of changes

| Action | When | What it holds |
|---|---|---|
| `COURIER_ADDED` | An admin added one | `COURIER_NAME` and, if given, `TRACKING_PAGE` |
| `COURIER_CHANGED` | Its name or tracking page changed | Only what changed, before and after |
| `COURIER_HIDDEN` | It is no longer offered for new parcels | `COURIER_STATUS` `OFFERED` to `HIDDEN` |
| `COURIER_OFFERED` | It is offered again | `COURIER_STATUS` `HIDDEN` to `OFFERED` |

The subject is the courier's id, and the page "History of changes" links it to `/admin/couriers/<id>`.
A name and a tracking page are what an admin typed about a company, never about a person, so the audit log may keep them.

## The screen

`/admin/couriers`, a new area "Couriers" in the admin menu, "Who carries the parcels, and where shoppers follow them."

- **The list:** each courier by name, as a link to its page, with "Hidden" after the hidden ones, and "No tracking page" after those without one. Empty: "No courier yet", with a link to add one.
- **Add a courier** (`/admin/couriers/new`) and **its page** (`/admin/couriers/<id>`): the fields "Name" and "Tracking page".
  The hint of the tracking page says: open the courier's page for one parcel, copy its address, and write `{number}` in place of the tracking number.
  An empty field sends no tracking page, never an empty text.
  A new courier opens its own page, where the admin can try a number at once; a change stays on the page and says "Saved.".
- **Hide or offer again,** one button on its page, with a sentence that says what it means. No question first, because it can be undone with one press and loses nothing.
- **Try a tracking number,** on its page: a field and a button "Show the link". It shows what a shopper reads, the courier's name and the number, and the link both as text and as a link that opens in a new tab.
  The link carries `rel="noreferrer"`, so the courier's website learns nothing of our admin pages.
- The fixed theme, and the parts that the other admin pages use (`Field`, `Button`, `TextLink`, `Badge`, the four states).

## What is cut

- **Recording a parcel on an order, the "your order has shipped" email and the order page** are #149, and the link reaches shoppers there.
- **A tracking page without the number in its address,** such as one where a shopper types the number into a box. Such a courier is added without a tracking page, and shoppers read its name and the number. If the owner wants a link to that page as well, a second column can hold it later.
- **Couriers' own systems, prices and automatic updates of where a parcel is** (E20-02).
- **Deleting a courier.** A courier that carried nothing could be deleted safely, but hiding is enough, and one rule is easier to trust than two.
- **Which couriers the shop uses at launch** is the owner's answer on #148, entered on this screen before launch.

## What a later ticket uses

- **#149 (packing and shipping):** offer only couriers with `status = OFFERED` for a new parcel, and refuse a hidden one there.
  Store the courier's id and the `TrackingNumber` on the shipment, and make the link with `ShippingProvider.tracking` whenever it is shown, so that a corrected template mends old links too.
  Show the courier's name with the link, and the name and the number without a link when there is no tracking page.
  In the email, the link is a plain `<a href>` that Thymeleaf escapes.
- **E20-02 (Shiprocket):** a second `ShippingProvider`, chosen by a setting.

## Decisions

The four choices that #148 named on 2026-12-21, and one more, are delegated choices in [decisions.md](../../platform/decisions.md), "Couriers and their tracking links (2026-12-21)".
