# E09-19 A category's icon and picture, and its number of products on sale

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-30), in `api/catalog/`, `api/audit/` and `web/src/app/admin/categories/`.**
Ticket: #436, part of epic #19.
Test plan: [../test/issue-436-category-picture.md](../test/issue-436-category-picture.md)

## Words used below

- **The pick:** what the owner chose in #407 on 2026-12-29, "go with the shop window, all as recommended". A category shows its picture, and its icon until there is one.
- **Tile:** the box of one category under "Shop by category" on the front page. #437 fills it.
- **Look of a category:** its icon and its picture together. Both are optional.
- **Icon:** a small line drawing, such as a phone, chosen from a fixed list of 24.
- **Lucide:** the free set of line drawings that the website already uses for its icons.
- **Parcel:** the drawing of a box that stands in for a category without an icon or a picture.
- **Media service:** the part of the API that keeps every uploaded picture in three sizes (#108). The catalog keeps only a picture's id.
- **On sale:** a product whose status is `PUBLISHED`. Such a product always has a version that is switched on, a price and a picture (#107).
- **Version (of a row):** a number that goes up with each change of a category, so that a second admin cannot undo what they have not seen. A form sends the version that it shows, and the API refuses with 409 `concurrent_update` when another one is newer (#105).
- **History of changes:** the audit log, one entry for each change by an admin (#104).
- **Kept answer:** what the API said once, which the website shows to everybody until the API tells it that the answer is old (#72). Each kept answer has a name, called a tag, such as `home`.
- **Query:** one question to the database.

## Why

The owner picked the shop window, whose tiles show a large picture of each category, and an icon until there is one.
The API knew only a category's name and the categories inside it, so neither a picture nor a number could stand in a tile.
#437 draws the tiles and the side menu; this ticket gives it what to draw.

## What was already decided before this document

- **An uploaded picture, and an icon from a fixed set of 24 until there is one; the real number of products on sale; a parcel when no icon is chosen** (owner, 2026-12-29, on #407).
- **The colours, fonts and theme stay as they are** (owner, 2026-09-13).
- Pictures are kept by the media service, in three sizes, and never deleted (#108).
- What two admins can change at once has a version, and each change of an admin writes an entry in the history (#105).

## The change in one paragraph

A category at the top has two new things: an icon from a list of 24, and a picture that an admin uploads.
An admin chooses both on the category's own page in admin, and saves them with one button.
`GET /api/v1/categories`, which the header, the footer and the front page already read, now names each category's icon, picture and number of products on sale, also for those inside it.
It does so with one query in the catalog and one in media, whatever the number of categories.
The website shows nothing new yet: #437 builds the tiles and the menu from this answer.

## What a category holds now

| Column of `catalog.categories` | Rule, checked by the database too |
|---|---|
| `icon` | One of the 24 names below, or none |
| `picture_id` | The id of a picture in the media service, or none. No foreign key, because the picture belongs to another service |
| Both | Only for a category at the top (`categories_look_only_at_the_top`) |

The picture wins when a category has both: the tile shows the picture, and the icon only once the picture is taken away.
So an admin who removes a picture gets back the icon that they chose before, and need not choose it again.
Without either, the tile shows the parcel.

### The 24 icons

The API names an icon by what it shows, in its own words such as `PHONE`, and the website draws each with one of Lucide's drawings.
The names never follow Lucide, because Lucide renames a drawing now and then (`home` became `house`), and a stored name must not change with a library.

| Name | What it stands for | Lucide's drawing | Why an electronics shop in India needs it |
|---|---|---|---|
| `PHONE` | Phones | `Smartphone` | The largest category of the first version |
| `TABLET` | Tablets | `Tablet` | Sold beside phones |
| `LAPTOP` | Laptops | `Laptop` | The second largest sale of electronics |
| `COMPUTER` | Desktops and monitors | `Monitor` | One drawing for both, which most shops sell together |
| `HEADPHONES` | Headphones and earbuds | `Headphones` | The most sold accessory after cases and chargers |
| `SPEAKER` | Speakers | `Speaker` | Bluetooth speakers and home audio |
| `TELEVISION` | Televisions | `Tv` | A large share of a family electronics shop |
| `CAMERA` | Cameras | `Camera` | Cameras and lenses |
| `GAMING` | Gaming | `Gamepad2` | Consoles and controllers |
| `SMARTWATCH` | Smartwatches and bands | `Watch` | Wearables |
| `CHARGER` | Chargers | `PlugZap` | The most sold accessory |
| `POWER_BANK` | Power banks | `BatteryCharging` | Sold everywhere in India, apart from chargers |
| `CABLE` | Cables | `Cable` | Charging and data cables, HDMI |
| `STORAGE` | Storage | `HardDrive` | Hard disks, SSDs, pen drives and memory cards |
| `NETWORKING` | Networking | `Router` | Routers and Wi-Fi |
| `PRINTER` | Printers | `Printer` | Printers and ink |
| `KEYBOARD` | Keyboards and mice | `Keyboard` | What goes with a computer |
| `SMART_HOME` | Smart home | `HouseWifi` | Smart plugs, bulbs and speakers |
| `SECURITY_CAMERA` | Security cameras | `Cctv` | CCTV is a common sale to homes and shops |
| `KITCHEN` | Kitchen appliances | `Microwave` | Microwaves, mixers, kettles |
| `REFRIGERATOR` | Refrigerators | `Refrigerator` | Large appliances are sold by most electronics shops in India |
| `WASHING_MACHINE` | Washing machines | `WashingMachine` | As above |
| `AIR_CONDITIONER` | Air conditioners and coolers | `AirVent` | The largest sale of summer |
| `FAN` | Fans | `Fan` | Ceiling and table fans |

Everything else takes the parcel, or a picture.
The list lives twice and a test keeps the two equal: in `CategoryIcon` of the catalog, with the database's check, and in `web/src/lib/category-icons.ts`, with each name's drawing and words.

### Only a category at the top

Only a top category has a tile, so only a top category has a look at launch (delegated choice).
The categories inside one show their name and their number, in the tile and in the menu.
Our own code refuses a look for a category inside another (`409 category_look_only_at_the_top`) before the database does.
It also refuses to move a category with a look into another one, with the same code, and the page says to take its picture and icon away first.
Taking them away by itself would lose what the admin chose without a word.

## Choosing them in admin

The page `/admin/categories/<id>` has a new part, "On the front page", below the category's own form, for a category at the top:

1. **The icon:** a group of 25 choices, each with its drawing and its words, and the first one "None, a parcel".
2. **The picture:** the picture that the category has, with "Remove the picture", and a field to upload one, which says "Change the picture" once there is one.
   The browser makes a JPEG of the chosen file and sends it to the media service, as for a product (#108); the API checks it again and keeps it in three sizes.
3. **"Save":** sends the icon and the picture with the category's version.

Nothing changes before "Save", as for the pictures of a product.
A category inside another shows one sentence in place of the part: "Only a category at the top has a picture and an icon."

### The address

| Address | What it does |
|---|---|
| `PUT /api/v1/admin/catalog/categories/{id}/look?version=N` | Body `{"icon": "PHONE" or null, "picture": "<picture id>" or null}`. Answers 204 |
| `GET /api/v1/admin/catalog/categories/{id}` | Has a third part, `look`, with the icon and the picture's id and files |

The look has an address of its own, because the category's form and the look's form save separately on one page, like a product's details and its pictures (delegated choice).
Both count up the same version, so either form refuses a save over the other's newer one.

### The steps of a save

1. Without a transaction open, the catalog asks the media service whether the picture exists (`MediaApi.picturesWith`). An unknown id is refused, `400 category_picture_unknown`.
2. In one transaction: the category's row is held (`FOR UPDATE`), its version compared, the rule of the top checked, and what changed written.
3. A save that changes nothing leaves no trace: no new version, no entry in the history, no news.
4. Otherwise, one entry in the history (`CATEGORY_CHANGED`, with the fields `CATEGORY_ICON` and `CATEGORY_PICTURE`, before and after), and news for the website.

A picture is never deleted, so asking media before the transaction is safe, as for products (#108).
A category that is deleted takes its look with it, and its entry in the history names the icon and the picture that went.

### The news for the website

A change of the look tells the website the tags `category:<slug>`, `home` and `search`.
`home` is the tag of the kept list of categories, which the header, the footer and the front page share, so every page shows the new look at its next visit.
`category:<slug>` is the category's own page, which may show its picture later.

## The answer for everybody

```json
{"items": [{"slug": "phones", "name": "Phones", "icon": "PHONE",
            "picture": {"files": [{"address": "...-320.jpg", "width": 320, "height": 240}, "..."]},
            "products": 12,
            "inside": [{"slug": "covers", "name": "Covers", "products": 3}]}]}
```

- **`icon`** and **`picture`** are null when there is none.
  The picture has its three files, the smallest first, as a card's picture has, and no text for people who cannot see it: the tile's name stands right under it and says the same, so the picture is decoration (`alt=""`).
- **`products`** is the number of products on sale in the category and in those inside it, each once.
  A product stands in exactly one category, so the sum of each category's own number counts every product once.
  It is the same number that the category's own list shows without a filter (#112).
- Only categories with something on sale stand there, as since #105.

### One query, whatever the number of categories

The catalog's one query counts the products on sale of each category in a part of its own (`on_sale`), adds those of the categories inside to their top, and keeps those above zero.
The pictures of all shown categories then come with one question to media, as the pictures of a page of products do (#109).
A test counts both, for 2 categories and for 20.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two admins save a look at the same moment | One saves, the other gets `409 concurrent_update`, and what they chose stays on their page |
| One admin saves the category's name while another saves its look | The same: both count up one version |
| A picture id that media does not know | `400 category_picture_unknown`, nothing changes |
| An icon that is not one of the 24 | `400 malformed_body`, because the API reads only the 24 names |
| A look for a category inside another | `409 category_look_only_at_the_top`, and the database refuses it too |
| A category with a look moves into another | `409 category_look_only_at_the_top`. The page says to take the picture and icon away first |
| The same look saved again | Nothing changes, no entry, no news |
| The media service fails while the answer for everybody is read | The answer fails as a whole, and the website goes on showing what it kept |
| A picture is taken away | Its files stay, because a kept page or an old email may still show them |
| A category with a picture is deleted | The picture's files stay; the history names the icon and picture that went |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-30), in [decisions.md](../../platform/decisions.md), "A category's icon, picture and number". The owner can change them.

1. **Where is the picture kept?** As a product's pictures are: the media service keeps it in three sizes, and the catalog keeps its id.
2. **Which 24 icons, and how are they named?** The table above, named by what they show, not by Lucide's names.
3. **Which categories have a look?** Only those at the top, at launch.
4. **What is counted?** The products on sale in the category and in those inside it, each once.
5. **What does a change tell the website?** The tags of the category, `home` and `search`.
6. **Has the picture a text for people who cannot see it?** No, because the name beside it says the same.
7. **One form or two on the category's page?** Two, each with its own "Save".
8. **What if a category with a look moves into another?** It is refused, and the admin takes the look away first.

## What later tickets must do

- **#437 (the tiles and the menu):** read `icon`, `picture` and `products` from `shownCategories()`. Draw the picture whole on `bg-secondary`, the icon with `iconOf(name)` of `web/src/lib/category-icons.ts` in `secondary-foreground`, and `PARCEL` when neither is there. Write the number in words, such as "12 products", and "1 product". Built: `CategoryFace` takes the drawing from `ICONS` itself, and `iconOf` is gone, because the checks refuse a drawing that a function hands out while the page is drawn (#437).
- **A picture for a category inside another** (cut here): drop the rule `categories_look_only_at_the_top`, and let the menu show it.
- **#425/#426 (admin catalog designs):** the part "On the front page" follows the new look of admin then.

## What is cut

- A picture or icon for a category inside another one.
- Cutting a picture to the tile's shape: the tile shows it whole on sage, as the pick drew it.
- More icons than 24, or icons that an admin uploads.
