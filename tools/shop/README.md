# The shop's name and web address

`shop.json`, at the top of the repository, holds the shop's name and its web address.
Nothing else does.

```
make shop                                    after a change in shop.json: brings both into the API and the website
python3 tools/shop/shop.py check             a part of make ci
python3 -m unittest discover -s tools/shop   the tests
```

The API and the website are built from their own folders alone, so each needs a copy: `api/shared-kernel/.../OurShop.java` and `web/src/lib/shop.ts`.
`make shop` writes both, and nobody changes them by hand.

`check` refuses three things:

- a copy that is not what `shop.json` says;
- a file of the website or the API that writes the name or the address itself, today's or the first ones, "PolluxKart" and `polluxkart.com`;
- "a" before the name, once the name begins with a vowel.

Tests, documents and names of code, such as `com.polluxkart` and `POLLUXKART_SITE_PUBLIC_URL`, are not counted.
It cannot read pictures, so a picture must not hold the name.
The preview picture of a link is painted from the setting, and the logo is drawn in `web/src/components/brand/Logo.tsx`.

A name has words of letters and digits, with a space, `&` or `-` between them, and is at most 16 characters long.
Anything else needs care in an email's sender or in code, so whoever needs it looks at those first.

Design: [../../docs/design/low-level/issue-352-name-and-address.md](../../docs/design/low-level/issue-352-name-and-address.md).
How to change the name or the address: [../../docs/platform/runbook.md](../../docs/platform/runbook.md).
