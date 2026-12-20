# Test plan: E09-04 Pictures of products

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #108 (E09-04).
Design: [../low-level/issue-108-product-image-upload.md](../low-level/issue-108-product-image-upload.md)

## How these run

T1 tests the painting alone, and goes through real HTTP with a real PostgreSQL (`make ci-api`). T2 tests the website with a stand-in for the API (`make ci-web`). T3 runs the whole shop in real browsers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | A wide, a tall, a square and a very flat picture | Three sizes in the right shape, and never larger than it came. The colours stay |
| T1.2 | A JPEG with a place and a script hidden in it, in front of the picture and behind it | Nothing of it is in the stored files |
| T1.3 | Nothing, a web page, an SVG, a PNG, the first bytes of a JPEG, half a JPEG, a web page behind the first bytes of a JPEG | 400 `picture_unreadable`, and nothing is stored |
| T1.4 | One pixel too small, one too large | 400 `picture_wrong_size` |
| T1.5 | A small file that claims 65,021 by 65,021 pixels; one with 5,000 passes | Refused without painting, the second one within two seconds |
| T1.6 | A picture sent as PNG, SVG, web page or JSON | 415, and nothing is stored |
| T1.7 | 4 MB and one byte more; 128 KB and one byte more without saying how long it is; the same at the addresses beside it | Taken, 413, taken, 413; only 128 KB everywhere else |
| T1.8 | A large file from a stranger, of which only the first lines are sent | 403 at once, so the server reads none of it |
| T1.9 | The same picture again; two admins at the same moment, five times | One picture, one entry in the audit log, and the files are not written again |
| T1.10 | The storage does not work | 503 `picture_store_unavailable`, and the picture does not exist. Afterwards it can be uploaded |
| T1.11 | Amazon's storage: what it is told, an error, no answer | The kind of the file and that browsers may keep it; one try only; a plain error in time |
| T1.12 | Change or delete a picture in the database with the rights of the running shop; rows that cannot be | Refused |
| T1.13 | Pictures of a product, read again, in another order, with one less | As they were saved, with their texts, choices and files |
| T1.14 | An unknown picture, one twice, and every choice that no version can have | 400 `product_pictures_wrong` |
| T1.15 | No text, a text of spaces, 201 letters; 13 pictures | Refused at the field |
| T1.16 | On sale without a picture; taking the last one away | 409 `product_incomplete`, and the answer names the picture |
| T1.17 | Take a choice from the list, or delete the specification, while a picture has it; at the same moment, ten times | 409 `spec_field_in_use`; either the one or the other |
| T1.18 | Another category while a picture belongs to a choice | 409, and allowed without it |
| T1.19 | An old number of the product; a save that changes nothing | 409 `concurrent_update`; no trace |
| T1.20 | The audit log, and the report to the website | Who uploaded it, and what was shown before and after; reported only when shoppers see the product |
| T1.21 | Each rule of the new tables, with a change sent straight to the database (13 cases) | Refused, and by that rule |
| T1.22 | The two new settings, missing, empty or wrong | The API does not start, and names the setting |
| T2.1 | The browser's own part: a large picture, a small one, a broken one, an SVG | Smaller and on white; as it is; refused with a reason |
| T2.2 | Several files at once, some of them bad; the storage does not work; a thirteenth picture | The good ones are added, and each bad one is named |
| T2.3 | Another order, one less, another text and another choice, then save | Sends exactly that, and whoever uses the keyboard keeps their place |
| T2.4 | The picture itself | Offers every size, keeps its place free, and waits until somebody is about to see it |
| T2.5 | The policy of every page | Pictures come from us and from the address of the pictures only |
| T2.6 | The website with a missing or wrong address for pictures | Does not start, and names the setting |
| T3.1 | An admin chooses a web page that is called `page.png`, a picture that is too small, and two good ones of different shapes | The first two are refused with a reason, the others are shown in their right shape |
| T3.2 | An admin enters a product, gives it a picture for "Blue", and puts it on sale | Not possible before the picture, and possible afterwards |
| T3.3 | The front door: a file that holds a script, an unknown one, and the list of all | Sent as a picture that cannot run; 404; 404 |

T3.1 and T3.2 run on a phone, an iPhone and a laptop. axe, a program that looks for barriers for people with a disability, finds nothing on the way.
We also looked at the pages ourselves, with a photo that was stored on its side, a very wide one, a very tall one and a transparent one.

## Seen failing

We planted 43 mistakes in the API and 29 in the website, one after another, each time with the tests of this plan. Two were not noticed at first, and got a test:

- Saving the pictures of one product deleted those of all others. No test had a second product with a picture.
- The text of a picture was not asked for in the browser. The API refused it, but only after the admin had waited.

The tests also found real faults while we built this:

- **A small file kept the server busy.** A JPEG may be painted in several passes. A file of 76 KB with thousands of them took 27 seconds. Now a picture has at most 20 passes.
- **A specification without a choice was an error of ours** (500 in place of 400). The same was true for a version of a product since #107.
- **A picture that was asked for too early stayed missing for a year** in that browser, because "not found" was sent with the permission to keep it. Now only files that exist are kept.
- **A tall picture was loaded in a larger size than needed,** because a browser counts the width, and a picture stands in a square.
