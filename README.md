# PolluxKart

<div align="center">
  <img src="legacy/frontend/public/logo192.svg" alt="PolluxKart logo" width="80" height="80">

  **An online electronics store for a family business in India.**
</div>

## Status: rebuild in progress

The first version of this store was generated with an AI app builder in early 2026.
An audit in September 2026 found it was not safe to run with real money and real customers.
We are rebuilding it properly, in the open.

While the rebuild happens, the first version's address shows a maintenance page and takes no orders.
The shop opens under a new name and a new address, and "PolluxKart" is the stand-in until the owner has chosen them.

## What we are building

- **Storefront:** electronics catalog with specs, brands, filters and compare; cart; checkout with Razorpay (an Indian payment gateway) and cash on delivery; GST tax invoices; order tracking.
- **Admin:** products, stock, orders, fulfilment, coupons and reviews.

The planned stack (owner decisions and proposals are marked in [`docs/platform/decisions.md`](docs/platform/decisions.md)):

- **Backend:** Java 25 and Spring Boot 4.2 with PostgreSQL 18.
  The backend is split into independent services (identity, catalog, inventory, orders, payments, invoices and more) that live in this one repository and run together at launch.
  Each service talks to the others only through a defined interface, so any one of them can later be moved to its own server.
- **Frontend:** Next.js with TypeScript, rendered on the server so product pages load fast and show up well in search and link previews.
- **Hosting:** AWS in Mumbai.

## Repository layout

| Folder | What it holds |
|---|---|
| `docs/` | All documentation, as a tree with one entry point. Start at [`docs/README.md`](docs/README.md). |
| `legacy/` | The first version, kept only as reference. Not built or deployed. See [`legacy/README.md`](legacy/README.md). |
| `shop.json` | The shop's name and web address. `make shop` brings them into the API and the website, see [`tools/shop/`](tools/shop/README.md). |
| `ops/maintenance/` | The maintenance page shown at the first version's address during the rebuild. |
| `ops/database/` | The script that sets up a database server, with a guide. |
| `tools/docslint/` | The checker that keeps the docs tree navigable, run locally before every pull request. |
| `api/` | The backend. See [`api/README.md`](api/README.md). |
| `web/` | The website. See [`web/README.md`](web/README.md). |
| `infra/compose/` | The whole shop on your own computer, with one command. See [`infra/compose/README.md`](infra/compose/README.md). |

More folders, such as `infra/terraform/`, arrive as the rebuild progresses.

## How work happens

Every piece of work is a GitHub ticket, and is **merged once every check has passed on the developer's own machine**.
Read [`docs/platform/development-process.md`](docs/platform/development-process.md) before contributing.

## Read next

- [`docs/README.md`](docs/README.md): the entry point to every document, with shortcuts to the most common questions.
- [`docs/design/high-level/road-to-launch.md`](docs/design/high-level/road-to-launch.md): the phased plan and where it stands.
- [`docs/legacy/audit-2026-09.md`](docs/legacy/audit-2026-09.md): what went wrong in the first version, and the rule we follow now for each problem.

## Reporting a security problem

Please do not open a public issue.
Email the maintainer through the contact address on the GitHub profile of the repository owner instead.

## License

MIT
