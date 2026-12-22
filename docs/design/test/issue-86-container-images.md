# Test plan: E06-04 The images of the API and the website, for the servers

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22).**
Ticket: #86 (E06-04).
Design: [../low-level/issue-86-container-images.md](../low-level/issue-86-container-images.md)

## Words used below

- **Image, layer, base, build context, tag:** as in the design.
- **Stand-in for Docker:** `FakeDocker` in `tools/images/test_images.py`, which answers Docker's and osv-scanner's commands from what the test gives it. git and gitleaks are the real ones.
- **A saved image:** what `docker image save` writes: a list of the layers and one tar file for each.
- **shop-tests:** the last check of `make ci`, which starts the whole shop in containers and uses it in real browsers.
- **Planted mistake:** a small wrong change, made on purpose, to see that a test notices it.

## What Docker gets (`make ci-tooling`, images-tests)

`ContextTest`, each in a small repository of its own, made by the test.

| Id | Case | Expected |
|---|---|---|
| T1.1 | A `.env` that git ignores, a `node_modules`, a new file and a deleted one in `api/` | Docker gets `Dockerfile`, the new file and `mvnw`, and nothing else |
| T1.2 | Owners, times and modes in the tar file | One owner, the time of the commit, 755 for `mvnw` and 644 for the rest; two builds send the same bytes |
| T1.3 | A private key as `api/src/deploy.pem` that git does not ignore | The build stops and names the file, and the message holds nothing of the key |
| T1.4 | `web/` without its Dockerfile | Refused |
| T1.5 | Names of secrets: `.env`, `.env.production`, `.env.local`, `id_ed25519`, `.npmrc`, `.aws/credentials`, `.docker/config.json`, `.m2/settings.xml`; keys: `.pem`, `.key`, `.p12`, `.jks`, a `.git` folder | Each is named |
| T1.6 | `.env.example`, `mvnw`, `keys.ts`, `env.ts`, `KeyRing.java`, `environment.md` | None is named |

## The names and the commit (`make ci-tooling`, images-tests)

`ReleaseTest`.

| Id | Case | Expected |
|---|---|---|
| T2.1 | `make images` on a clean commit | Two builds, `polluxkart-api:<commit id>` then `polluxkart-web:<commit id>`, each for `linux/arm64`, with the label of the commit, `--pull` and `--no-cache-filter runtime`, the context on standard input, `mvnw` in the first and `src/page.tsx` in the second |
| T2.2 | A changed file, a new file, a deleted file | Each stops `make images` before Docker is asked anything, with "must hold exactly that commit" |
| T2.3 | The first build fails | It stops, the second is not built, and nothing is checked |
| T2.4 | An image without `USER` | Refused, "may not go to a server", the administrator named |
| T2.5 | Good images | "is ready, for linux/arm64" for each |
| T2.6 | A build for tests with a changed file | The name given, the label `<commit id>-changed`, no `--pull`, no `--no-cache-filter`, and osv-scanner is not asked |
| T2.7 | A release whose image has a high hole with a repair for its own release | Refused, the package, its version, its score, the link and the repaired version named, and both images were asked about |
| T2.8 | A release whose image has a high hole repaired only for another release | It goes, and the hole is listed among those that nobody has repaired yet |

## What is checked in each image (`make ci-tooling`, images-tests)

`SettingsTest`, `HistoryTest`, `LayersTest` and `CheckTest`.
`CheckTest` runs the real gitleaks over what the stand-in for Docker gives.

| Id | Case | Expected |
|---|---|---|
| T3.1 | Each wrong thing alone: for AMD processors, user `root`, user `0:0`, no user, no health check, a label of another commit, `NEXT_PUBLIC_RAZORPAY_KEY_ID`, `REVALIDATE_SECRET`, `POLLUXKART_DATABASE_APP_PASSWORD`, `POLLUXKART_NOTIFICATION_CONTENT_KEY` | Exactly one problem each, which names it |
| T3.2 | `JAVA_HOME`, `KEYBOARD`, `MONKEY`, `NODE_ENV` | No problem |
| T3.3 | Steps that set `NEXT_PUBLIC_MEDIA`, hold a made-up secret in an `ARG`, copy `deploy.pem`, `.env.production` or `id_rsa` | Each is named |
| T3.4 | Ordinary steps: copying `.next`, `pnpm build`, `USER 10001`, `NODE_ENV` | No problem |
| T3.5 | A made-up secret in a file of layer 1 that layer 2 deletes | Found in layer 1 |
| T3.6 | `/etc/ssl/certs/public.pem`, `/usr/lib/test.key` and npm's `.npmrc` under `/usr/local/lib` | Not named; `/root/.npmrc`, `web/.env.production`, `/home/node/.aws/credentials` and `web/node_modules/x/server.key` are, in a compressed layer too |
| T3.7 | Which files are unpacked | Only those of the image's own folder |
| T3.8 | A layer that is not a tar file | The check stops |
| T3.9 | A private key in a file that a later layer deletes | gitleaks names the rule, the layer and the file, never the key |
| T3.10 | A made-up secret of the local shop in a chunk of `.next` | Named |
| T3.11 | A `NEXT_PUBLIC_` setting and a step that copies a `.pem`, together | Two problems |
| T3.12 | No `WORKDIR`; an image that does not exist | Each refused, and said |
| T3.13 | The made-up secrets come from `compose.yml` and both `.env.example` | They include `only-for-your-own-machine-0123456789` and `rzp_test_StandInOnly000`, and no reference such as `*app-password` and no address |

