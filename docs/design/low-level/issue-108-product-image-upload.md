# E09-04 Pictures of products

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/media/`, `api/catalog/` and `web/src/app/admin/products/`.**
Ticket: #108 (E09-04), part of epic #19.
Test plan: [../test/issue-108-product-image-upload.md](../test/issue-108-product-image-upload.md)

## Words used below

- **JPEG, PNG, WebP, AVIF:** four common kinds of picture files.
- **SVG:** a drawing that is made of text. It can hold a program, so we never take one.
- **Pixel:** one dot of a picture. A picture of 1280 by 960 pixels has 1280 dots in each line and 960 lines.
- **Amazon S3:** Amazon's storage for files. **CloudFront** hands them to browsers from a place near the shopper.
- **SHA-256:** a fingerprint of a file. Two different files never have the same one.
- **EXIF:** what a phone writes into a photo beside the picture, such as the place where it was taken.
- **Presigned upload:** a permission for a few minutes to put one file straight into Amazon's storage.

## Why

Nobody buys a phone that they cannot see. And a file from outside is the largest security risk of a shop.

The first version believed what the browser said about a file, and served it from the API's own address. So a web page that was named `photo.png` could run as a page of the shop, with everything that the visitor may do ([audit](../../legacy/audit-2026-09.md), section 1.7).

## The change

### The way of a picture

```
the admin's browser            our API                           storage            a shopper
reads JPEG, PNG, WebP, AVIF
paints it anew, up to 1600 px
sends a JPEG  ---------------> checks it, paints it anew  -----> three sizes -----> takes the one
                               in 320, 640 and 1280 px           for ever           that fits
```

1. **The admin's browser makes a JPEG of whatever was chosen.** So a photo of 12 MB is sent in a moment, it stands upright, and what the phone wrote into it stays at home. Transparent parts become white.
2. **The API believes none of this.** It reads the size that the file claims before it paints anything, and refuses a picture that is too small or too large. Then it paints the picture anew in three sizes, and throws away what was sent.
3. **The files are stored under the fingerprint of what was sent,** such as `5e4c...b31a-640.jpg`. So no file can ever replace another, the same picture is stored once, and a browser may keep it for ever.
4. **Only then do we write down that the picture exists.** If the storage does not answer, the admin reads a plain sentence, and nothing half-finished is left on the product.
5. **The admin saves the list of pictures of the product:** which ones, in which order, with which text.

### Why a bad file cannot do harm

| What somebody sends | What happens |
|---|---|
| A web page or an SVG, whatever its name | It is no JPEG, so it is refused and never stored |
| A real JPEG with a program or a place hidden in it | We store our own painting of it, and nothing else of the file |
| A small file that claims to be 60,000 by 60,000 pixels, to fill the memory | Refused by its size, before anything is painted |
| A small file that paints the same picture thousands of times, to keep the server busy | Refused before anything is painted. Programs make about ten passes, and we take 20 |
| Half a file | Refused. The rest of the picture would be grey |
| A very large file | At most 4 MB, and only at this one address. Every other request stays at 128 KB. Nobody but an admin gets as far as sending it: for all others the answer comes first |

The last line of defence is the address: on a server, pictures come from `media.polluxkart.com`, always as `image/jpeg`, and with a header that forbids browsers to guess anything else. So even a bad file would never run as a page of the shop.

### Not straight to Amazon, as first proposed

The first plan was a presigned upload: the browser puts the file into a waiting area at Amazon, and tells us. Then the server would have to fetch it, check it, copy it and clean up the waiting area.
Now the file goes through our API, for four reasons:

- **Nothing unchecked is ever stored,** so there is no waiting area to guard and to clean.
- **The browser makes the file small first.** The plan was for photos of 12 MB. What arrives is mostly below 1 MB, and the API can take that easily.
- **One step instead of three.** No picture is left between "permitted" and "finished", and no event has to say when it is done.
- **The pages may still talk to our own address only,** also in admin.

Only a handful of admins upload pictures, so the server has little work with it.

### What belongs to a product

- **Up to twelve pictures.** The first one stands in lists.
- **Each needs a text** that says what is to be seen, for people who cannot see it. It begins as the name of the product, and the admin completes it.
- **A picture can belong to one choice,** such as the colour "Blue". Then shoppers see it when they choose a blue version. The choice comes from the category (#105), so a picture fits all blue versions, with 128 GB and with 256 GB.
- **On sale needs at least one picture.** The last one cannot be taken away while the product is on sale.

A picture is shown whole and on white, whatever its shape. Nothing is cut off.

### The addresses of the API

Both are for admins.

| Address | What it does |
|---|---|
| `POST /api/v1/admin/media/pictures` | Takes a JPEG as it is, and answers with its id and its three files |
| `PUT /api/v1/admin/catalog/products/{id}/pictures?version=` | All pictures of a product in their order, in place of those before |

The version is the number of the product, as with every other change (#107).

### Two services

The media service has the files and knows nothing of products. The catalog keeps which product has which picture, by the id. It asks `MediaApi.picturesWith(ids)` for the addresses.
The catalog asks while no transaction is open. That is safe, because a picture is never deleted. The running shop has no right in the database to change or delete one.

### Settings

| Setting | On your own machine | On a server |
|---|---|---|
| `POLLUXKART_MEDIA_STORE` | `file:///var/tmp`, a folder that the front door can read | `s3://ap-south-1/name-of-the-bucket` |
| `POLLUXKART_MEDIA_ADDRESS` | `/pictures` | `https://media.polluxkart.com` |
| `MEDIA_ADDRESS` (website) | the same | the same |

