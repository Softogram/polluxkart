# The whole shop on your own computer

Parent: [docs/](../../docs/README.md)

One command starts everything that a server runs: the database, the API, the website, and Caddy in front of them.
Instead of a real mail service there is a fake inbox, Mailpit, which shows every email and sends none of them on.
Instead of Amazon's storage, the pictures of products are in a folder, and Caddy shows them.
The PDFs of the invoices are in a folder of their own, which only the API sees, because they hold names and addresses.
"Continue with Google" leads to a page that plays Google, and lets you be whoever you want.
Instead of Razorpay, the payment company, there is a stand-in that answers as Razorpay does and takes no money ([its README](../razorpay-stand-in/README.md)).
Each part runs in a container, a packaged program that brings along what it needs. Docker Compose starts them together.

It works on macOS and Linux, and on Windows inside WSL (the Linux that Windows brings along).
You need Docker running, with at least 4 GB of memory, and nothing else.

## Start and stop

From the repository root:

```
make up          # start, and print the address
make down        # stop, and keep the data
make db-reset    # delete the data, and start again with empty tables
make admin EMAIL=priya@example.com   # make an admin of somebody who has an account in this shop
make pincodes FILE=infra/compose/sample-pincodes.csv   # bring in pincodes, here a made-up file of twelve rows
```

The address is http://localhost:8000, and the emails that the shop sends are at http://localhost:8025.
**In Safari, use https://localhost:8443,** because it keeps our cookies only with HTTPS. It warns about the certificate, which Caddy made itself. Choose "visit this website".
The stand-in for Razorpay is at http://localhost:8070, and browsers get its payment window at https://localhost:8444.

The first start takes about five minutes, later ones about 20 seconds.
Run `make up` again after a change, and it builds what changed.

`POLLUXKART_IMAGES=<commit id> make up` starts the shop from the two images that `make images` built for that commit, as a server would, and builds nothing.

To read what a part writes, here the API:

```
docker compose -p polluxkart -f infra/compose/compose.yml logs -f api
```

## Work on the website or the API

Building an image for each small change is slow. So run the part that you work on yourself, and let the containers do the rest.
You still open http://localhost:8000, and sign-in cookies behave as they do on a server.

| You work on | Put this in front of `make up` | Then start your part |
|---|---|---|
| The website | `POLLUXKART_WEB_AT=host.docker.internal:3000` | `pnpm dev`, see [web/README.md](../../web/README.md) |
| The API | `POLLUXKART_API_AT=host.docker.internal:8080 POLLUXKART_PICTURES=/tmp/polluxkart-pictures` | As in [api/README.md](../../api/README.md), "Run it" |

`host.docker.internal` is the name that containers have for your computer.
`POLLUXKART_PICTURES` is the folder where your API puts the pictures of products, as `.env.example` says, so that the front door finds them. Create it first.

The API tells the website when a product has changed. When only the API runs on your computer, it does not reach the website in the container. Shopper pages then show a change after five minutes at the latest. To see it at once, run the website yourself too.

## Look at a report of an error

When something unexpected breaks, a real shop sends a report without personal data to Sentry, a service that collects errors (#178).
Your shop sends none.
To see what one looks like, start a stand-in for Sentry. It prints every report, and keeps nothing:

```
node -e "require('node:http').createServer((asked, answer) => { let text = ''; asked.on('data', (part) => (text += part)).on('end', () => { console.log(JSON.stringify(JSON.parse(text.split('\n')[2]), null, 2)); answer.end('{}') }) }).listen(8071)"
```

In a second window, start the shop with that address. The key and the commit are made up:

```
POLLUXKART_SENTRY_SEND=true \
POLLUXKART_SENTRY_ADDRESS=http://00000000000000000000000000000000@host.docker.internal:8071/1 \
POLLUXKART_SENTRY_COMMIT=0000000000000000000000000000000000000000 make up
```

Never put the address of the real project here.

## When it does not start

The last line that Docker prints names the part, and `make up` prints the command that reads its log.
If the database stops at once, Docker's disk may be full: `docker system df` shows what fills it.

## Look into the database

```
docker compose -p polluxkart -f infra/compose/compose.yml exec db psql -U postgres polluxkart
```

Or connect a program of yours to `localhost:5433`. The passwords are in [compose.yml](compose.yml), and protect nothing but made-up data.

## Two at once

In a git worktree (a second working copy of the same repository), `make up` uses a name and ports of its own, made from the folder's name.
They stay the same each time, and `make up` prints them. So two copies never share a database.
In that folder, use the printed addresses wherever this page says `localhost`, and `-p polluxkart-<folder>` in the commands above.

To choose yourself, set `COMPOSE_PROJECT_NAME`, `POLLUXKART_PORT`, `POLLUXKART_HTTPS_PORT`, `POLLUXKART_DB_PORT`, `POLLUXKART_MAIL_PORT`, `POLLUXKART_SMTP_PORT`, `POLLUXKART_GOOGLE_PORT`, `POLLUXKART_RAZORPAY_PORT` and `POLLUXKART_RAZORPAY_HTTPS_PORT`.

## Test it

```
make ci-heavy
```

This runs `make ci-e2e` on GitHub, never on a laptop (owner decision, 2026-12-25). It starts a second shop with a name and ports of its own, uses it in real browsers with the tests in `web/e2e/`, and removes it again.

## What is where

| File | What it does |
|---|---|
| [compose.yml](compose.yml) | Which containers there are, their settings, and the order in which they start |
| [Caddyfile](Caddyfile) | The door: `/api/` goes to the API, `/pictures/` to the folder with the pictures of products, `/internal` to nobody, and everything else to the website. Port 8444 goes to the stand-in for Razorpay, over HTTPS |
| [google-sign-in.html](google-sign-in.html) | The page that plays Google |
| [../razorpay-stand-in/](../razorpay-stand-in/README.md) | The stand-in for Razorpay, which `compose.yml` starts from that folder |
| [commands.py](commands.py) | What `make up`, `make down`, `make db-reset`, `make admin` and `make pincodes` do |
| [sample-pincodes.csv](sample-pincodes.csv) | Twelve made-up rows in the layout of the India Post directory, with places that exist nowhere and made-up points, for the local shop and the browser tests |
| [test_stack.py](test_stack.py), [test_commands.py](test_commands.py) | The tests |
| [../../api/Dockerfile](../../api/Dockerfile), [../../web/Dockerfile](../../web/Dockerfile) | How the two images are built. The servers use the same ones, built and checked by `make images` ([../../tools/images/README.md](../../tools/images/README.md)) |

A new setting of the API or the website must also be added to `compose.yml`. Without it, the container does not start and says what is missing.
