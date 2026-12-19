# E05-01 The whole shop on one computer

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `infra/compose/`, `api/Dockerfile` and `web/Dockerfile`. Waiting for review.**
Ticket: #77 (E05-01), part of epic #15.
Test plan: [../test/issue-77-docker-compose-local-stack.md](../test/issue-77-docker-compose-local-stack.md)

## Words used below

- **Image and container:** an image is a packaged program with everything that it needs. A container is one running copy of it.
- **Docker Compose:** starts several containers together, from one file that describes them.
- **Caddy:** the web server in front. Shoppers only ever talk to it, so we also call it the door.
- **Migration:** a numbered file that creates or changes tables.

## What was already decided

- One repository, and two separate images for the website and the API (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- All services run together in one program at launch (owner decision, 2026-09-13).
- Nothing is carried over from the old database (owner decision, 2026-09-13).

## The change

```
browser -> caddy -> /api/*       -> api -> db
                 -> /internal*   -> refused
                 -> the rest     -> web -> api
```

They start in this order, each when the one before is ready:

1. **db:** PostgreSQL 18. On its first start it runs the same script as a database on a server, so the two roles exist.
2. **migrate:** the API's image with the command `migrate`. It creates the tables and stops. Only this container knows the password that may change tables.
3. **api**, then **web**, then **caddy**.

Everything is reachable from your own computer only, and not from the network that it is in.

### The images

- Each build starts from the newest repaired version of its base.
- Libraries and our own code lie in separate layers (parts of an image that are sent on their own). So a release sends about 45 MB for the website and 1 MB for the API, and not everything again.
- Neither program runs as the administrator of its container.
- Each image knows how to tell whether it is healthy. The API asks its database for that. The website does not ask the API, because restarting the website cannot repair the API.

### The door

- **`/internal` is closed for everybody outside,** also when it is written differently, such as `/%69nternal`. The secret behind it is the second lock.
- **A visitor cannot claim another address.** Caddy replaces the header `X-Forwarded-For`. Otherwise somebody could lock other people out, and try passwords without end.

### Working on one part

`POLLUXKART_WEB_AT` and `POLLUXKART_API_AT` point the door to a program on your computer.
So you get instant changes, and still one address for everything, as on a server.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A port is taken | Docker says which. `POLLUXKART_PORT` and `POLLUXKART_DB_PORT` change them. The database uses 5433, because 5432 is often taken |
| A setting is missing in `compose.yml` | The container stops and says which. The test fails |
| The API is down | `/api/` answers 502, and pages show our error screen |
| Maven's download does not have the checksum that we wrote down | The build stops |
| Two working copies at once | Each needs its own name and ports. `make up` will do that by itself (#80) |

## What later tickets must do

- **E05-02, E05-03 (#78, #79):** the stand-ins for Razorpay, email, storage and Google.
- **E05-04 (#80):** `make up`, and this test in `make ci`.
- **E06-04 (#86):** build the same images for the servers.
- **E06-05 (#87):** the server's own compose file. Its network must lie between 172.16.0.0 and 172.31.255.255, because the API believes the door only from there. It also needs HTTPS, limits for memory, and a page for the moment when the website restarts.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "The whole shop on one computer". The owner can change them.

1. **Which computers?** macOS and Linux, and Windows inside WSL.
2. **Sample data?** Not now. It comes with the admin screens for products, and goes in through the API.