## Holes in the system packages (`make ci-tooling`, images-tests)

`HolesTest`, with reports shaped as osv-scanner 2.8 writes them.

| Id | Case | Expected |
|---|---|---|
| T4.1 | OpenSSL, 8.1, repaired for `noble` and for `resolute`, in an image of `resolute` | Refused, with the repair of `resolute` only |
| T4.2 | glibc, 9.8, repaired for `noble` only | Listed as waiting for a repair |
| T4.3 | Scores 7.0, 6.9 and 10.0 with a repair | 7.0 and 10.0 refused, 6.9 neither refused nor listed |
| T4.4 | A hole without a score, with a repair | Listed, not refused |
| T4.5 | A Go library without a release of a system, repaired in its ecosystem | Refused |
| T4.6 | osv-scanner cannot reach its database | Refused, with its words |

## Nothing is baked into the website (`make ci-web`)

`web/tests/image.test.ts` and `web/tests/keys.test.ts`, on a made-up `.next` folder of the shape that Next.js 16 writes.

| Id | Case | Expected |
|---|---|---|
| T5.1 | `NEXT_PUBLIC_` in `web/src`, `next.config.ts` and `keys.mjs` | Nowhere |
| T5.2 | `env` in `next.config.ts` | None |
| T5.3 | `output` | `standalone` |
| T5.4 | `ARG` and `ENV` in `web/Dockerfile` | No `ARG`; `ENV` only `HOSTNAME`, `NEXT_TELEMETRY_DISABLED` twice, `NODE_ENV` and `PORT` |
| T5.5 | `forget` on a build with keys in five files and a cache | No key in any file, no cache, the other files unchanged |
| T5.6 | The two files that need keys | Links to `/tmp/polluxkart-web/...` of the test; the manifest without keys is kept, with its routes |
| T5.7 | A build that does not look as `keys.mjs` knows | It stops: "Has Next.js changed?" |
| T5.8 | A key in a file that `keys.mjs` does not know | It stops and names the file |
| T5.9 | A start | The same new keys in both files, of the right lengths, a new key of Server Actions of 32 bytes, nothing of the build |
| T5.10 | Two starts | Different keys |
| T5.11 | A start with `NEXT_SERVER_ACTIONS_ENCRYPTION_KEY` given | That one is kept |
| T5.12 | The rights on the folder and the files | 700 and 600 |

## `make up` from the images (`make ci-e2e`)

`infra/compose/test_commands.py`.

| Id | Case | Expected |
|---|---|---|
| T6.1 | `POLLUXKART_IMAGES=<commit id> make up` with both images there | `up --no-build --wait`, with both names given to Docker Compose |
| T6.2 | One of them missing | Nothing starts, and it says that `make images` builds them |
| T6.3 | `make admin` with and without `POLLUXKART_IMAGES` | The same image as the shop's |

## The real images, and the shop on them (`make ci-e2e`, shop-tests)

`infra/compose/test_stack.py` builds both with `images.py`, which reads every layer and runs gitleaks over the real images, then starts the shop from them with `--no-build`, and runs every test that was there before, the browser tests too.

