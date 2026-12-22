# E06-04 The images of the API and the website, for the servers

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), the part that runs on this laptop: `tools/images/`, `api/Dockerfile`, `web/Dockerfile`, `web/keys.mjs`, `.hadolint.yaml`, `make images`, and `infra/compose/` starting the shop from those images.**
The registry in AWS, and sending images to it, wait for Terraform (#83, #84) and the deploy script (#87).
Ticket: #86 (E06-04), part of epic #16.
Test plan: [../test/issue-86-container-images.md](../test/issue-86-container-images.md)

## Words used below

- **Image:** a sealed bundle of a program and everything that it needs, which runs the same on a laptop and on a server.
- **Container:** one running copy of an image.
- **Layer:** an image is a stack of layers, one for each step of its Dockerfile. A file that a later step deletes is still inside the layer that added it, and anybody with the image can read it.
- **Base:** the image that ours starts from, such as `node:26-slim`, made by others and kept on Docker Hub.
- **Build context:** the files that Docker gets to build an image from. Docker sees nothing else of the computer.
- **Tag:** the name after the colon, such as `polluxkart-api:<commit id>`.
- **Commit id:** the 40 letters and digits that git gives each commit.
- **Registry:** a store of images. Ours will be ECR, Amazon's private one (#83, #84).
- **ARM:** the kind of processor of AWS Graviton, the servers of the shop. This Mac is ARM too.
- **hadolint:** a checker of Dockerfiles, which knows the usual mistakes.
- **gitleaks:** the repository's checker for secrets (#37), here also run over every layer.
- **osv-scanner:** a free checker of known security holes, already used for the backend's libraries (#81). It can read an image too.
- **Hole, or vulnerability:** a known mistake in a program that an attacker can use. Each gets a score from 0 to 10; 7 and above is high, 9 and above critical.
- **Repair:** a newer version of a package with the hole closed.
- **Standalone output:** a way of building in Next.js that writes the server with only the files it needs.

## Why

[architecture.md](../../platform/architecture.md), section 6, and [infrastructure.md](../high-level/infrastructure.md), "Deploy pipeline", steps 2 and 4: two images per commit, for ARM, named after the commit, the same images for staging and production.
#77 built both images for the shop on one computer.
This ticket makes them fit for the servers: what was tested on staging is exactly what reaches shoppers, and nothing in an image can harm the shop when somebody else gets hold of it.

## What was already decided before this document

- Java with Spring Boot, Next.js with TypeScript, one repository with two images, every service in one program at launch (owner, 2026-09-13).
- Hosting on AWS in Mumbai (owner, 2026-09-13).
- Checks run on this laptop only, never on GitHub Actions (owner, 2026-12-20). So no image is built or sent there (#88 is out).
- `web/` builds with no API, and every difference between staging and production is read when the program starts ([polluxkart-frontend](../../../.claude/skills/polluxkart-frontend/SKILL.md), "One image for staging and production").

## The change in one paragraph

`make images` builds `polluxkart-api:<commit id>` and `polluxkart-web:<commit id>` for ARM, from the files of that commit only, and refuses to start when any file differs from it.
It then reads every layer of both images, and refuses an image that holds a secret, runs as the administrator, has no health check, or bakes in a setting.
Last, it asks osv-scanner about the system packages of both, and refuses one with a high or critical hole that has a repair.
`make ci` builds the same images in the same way, checks them in the same way, and starts the whole shop from them, so the browser tests run against what would go to a server.
`make ci` also lints both Dockerfiles with hadolint.

## What Docker gets

`tools/images/images.py` makes the build context itself, as a tar file, from the files that git knows: `git ls-files --cached --others --exclude-standard`.
So a `.env` file, `node_modules`, `target/` and anything else that git ignores can never reach Docker, whatever a `.dockerignore` says.
New files that git does not ignore go too, so that `make ci` builds what a person is working on.
Every file gets the same owner and the time of the commit, so two builds of one commit send the same bytes.

A file whose name says that it holds a secret stops the build before Docker sees it: `.env` and `.env.<anything>` but `.env.example`, `*.pem`, `*.key`, `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `*.p8`, `*.ppk`, `*.kdbx`, `id_rsa` and its kind, `.npmrc`, `.netrc`, `.pgpass`, `.git-credentials`, `.aws/credentials`, `.docker/config.json`, `.m2/settings.xml`, and anything in `.git`, `.ssh`, `.aws` or `.gnupg`.
The `.dockerignore` files stay as a second lock.

## The names, and which commit

| Who builds | Name | From | Label `org.opencontainers.image.revision` |
|---|---|---|---|
| `make images` | `polluxkart-api:<commit id>`, `polluxkart-web:<commit id>` | the commit, and nothing else | the commit id |
| `make ci` (shop-tests) | `polluxkart-test-<number>-api:latest` and `-web:latest`, removed afterwards | the files as they are | the commit id, with `-changed` when files differ from it |
| `make up` | `polluxkart-<worktree>-api` and `-web`, as before | the files as they are, built by Docker Compose | none |

The tag is the whole commit id of 40 characters, which never names two commits.
`make images` refuses when `git status` shows any change, also a new or deleted file, because an image named after a commit must hold exactly that commit.
`POLLUXKART_IMAGES=<commit id> make up` starts the local shop from the images of `make images`, without building anything.

Every build is for `linux/arm64`.
`make images` also takes the newest repaired version of each base (`--pull`), and builds the last stage anew (`--no-cache-filter runtime`), so it takes the repairs of the system published since the last build.
Docker's own records of how an image was built (provenance and SBOM attestations) are switched off, because Docker would store them as a second, empty image that the servers do not use.

## What is checked in each image

`images.py` refuses an image, and says why, when:

- **it is not for ARM, or not for Linux;**
- **it runs as the administrator of its container:** no `USER`, or user `0` or `root`;
- **it has no `HEALTHCHECK`,** so neither Docker Compose nor a deploy can tell when it is ready;
- **its label names another commit;**
- **it has a setting whose name begins with `NEXT_PUBLIC_`,** which Next.js copies into the code for browsers when it builds;
- **it has a setting whose name says secret, password, token, credential, private or key;**
- **a step of its build names `NEXT_PUBLIC_`, copies a file that looks like a secret, or holds a made-up secret of the local shop.** Docker keeps the command of each step in the image, with the values of its settings;
- **any layer holds a file named like a secret** in the image's own folder (its `WORKDIR`) or in a home folder. npm brings a `.npmrc` of its own settings under `/usr/local/lib`, and the bases bring public certificates as `.pem` files, so those places do not count;
- **any file of its own folder, in any layer, holds a made-up secret of the local shop.** Those are the values of passwords, secrets and keys in `infra/compose/compose.yml` and both `.env.example` files. A copy of one means that a file of settings, or a test, went in with it;
- **gitleaks finds anything** in its own folder, in any layer, or in its settings and steps.

Each layer is read on its own from `docker image save`, so a file that a later layer deletes is still found.
Only the image's own folder is unpacked, because the bases bring tens of thousands of files that are not ours.

## The keys that Next.js makes when it builds

The first build with these checks found four keys in the website's image, which gitleaks named:

- the id of Next.js's preview mode, with its two keys, in `.next/prerender-manifest.json`, `.next/server/preview-props.json` and the build cache;
- the key that encrypts what Server Actions send, in `.next/server/server-reference-manifest.json` and `.js`.

The shop uses neither preview mode nor Server Actions.
But with the id, anybody can send the header that makes Next.js build a page again at once, as often as they like, and every copy of the image would carry it.
So `web/keys.mjs` takes them out in the build, and makes new ones at each start:

- `node keys.mjs forget <folder>` deletes the build cache, blanks the key of Server Actions, keeps the manifest without keys, points `prerender-manifest.json` and `preview-props.json` at `/tmp/polluxkart-web/`, and fails when any file still holds a key.
It also fails when the files do not look as it knows, so a new version of Next.js cannot quietly leave a key behind.
- `node keys.mjs start`, the image's command, writes new random keys to `/tmp/polluxkart-web/`, readable by its own user only, sets `NEXT_SERVER_ACTIONS_ENCRYPTION_KEY` unless the server gives one, and starts the server.

So the files of the image belong to the administrator, and the website cannot change them.
It writes only its keys, into `/tmp`.

## The website's image

- **Standalone output** (`output: 'standalone'` in `next.config.ts`): `next build` also writes the server with only the files that it needs.
The image holds that, the files for browsers, and `keys.mjs`. It went from 1.03 GB to 438 MB.
- No library is installed a second time for the image, so the build is quicker too.
- The settings `HOSTNAME=0.0.0.0` and `PORT=3000`, because the server of standalone output listens only at the container's own name otherwise, and the health check asks `127.0.0.1`.
- `NEXT_TELEMETRY_DISABLED=1`, so that Next.js sends no numbers about our builds to its makers.
- `next start` still works on such a build, with a warning, and the website's own tests use it.
- `web/tests/image.test.ts` refuses `NEXT_PUBLIC_` anywhere in `web/src`, `next.config.ts` and `keys.mjs`, an `env` in `next.config.ts`, any `ARG` in the Dockerfile, and any `ENV` but the four above.

## The API's image

As in #77: built with the Maven wrapper, running on the Java runtime alone as user 10001, in Spring Boot's layers, with `migrate` as the one-shot command for the database.
`migrate` connects as `pk_migrator`, and the running API as `pk_app`, which cannot change tables ([decisions.md](../../platform/decisions.md), "Database changes and the two database roles").
New here: the last stage is named `runtime` and takes the system's published repairs.

## Holes in the system packages

The owner's third question on #86 asked whether such a hole stops a deploy.
It was not very important in the sense of the owner's rule, so it took the recommended option, as for the code's own libraries ([security.md](../../platform/security.md), "Dependencies and scanning"): yes.

The first scan, on 2026-12-22, found 14 high or critical holes in the API's image and 30 in the website's.
Only 8, all in the API's base, Ubuntu 26.04, had a repair for that release, among them OpenSSL and Perl: Ubuntu had published them, and the base had not taken them yet.
The other 36 have no repair yet, so no rebuild can close them.
Stopping on those would stop every deploy, with nothing that anybody could do.

So:

- **Both images take the published repairs while they build:** `apt-get upgrade` in the stage `runtime`, which `make images` builds anew for each release.
- **`make images` refuses an image with a hole of 7 or more that has a repair for the image's own release** of its system, and says which.
A repair for another release cannot be installed, and Debian and Ubuntu name many, so only the release in the package's own address (`distro=` in its purl) counts.
- **Holes without a repair, and holes without a score yet, are listed** with each release, and stop nothing.
- **`make ci` does not ask osv-scanner about the images.** A new hole in a base, published on a Tuesday, would otherwise stop every pull request that day, while it matters for what goes to a server.
The backend's and the website's own libraries are still checked in `make ci`, as before.

## The lint

`hadolint api/Dockerfile web/Dockerfile` is the check `dockerfile-lint` in `make ci`, with `.hadolint.yaml`:

- every rule counts, also those of style;
- bases only from Docker Hub, where the official images of Java and Node.js are kept;
- a line that breaks a rule on purpose says why just above it, with `# hadolint ignore=<rule>`. Two do: `unzip` without a version in the API's build stage, which never reaches a server, and pnpm, whose version is pinned in `package.json`.

`make doctor` asks for hadolint 2.17.0 or newer (`brew install hadolint`).

## The shop starts from these images

`infra/compose/compose.yml` names its images, `${POLLUXKART_API_IMAGE}` and `${POLLUXKART_WEB_IMAGE}`, by default the names that Docker Compose gave them before.
shop-tests (`infra/compose/test_stack.py`) builds both with `images.py`, which checks them, and starts the shop with `--no-build`.
It then starts a second website from the same image with staging's settings and one with production's, and a second API with production's, next to the shop, and checks that each reads its own.

## Edge cases

| Situation | What happens |
|---|---|
| A file differs from the commit at `make images` | It stops before building, and names the files |
| A `.env` file in `web/` | git ignores it, so Docker never gets it |
| A key file that git does not ignore, such as `api/deploy.pem` | The build stops before Docker gets anything, and names the file |
| A secret in a layer that a later layer deletes | Found, because each layer is read on its own |
| A new version of Next.js writes its keys elsewhere | `keys.mjs forget` fails the build, and gitleaks would name the file too |
| The website started with `node server.js` instead of `keys.mjs start` | It stops at once: its preview file points to `/tmp`, where nothing is yet |
| Two starts of one image | Two different sets of keys. One server runs one website, so nothing needs to share them |
| osv-scanner cannot reach its database | `make images` stops and says so |
| A high hole with a repair that the newest base and the upgrade still lack | `make images` stops. It is the case to look at by hand |
| `POLLUXKART_IMAGES` names images that do not exist | `make up` starts nothing, and says that `make images` builds them |
| The build log of the website shows 30 errors "Failed to parse URL from /api/v1/..." | Older than this ticket, and the same without standalone output: Next.js tries the pages before the layout's `connection()` makes them wait for a visitor, and throws the result away. The address is relative while building, so no request leaves. Docker Compose hid the log before. Calling `connection()` first in `ShopFrame` and in the admin pages would quiet it |

## What is cut

- The registry, sending images to it, how many old releases it keeps, and whether images are also public: the owner's first two questions on #86, which belong to Terraform (#83, #84), and stay open there.
- Images for Intel or AMD processors.
- A Java runtime made smaller with `jlink`. The API's image is 806 MB, of which the system's repairs are about 140 MB, and only its last layers change between releases.
- A file system that the containers cannot write at all. The website writes only to `/tmp`, so #87 can give it a read-only one with `/tmp` in memory.

## What #87 (the deploy script) takes from here

- `make images` on this laptop, then send both images by their commit id. Never rebuild an image on a server, and never send one that `make images` did not let go.
- `python3 tools/images/images.py check <api image> <web image> --revision <commit id>` checks two images again, for example after they were fetched back from the registry.
- The `migrate` command of the API's image with `POLLUXKART_DATABASE_MIGRATOR_PASSWORD`, before the new API starts with `POLLUXKART_DATABASE_APP_PASSWORD` only.
- The website needs `/tmp` to be writable. `NEXT_SERVER_ACTIONS_ENCRYPTION_KEY` may be given, and is needed only if two websites ever run side by side.
- A memory limit for each container. Java takes a quarter of the container's memory for its heap by itself; `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75` gives it more.

## Decisions

Delegated choices, 2026-12-22, in [decisions.md](../../platform/decisions.md), "The images for the servers".
