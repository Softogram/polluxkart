# audit

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: writing entries is BUILT (#104, 2026-12-20). Reading them is BUILT (#165, 2026-12-21).**

## Owns

The append-only record of every admin action and security-relevant event.
Schema: `audit`.

## Promises

- Every admin change (catalog, stock, orders, refunds, coupons, settings, users) and every security event is recorded with who, what, to what, the values before and after, request id and time. Each feature adds its own. Today: a changed or reset password, an account linked to Google, devices signed out, a sign-in that was blocked, an admin made or removed, a shopper's account disabled or enabled, and changes to categories, their specifications, brands, products and their versions.
- The running application's database role can insert audit rows but never update or delete them.
- An entry holds ids and no personal data. What an admin typed about the catalog may be in it, such as the name of a category, and the shop's own legal name and registered address, which every invoice prints (#154). Only values from a fixed list, `AuditedField`, can be written down.
- An entry exists exactly when its change was saved, also when the server stops in between.
- Admins can search the log; nobody can edit it.

## Interface

Other services publish an `AuditEntry` in the transaction that makes the change.

`AuditHistoryApi.historyOf(user)` (#166) gives every entry about an account or by it, for the shopper's copy of their data. Audit decides itself who did it and what it was about, and says "an admin" or "another account" without their ids, so that nobody else's id leaves audit.

## Endpoints

Admin: `GET /api/v1/admin/audit`, the newest first, with filters for the action, the actor, the subject and the days in India time, and a cursor for the next page.
The page for it is "History of changes" in the admin area.
Design: [../../design/low-level/issue-165-audit-log-viewer.md](../../design/low-level/issue-165-audit-log-viewer.md).

## Events

Listens to `AuditEntry`, which is its own. It depends on no other service and knows none of their events.

## Refuses

- Any change or deletion of an existing entry.

## See also (do not follow recursively)

- [../../platform/security.md](../../platform/security.md) - what counts as security-relevant
