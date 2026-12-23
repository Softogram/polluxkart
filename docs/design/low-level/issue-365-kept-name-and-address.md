# The kept name and address in the setting

**Status: BUILT (2026-12-23).**
Ticket: #365 (E02-10), part of epic #12.
Test plan: [../test/issue-365-kept-name-and-address.md](../test/issue-365-kept-name-and-address.md)

The owner decided on 2026-12-23 that the shop stays PolluxKart at `polluxkart.com` ([decisions.md](../../platform/decisions.md)).

- `shop.json` holds `https://polluxkart.com`, and `make shop` writes it into the API and the website. The mechanism is the one of [issue-352-name-and-address.md](issue-352-name-and-address.md).
- A laptop and staging still take their links from their own public address (`SITE_PUBLIC_URL`), and `robots.txt` lets search engines in only where that equals the address in `shop.json`.
- The documents that waited for a new name say what was decided.

Not done here: the domain, DNS (the address book that says where a site lives) and AWS, which are the owner's steps (#353), and the logo (#354).