| Id | Case | Expected |
|---|---|---|
| T7.1 | Building and checking the real images | Both "ready, for linux/arm64"; the shop starts from them |
| T7.2 | A second website from the same image with staging's address and pictures, then one with production's | Each healthy; robots.txt forbids everything on staging and names the sitemap of polluxkart.com in production; each policy for scripts names its own address of pictures |
| T7.3 | The keys of the shop's website and of those two | Three different sets |
| T7.4 | A second API from the same image with production's address and pictures | Healthy, next to the shop, on its database |
| T7.5 | The same with `http://polluxkart.com` | It stops at once, and its log says "POLLUXKART_SITE_PUBLIC_URL must look like https://example.com" |
| T7.6 | Who runs the programs | Not the administrator, as before (#77) |

## Tried by hand (2026-12-22)

- `make images` on a commit: both built for ARM from the newest bases, both ready, and the scan of the system packages.
- `make images` with a file that is not committed: refused, and named.
- `POLLUXKART_IMAGES=<commit id> make up`: the shop started from those two images.
- The website of the image: healthy with no API, robots.txt of production, the address of pictures in its policy, its keys in `/tmp/polluxkart-web` readable by its own user only, and its own folder not writable.

## Seen failing

Each mistake below was planted alone, on 2026-12-22, and the file put back afterwards.
Every one was noticed, and the run without a mistake passed.

**In the unit tests (50 mistakes),** with a script that changes one line, runs the tests that should notice, and puts the line back:

| Mistake | Noticed by |
|---|---|
| Docker gets the files that git ignores | T1.1 |
| No file is a secret by its name; `.env` or `.pem` left out of the names | T1.3, T1.5, T3.3, T3.6 |
| Every file 644, or each file with its own time | T1.2 |
| Changes do not stop `make images` | T2.2 |
| The short commit id; images for Intel and AMD; a release without `--pull` or without `--no-cache-filter runtime` | T2.1, T2.7 |
| The administrator allowed; no health check allowed; any label allowed; `NEXT_PUBLIC_` allowed; names with `KEY` allowed | T2.4, T3.1, T3.11 |
| Copied keys or made-up secrets in the steps allowed | T3.3, T3.11 |
| Only the last layer read | T3.5, T3.9 |
| Home folders not counted, or files of the system counted as ours | T3.6 |
| Every file unpacked | T3.7 |
| The contents not searched; gitleaks not heard | T3.5, T3.9, T3.10 |
| References such as `*app-password` taken as made-up secrets | T3.13 |
| A repair of any release counted; high from 9; a hole without a score stopping it; osv-scanner that cannot look taken as "nothing found"; no scan at a release; holes with a repair not stopping it | T4.1 to T4.6, T2.7, T2.8 |
| A refused image called ready | T2.4 |
| No mark for changed files | T2.6 |
| `make up` building even with images; starting without the images; `make admin` with its own image | T6.1 to T6.3 |
| `keys.mjs`: the cache kept; the key of Server Actions kept; no proof that none is left; no links to `/tmp`; the same keys at each start; the server's own key replaced; keys readable by anybody; the routes lost; no check of the shape | T5.5 to T5.12 |
| No standalone output; a secret or an `ARG` in the Dockerfile; `NEXT_PUBLIC_MEDIA_ADDRESS` in `proxy.ts`; `env` in `next.config.ts` | T5.1 to T5.4 |

**In hadolint (`dockerfile-lint`):**

| Mistake in `web/Dockerfile` | What hadolint said |
|---|---|
| `FROM node` without a version | DL3006, "Always tag the version of an image explicitly" |
| A base from `ghcr.io` | DL3026, "Use only an allowed registry" |
| `USER root` | DL3002, "Last USER should not be root" |
| The reason above `npm install --global` taken out with its `ignore` | DL3016, "Pin versions in npm" |
| The apt lists left in the image | DL3009 |

**In real images of the website,** built by `images.py` and checked as `make ci` checks them:

| Mistake | What happened |
|---|---|
| `node keys.mjs forget` taken out of the Dockerfile | Refused: gitleaks named the five places of Next.js's keys, such as `.next/server/preview-props.json:3` |
| `USER 10001` taken out | Refused: "it runs as the administrator of its container" |
| A made-up secret of the local shop written into a file of the image | Refused: "web/settings.txt holds a made-up secret of the local shop" |
| `await connection()` taken out of the layout, so Next.js makes pages while it builds | The build itself failed: the page of addresses asked the API for `/api/v1/categories` during `pnpm build` |

The first try of the real images planted two mistakes wrongly, which said nothing about the checks: taking out the line of `forget` left its `\` behind, which joined the next `FROM` to the stage `build`, and the pattern of the made-up secret did not stand in the Dockerfile.
Both were planted again correctly.

**The first full check failed on T7.5, a mistake in the test:** it looked for the setting's name inside the program, `polluxkart.site.public-url`, while the API names it as whoever deploys sets it, `POLLUXKART_SITE_PUBLIC_URL`.
The API did stop at once, as it should. The test now looks for the API's own sentence.

**One finding outside the repository:** the helper that frees Docker's disk after each check on this laptop knew the last stage of the Dockerfiles only as `stage-1`.
With the stage named `runtime`, it left about 1 GB of each build behind, because Docker keeps a step while a later one built on it remains.
It knows the new name now.
