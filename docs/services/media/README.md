# media

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), for the pictures of products (#108) and their previews in other apps (#116).**

## Owns

The pictures that admins upload: the check, the files in three sizes and one more for link previews, and the record of each one.
Schema: `media`.

## Promises

- A picture is painted anew, and only our own painting is stored. Nothing else of the file that came reaches a shopper.
- What cannot be painted is refused. So is a picture that would fill the memory or keep the server busy, before it is painted.
- The names of the files begin with the SHA-256 hash of what was sent, a fingerprint. So no file can ever replace another, and the same picture is stored once.
- A picture never changes and is never deleted. The running shop has no right in the database to do either.
- A picture exists only when its files are stored.
- The file for link previews shows the whole picture on white, always 1200 by 630 pixels and at most 300 KB, because WhatsApp leaves out a larger one.
- On a server, pictures are served only from the media domain through CloudFront (Amazon's network that hands out files), never from the API.
- Only admins can upload.

## Interface

`MediaApi.picturesWith(ids)`: the pictures with these ids, each with the address, width and height of its files and of its preview. An unknown id is left out.

## Endpoints

`POST /api/v1/admin/media/pictures`: a JPEG as it is, up to 4 MB. The admin's browser makes one of every JPEG, PNG, WebP or AVIF (`web/src/lib/jpeg.ts`).

## Events

None. The audit log hears of each new picture.

## Where the files are

`PictureStore` has two forms, chosen by the setting `POLLUXKART_MEDIA_STORE`: Amazon S3 on a server, and a folder on your own machine.

## Refuses

- Everything that is no whole JPEG, so also SVG and web pages, whatever they are called.
- A picture with less than 640 or more than 2000 pixels on its longer side.
- Uploads from anyone who is not an admin.

## Planned

Nothing more. Other pictures, such as those of brands or categories, would go the same way.

## See also (do not follow recursively)

- [../../design/low-level/issue-108-product-image-upload.md](../../design/low-level/issue-108-product-image-upload.md) - why it works this way
- [../../platform/security.md](../../platform/security.md) - all rules against attacks
