# Test plan: E00-18 A change of the computer's network no longer fails a browser test

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24).**
Ticket: #370 (E00-18), part of epic #10.
Design: [../low-level/issue-370-network-change.md](../low-level/issue-370-network-change.md)

## What was run (2026-12-24)

| Flow | Result |
|---|---|
| 1, unit tests | 13 of 13 pass. The whole `pnpm test`: 1949 passed and 1 expected to fail |
| 2, the rule in a real browser | passed against this worktree's own shop: each of the 11 tries as its table says |
| 3, reproduced on purpose | a request and a whole page dropped with `net::ERR_NETWORK_CHANGED` in a real Chrome, and both passed on their second try; a 404 was refused its second try |
| 4, every browser test | in the full check of the pull request. Before it, the 24 tests of `shop.spec.ts` and `order-history.spec.ts` on the phone and the laptop, and the 4 of the speed test, passed with no second try |
| Planted mistakes | 23 of 23 noticed |

The first runs of flow 2 found two mistakes of this change, both fixed:

- `next build`, in the website's image, could not check the types of the new unit test, because the image leaves out what it reads.
The test is now left out too, and flow 1 checks that every such file is.
- One try took `_` as the first argument of a hook, which Playwright refuses before any test runs.
Flow 2 now also checks that the run of the tries reported no error of its own.

## Words used below

The design defines every term.
The ones that matter most here:

- **Try:** one run of a test. The first try has the number 0 and the second the number 1.
- **Refused:** a second try that the rule stopped before the test's own lines ran.
- **Stand-in:** a few lines of a test that say to Playwright what Chrome says when the network changes, because the Mac's network must not be changed.

## The acceptance criteria

1. The failure is reproduced on purpose, or its cause is shown another way: flow 3, and the design's "The cause".
2. With the fix, that case passes: flows 2 and 3.
A really failed request of the shop still fails a test: flows 2 and 3.

## Flow 1: the word, the record of Lighthouse and the files (unit tests)

`web/tests/second-try.test.ts`, in `make ci` as part of `pnpm test`.

| Case | Expected |
|---|---|
| `net::ERR_NETWORK_CHANGED` | earns a second try |
| `net::ERR_CONNECTION_RESET`, `net::ERR_CONNECTION_REFUSED`, `net::ERR_FAILED`, `net::ERR_ABORTED`, `net::ERR_INTERNET_DISCONNECTED`, the word with more after it, the word without `net::`, nothing | earns none |
| Lighthouse's record with two requests dropped that way, one reset and one finished | the addresses of the two, in order |
| A record whose failures all have other reasons, or are not whole | nothing |
| A drop of a request whose sending is not in the record | named by its number |
| The reporter, given a skipped first try and a failed second | writes `skipped` and `failed` where the second try reads them |
| The notes of two tests and of two tries | six different files in one folder |
| `web/playwright.config.ts` | `retries: 1`, no project with a number of its own, the reporter there |
| `web/e2e/tries/playwright.config.ts` | the same number of retries and the reporter |
| Every file of `web/e2e/` | none but `second-try.ts` takes `test` from Playwright, none sets `retries` |
| Every `*.spec.ts` and `*.try.ts` | takes `test` from `./shop` or `./second-try` |
| Every file that starts a Chrome of its own | passes on what it dropped; `speed.spec.ts` is one |
| Every file of `web/src/` and `web/tests/` that reads `e2e/` or `playwright.config.ts` | named in `web/.dockerignore`, as those two are, because `next build` checks the types of every file in the image |

## Flow 2: the rule in a real browser

`web/e2e/second-try.spec.ts` runs the tries of `web/e2e/tries/` with the settings of the shop's own tests, the laptop's Chrome and the shop of the full check, in a Playwright of their own.
It reads their JSON report: for each try, whether it passed, failed, did not run, or was refused before its own lines ran.

| Try | First try | Second try | Criterion |
|---|---|---|---|
| A page whose request Chrome dropped (the stand-in), then failed | failed | passed | 2, the case passes |
| A page that the network spoils in both tries | failed | failed | only one second try |
| A second person, in a browser context of their own, whose request Chrome dropped | failed | passed | every page of the worker's browser is watched |
| A page whose request the shop answered with 404 | failed, with the browser's own words about the status | refused | 2, a real failure still fails |
| A page that nobody answers (`net::ERR_CONNECTION_REFUSED`) | failed, with those words | refused | 2, another error of Chrome earns nothing |
| A group whose `beforeAll` lost a request and failed: the test that ran it | failed | passed | a drop in a setup |
| The same group: its other test | did not run | passed | the group runs again whole |
| A group whose `beforeAll` lost a request but went on: its test that passes | passed | none | |
| The same group: its test that fails for a reason of its own | failed | refused | a drop in another part excuses nothing |
| A group whose `beforeAll` failed for a reason of its own: the test that ran it | failed, with the setup's own words | refused | a setup that passes only sometimes still shows |
| The same group: its other test | did not run | passed | |

