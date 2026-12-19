# The whole shop on your own computer

Parent: [docs/](../../docs/README.md)

One command starts everything that a server runs: the database, the API, the website, and Caddy in front of them.
Each part runs in a container, a packaged program that brings along what it needs. Docker Compose starts them together.

It works on macOS and Linux, and on Windows inside WSL (the Linux that Windows brings along).
You need Docker running, with at least 4 GB of memory, and nothing else.

## Start and stop

From the repository root:

```
docker compose -f infra/compose/compose.yml up --build --wait
```

Open http://localhost:8000. The first start takes about five minutes, later ones about 20 seconds.
Run the same command again after a change, and it builds what changed.

```
docker compose -f infra/compose/compose.yml logs -f api        # what the API writes
docker compose -f infra/compose/compose.yml down               # stop, and keep the data
docker compose -f infra/compose/compose.yml down --volumes     # stop, and delete the data
```

## Work on the website or the API

Building an image for each small change is slow. So run the part that you work on yourself, and let the containers do the rest.
You still open http://localhost:8000, and sign-in cookies behave as they do on a server.

| You work on | Start the containers with this in front | Then start your part |
|---|---|---|
| The website | `POLLUXKART_WEB_AT=host.docker.internal:3000` | `pnpm dev`, see [web/README.md](../../web/README.md) |
| The API | `POLLUXKART_API_AT=host.docker.internal:8080` | As in [api/README.md](../../api/README.md), "Run it" |

`host.docker.internal` is the name that containers have for your computer.

## Look into the database

```
docker compose -f infra/compose/compose.yml exec db psql -U postgres polluxkart
```

Or connect a program of yours to `localhost:5433`. The passwords are in [compose.yml](compose.yml), and protect nothing but made-up data.

## Two at once

Each working copy of the repository needs its own name and ports, or they share one database:

```
export COMPOSE_PROJECT_NAME=polluxkart-two POLLUXKART_PORT=8010 POLLUXKART_DB_PORT=5434
```

## Test it

```
python3 -m unittest discover -s infra/compose
```

This starts a second shop with a name and ports of its own, asks it as a browser would, and removes it again.

## What is where

| File | What it does |
|---|---|
| [compose.yml](compose.yml) | Which containers there are, their settings, and the order in which they start |
| [Caddyfile](Caddyfile) | The door: `/api/` goes to the API, `/internal` to nobody, and everything else to the website |
| [test_stack.py](test_stack.py) | The test |
| [../../api/Dockerfile](../../api/Dockerfile), [../../web/Dockerfile](../../web/Dockerfile) | How the two images are built. The servers will use the same ones |

A new setting of the API or the website must also be added to `compose.yml`. Without it, the container does not start and says what is missing.
