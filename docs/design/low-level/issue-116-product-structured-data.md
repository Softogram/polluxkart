# E09-12 What search engines and WhatsApp read of a product

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/lib/product-data.ts`, `web/src/app/(shop)/(store)/p/[slug]/` and `api/media`.**
Ticket: #116 (E09-12), part of epic #19.
Test plan: [../test/issue-116-product-structured-data.md](../test/issue-116-product-structured-data.md)

## Words used below

- **Structured data:** a block in a page that nobody sees. It says in fixed words what the page is about, so a search engine can show the price and the photo below the link.
- **JSON-LD:** the form of this block. **schema.org** is the list of words that the large search engines agreed on.
- **Open Graph:** lines at the top of a page that say which picture, title and text an app shows beside a link to it.
- **Link preview:** what WhatsApp makes of them.
- **MRP:** the highest price that the law allows, with all taxes.

## Why

In India, people send products to each other on WhatsApp. A link with the photo and the name says what it is, and a bare link looks like something to be afraid of.
Search engines show price and photo of shops that describe their products in the agreed words, and skip the guessing.

## The change

### What search engines read

Each page of a product has one block with two things in it:

| Thing | What it says |
|---|---|
| `Product` | Brand and name, the same text as below the title in a search engine, all pictures that the page shows, the brand, the model number, and an `Offer` with the price in rupees |
| `BreadcrumbList` | The categories around the product, and the product itself |

- **The block and the page are made from one and the same answer of the API,** and for the same version. So the two prices cannot differ. An address that opens the blue one has the price of the blue one in its block.
- **The price always has two digits for the paise,** such as `31999.50` or `29999.00`, and no sign and no comma. That is the form that programs of others read.
- **There is no word about stars,** because the page shows none yet. They join with #160.
- **The stock joined with #121,** as `availability`, from the same answer as the page, and only when the page knows it. Saying "in stock" without knowing it would be a lie to the search engine and to the shopper.

### A name can hold anything

A browser ends such a block at the first `</script>`, also when it stands inside the name of a product. What follows would become a part of the page, and could be a program.
So every `<` in the block is written as `\u003c`, which means the same to whoever reads the data, and nothing to the browser. One component writes the block for all pages (`ForSearchEngines`), so nobody has to remember it.

### What WhatsApp shows

The title "Samsung Galaxy A56 | PolluxKart", the description, and the first picture of the version in the address. Whoever sends the blue one sends a picture of the blue one.

**There is no price in it.** WhatsApp keeps a preview from the moment when the link was sent. A week later it would show an old price, and the shopper would ask for it. The earlier requirements had the price in it, and [prd.md](../../product/prd.md) says now why it is not.

### The preview picture

All apps want the same shape, 1200 by 630 pixels, and cut off what does not fit. Pictures of products have any shape, and a phone stands upright. Cut to this shape, half of it would be missing.

So the API paints one more file of each picture when an admin uploads it (`PictureFiles.preview`): the whole picture, in the middle, on white. It is never made larger than it came.

| File | Name | For |
|---|---|---|
| 320, 640 and 1280 pixels | `<fingerprint>-640.jpg` | The pages of the shop (#108) |
| 1200 by 630 pixels | `<fingerprint>-preview.jpg` | Links in other apps |

**It is at most 300 KB.** WhatsApp shows no picture at all when the file is too large. Its own [documentation](https://developers.facebook.com/documentation/business-messaging/whatsapp/link-previews/) says 600 KB, and [others](https://support.wix.com/en/article/request-show-preview-image-of-a-blog-post-on-whatsapp) found 300 KB. A photo of a product needs far less. When one needs more, it is painted again a little less exactly, until it fits.

It is painted at the upload and not when somebody asks, because the answer is then one file that never changes, and no stranger can keep the server busy with painting.

Categories and brands keep the standard picture with our logo (#74). They have none of their own.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A name with `</script>`, quotes or Hindi letters | Stays as it is in the data, and cannot leave its block |
| A product without a model number | The line is left out. Nothing says `null` |
| A product with pictures of another version only | The same pictures as on the page |
| On your own machine, pictures have no address of their own | The data and the preview name the address of the shop before it |
| A product in a category without one around it | The path has two steps, the category and the product |
| A picture that was uploaded before this change | Its preview is missing. There is no shop with real pictures yet, only copies on our own machines, and `make db-reset` clears those |
| Somebody changes the price | The block has the new one with the page. A search engine sees it on its next visit |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What others show of a product". The owner can change them.

1. **How does the title read?** "Samsung Galaxy A56 | PolluxKart".
2. **The photo as it is, or a designed card?** The photo, whole and on white.
3. **Does a preview say the price?** No.
4. **Where does the short text come from?** From facts that the page shows. Nobody has to write it.
5. **Do categories and brands get their own picture?** No.

## What later tickets must do

- **#121 (stock):** adds `availability` to the `Offer` in `dataOf`, for the version that is shown.
- **#160 (reviews):** adds `aggregateRating` there, and only when real reviews are published.
- **#125 and others that change the price on the page,** such as a coupon for everybody: the price in `dataOf` must stay the one that the page shows.
- **#117 (the sitemap):** names the address of a product without a choice.
- **E19 (launch):** look at a product with Google's [test for such data](https://search.google.com/test/rich-results), and send a link on WhatsApp. Both need an address that others can reach.