The second try of the first case must also say which address Chrome dropped.

Fixtures: the shop of the full check, for `/about` and for the 404.
The stand-in needs no shop.

## Flow 3: reproduced on purpose, with a real Chrome

`repro370.sh` in the operations folder, inside the laptop turn.
It is not part of this repository, because it pulls an image of Chrome for Linux that the full check does not need.

1. Three containers share one network namespace: Caddy speaking HTTPS and HTTP/2 as the shop's door does, a stand-in server behind it that answers `/slow` after 10 seconds, and Chrome (`chromedp/headless-shell`).
2. A test on the Mac connects to that Chrome, opens a page, and asks for `/slow`.
3. While the request is on its way, the namespace gains an address (`ip address add`), as the Mac's Wi-Fi card does when it gets a new IPv6 address.
4. Expected: Chrome drops the request with `net::ERR_NETWORK_CHANGED`, the first try fails, the rule notes it, and the second try passes.
5. The same for a whole page (`page.goto`), as in #133.
6. A request that the server refuses (404) fails both tries, the second refused.

**Run on 2026-12-24, with Chrome 160.0.8195.45 for Linux:**

| Step | What happened |
|---|---|
| 3 and 4, a request | address added at 00:47:12.181 UTC; `requestfailed` with `net::ERR_NETWORK_CHANGED`; the console line `Failed to load resource: net::ERR_NETWORK_CHANGED`; `fetch` failed at 00:47:12.227. The second try said that Chrome dropped `https://localhost/slow`, and passed in 10.4 seconds |
| 5, a page | `page.goto: net::ERR_NETWORK_CHANGED at https://localhost/slow`; the second try passed |
| 6, a 404 | the first try failed on the answer; the second was refused after 1 millisecond |

The first attempt to fetch the image of Chrome failed inside Docker's own storage, and the second fetched it.
The image and the containers were deleted afterwards.

## Flow 4: every browser test through the rule

The full check runs every browser test, the speed test and flow 2.
Expected: everything passes, and nothing is flaky unless the laptop's network changed during the run, which the output then names.

## Planted mistakes

Each mistake was put in by hand, one at a time, and the tests were run again.

| Mistake | Noticed by |
|---|---|
| `retries: 0` | flow 1, "is allowed once, and no more" |
| `retries: 2` | the same |
| A project with `retries` of its own | the same |
| `test.describe.configure({ retries: 2 })` in a browser test | flow 1, "is not allowed more often by any file of the tests" |
| No reporter in `playwright.config.ts` | flow 1, "knows how each try ended" |
| No reporter in the configuration of the tries | the same |
| Any word containing `NETWORK_CHANGED` counts | flow 1, "is earned only by the words of Chrome" |
| Any error counts | the same, three times |
| Every failure in Lighthouse's record counts | flow 1, "is each request that failed because the network changed" |
| Lighthouse's addresses lost | the same |
| One note for both tries | flow 1, "keeps the tries of two tests and of two tries apart" |
| The reporter writes `failed` for every ending | flow 1, "is written where the second try reads it" |
| The reporter writes every ending as that of the first try | the same |
| The speed test does not pass on what Lighthouse's Chrome dropped | flow 1, "also hears of what a Chrome that a test starts itself dropped" |
| `shop.spec.ts` takes `test` from Playwright | flow 1, twice |
| The unit test left in the website's image | flow 1, "leaves out every test of the browser tests" |
| Every failure gets a second try | flow 2 |
| A test that a failed setup skipped is refused | flow 2 |
| Every ending but a pass excuses a failure | flow 2 |
| No page of the worker's browser watched | flow 2 |
| Drops noted for the wrong try | flow 2 |
| The second try reads its own notes, not those of the first | flow 2 |
| The fixture `secondTry` not automatic, so it never runs | flow 2 |

## Not covered, and why

- **The Mac's own trigger,** a new address of its Wi-Fi card: changing the Mac's network cuts the connections of the owner and of the other sessions. Flow 3 shows the same Chrome code with Linux's report of addresses; the design shows the Mac's side from its code and its logs.
- **WebKit,** on the iPhone: it gets no second try, for the reason in the design.
- **Playwright's UI mode,** which keeps old notes: only a person watching uses it.