So nobody needs an account at Amazon to work on the shop. The tests of the part that talks to Amazon have a small stand-in that answers like it.
The website needs the address for its policy: a browser shows pictures from there and from the shop itself, and from nowhere else.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A photo that was taken with the phone on its side | Stands upright, because the browser turns it before it is sent |
| A picture smaller than 640 pixels on its longer side | Refused, and the page says why. It would look blurred |
| A picture smaller than 1280 pixels | Taken. It is never made larger than it came |
| One of five files is no picture | The other four are added, and the page names the one |
| The same picture twice for one product | Said in the browser, and refused by the API |
| The storage does not answer within ten seconds | 503 `picture_store_unavailable`. Not tried again by itself, because the admin is waiting and can press again |
| Two admins upload the same picture at once | Both get the same one |
| Somebody else changed the product meanwhile | 409 `concurrent_update`, as everywhere (#107) |
| A choice goes from the list of the category while a picture gets it | Either the one or the other. The category is locked while it is saved |
| A product moves to another category | Only when no picture belongs to a choice of the old one |
| A picture is taken off a product | Its files stay, because an old email or a saved page may still show it |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Pictures of products". The owner can change them.

1. **The largest file?** Any photo of a phone. The browser makes it smaller, and the API takes 4 MB.
2. **Which kinds?** JPEG, PNG, WebP and AVIF. Never SVG.
3. **The smallest picture, and a shape?** 640 pixels on the longer side, and any shape.
4. **How many, and a main one?** Twelve. The first one is the main one.
5. **For one version?** For one choice, such as "Blue".
6. **Who writes the text?** The admin. It begins as the name of the product.
7. **Remove hidden details such as the place?** Yes, from every picture.
8. **Delete files that no product has?** No.

## What later tickets must do

- **E06-03 and E18-01 (the servers):** a private storage for pictures that only CloudFront may read, at `media.polluxkart.com` and an address of its own for staging. The server's role gets the right to put files there (`s3:PutObject`), and no right to delete. CloudFront sends `X-Content-Type-Options: nosniff`.
- **E09-05 and E09-09 (#109, #113):** show pictures with `ProductPicture`. The one picture that a page is about gets `first`. When a shopper chooses a version, show the pictures of its choices and those of all versions.
- **E09-12 (#116, preview pictures for WhatsApp):** done. Each picture has a fourth file, in the shape that all apps want.
- **E12 (orders):** copy the id of the picture into the order, if it should show what was bought. The files never go.
