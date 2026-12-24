# E00-18 A change of the computer's network no longer fails a browser test

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24).**
Ticket: #370 (E00-18), part of epic #10.
Test plan: [../test/issue-370-network-change.md](../test/issue-370-network-change.md)
Depends on: nothing.

## Words used below

- **Browser test:** a test in `web/e2e/` in which Playwright, a tool that drives a real browser, uses the whole shop as a person would.
- **Chromium:** the open source code of Chrome. The phone, the laptop and the speed test use it; the iPhone uses WebKit, the engine of Safari.
- **Network change:** the moment the computer's own addresses change, for example when the Wi-Fi joins again after a sleep, or the Mac gets a new IPv6 address (the newer, longer kind of internet address, which a Mac renews from time to time).
- **`net::ERR_NETWORK_CHANGED`:** what Chrome says of a request that it gave up for that reason.
- **HTTP/2:** the way a browser talks to the shop's door, Caddy, over HTTPS. Many requests share one connection, which Chrome calls a session.
- **Retry, or second try:** Playwright runs a test that failed once more. A test that passes only on its second try is called **flaky**.
- **Fixture:** a piece of setup that Playwright gives a test and takes down after it, such as its page.
- **`beforeAll`:** setup that runs once for all the tests of a file.
- **Container and network namespace:** a container is a program that Docker runs apart from the rest of the computer. Its network namespace is its own set of network cards and addresses, which no program outside it sees or shares.

## What was already decided

- **"Flaky tests get fixed, not retried"** stands in [testing.md](../../platform/testing.md) as rule 3, with zero retries, and in the testing skill.
It is written down as proposed (2026-09-13); no owner decision on retries is recorded in [decisions.md](../../platform/decisions.md).
- **The ticket refuses a general retry,** because it would hide every other flaky test, and it names "a second try for exactly this error and no other" as one way to find out.
- **The hand-off of 2026-12-24 adds two rules:** the error must not simply be dropped from the check, because a really failed request must still fail a test; and the Mac's network settings must not be changed to reproduce it, because that cuts the connections of the owner and of the other sessions.
- **One headless browser at a time** on this laptop (the owner's rule 12).

## What happened

- **2026-12-24, full check of #368:** `e2e/order-history.spec.ts` on the phone failed.
Chrome wrote `net::ERR_NETWORK_CHANGED` for `/api/v1/cart` and `/api/v1/auth/session` at 21:17:39.981 UTC, and the test's check that the console holds no error failed.
324 other tests passed.
- **2026-12-22, full check of #133:** `e2e/consents.spec.ts` on the laptop failed with `page.goto: net::ERR_NETWORK_CHANGED`.

A full check takes about 45 minutes, so each drop cost that much.

## The cause

### What the computer did

- **The case of #368.** The Mac's system log (`log show`) has, within one second: the Wi-Fi associating again, the kernel receiving an IPv6 address at 02:47:39.961 IST, and `configd`, the program that keeps the Mac's network settings, publishing the new IPv6 settings of the Wi-Fi card at 02:47:39.964.
Chrome's two requests failed at 02:47:39.981 IST, which is 21:17:39.981 UTC: 17 milliseconds later.
- **The case of #133.** The power log (`pmset -g log`) has the Mac going to sleep at 14:43:56 on 2026-12-22, with 1% of its battery left, and waking at 15:57:58 on mains power.
The test that was running when it fell asleep, `consents.spec.ts:36`, took 1.2 hours.
The next one, `consents.spec.ts:78`, failed at its first `page.goto`, as the Wi-Fi joined again after the wake.
The Mac no longer keeps the network log of that day, so the moment of the change itself cannot be read for this case.

The addresses themselves are not written here: they belong to the owner's network.

### What Chrome does then

Read in Chromium 161.0.8219.4, the Chrome of Playwright 1.66.1 (`chromium_headless_shell-1260`):

1. **Chrome watches the Mac's network.** `net/base/network_change_notifier_apple.mm`, lines 508 to 585, listens to the Mac's store of network settings for the IPv4 and IPv6 settings and the list of network cards.
When one changes, it tells the rest of Chrome that the addresses changed.
2. **Then it closes every HTTP/2 session, also those to `localhost`.** `net/spdy/spdy_session_pool.cc`, lines 532 to 547, closes them with `ERR_NETWORK_CHANGED`, and every request on its way on them fails with it.
Only on Android, Windows and iOS does Chrome let the requests on their way finish first (`net/http/http_network_session.h`, lines 93 to 103).
3. **It also fails the connections that are still being opened.** `net/socket/transport_client_socket_pool.cc`, lines 1195 to 1219, empties the pool of connections with the same error.
A `page.goto`, as in #133, fails by step 2 or by step 3, whichever its request had reached.
4. **No switch turns this off.** The setting that ignores changes, `ignore_ip_address_changes` (`net/http/http_network_session.h`, lines 155 to 162), is set only by Chrome's own code, for a session tied to one network.
Neither `services/network/public/cpp/network_switches.cc` nor `content/public/common/content_switches.cc` has a switch for it, and the stand-in watcher that never reports a change exists only for Chrome's own tests.
5. **Only Chrome itself makes this error.** A search of Chromium's code for it gave 79 matches.
Every place that makes it is in Chrome's own network code: the pools, the HTTP/2 and QUIC sessions, the name lookup and the watcher of TLS settings.
No answer of a server can produce it.

The shop's door speaks HTTPS with HTTP/2 on the laptop too (`infra/compose/Caddyfile`), so all the requests of a page share one session, and all of them fail together, as the two of #368 did.

### Reproduced on purpose

`repro370.sh` in the operations folder (not part of this repository) ran a real Chrome in a container, `chromedp/headless-shell`, and gave its network namespace a new address while a request was on its way.
The Mac's own network was not touched.

On 2026-12-24, with Chrome 160.0.8195.45 for Linux:

- The namespace gained an address at 00:47:12.181 UTC, and the page's `fetch` failed at 00:47:12.227, 46 milliseconds later.
Playwright heard `net::ERR_NETWORK_CHANGED` for the request, and the console held `Failed to load resource: net::ERR_NETWORK_CHANGED`, the line of #368.
- A `page.goto` failed the same way: `page.goto: net::ERR_NETWORK_CHANGED`, the words of #133.
- With the rule, both tests got their second try, which passed.
- A request that the server answered with 404 failed its first try, and its second was refused at once.

The details are in the test plan, flow 3.

**Not reproduced: the Mac's own trigger.**
In the container, Chrome hears of the change through Linux's report of addresses, not through the Mac's store of settings.
That the Mac's watcher reports a new IPv6 address of the Wi-Fi as a change is shown by its code (step 1) and by the 17 milliseconds of #368, not by an experiment.

## The options

1. **Tell Chrome not to watch.** No switch exists (step 4).
2. **Turn HTTP/2 off in the tests (`--disable-http2`).** A request on its way would keep its connection, but a connection being opened would still fail (step 3).
And the tests would no longer use the shop as shoppers do, over HTTP/2.
3. **Run the browsers in a Linux container, where the Mac's Wi-Fi does not reach them.** Their WebKit would no longer be Safari's, every full check would need a large image on Docker's disk and more heat, and a change of the container's own network would still fail a test.
4. **Send the browser's requests through Playwright's own HTTP client**, which does not watch the network.
That changes cookies, streaming and timing, which are what the tests check.
5. **Leave the error out of the check of the console.** Refused by the hand-off: the `page.goto` of #133 would still fail, and a real failure would pass unseen.
6. **A second try for every failed test,** perhaps with a report that names flaky tests.
Refused by the ticket: it hides every other flaky test.
7. **Chosen: one second try, only for a test during which Chrome dropped a request with exactly `net::ERR_NETWORK_CHANGED`.**
Every other failure still fails at once.
It is a delegated choice ([decisions.md](../../platform/decisions.md), "A browser test gets a second try only when the computer's network changed").

## The change

| File | What it does |
|---|---|
| `web/playwright.config.ts` | `retries: 1`, with a note that `web/e2e/second-try.ts` refuses it to every other failure, and the reporter below. |
| `web/e2e/second-try.ts` | Watches every page of the worker's browser. When Chrome drops a request with exactly that error, it notes the address for the test that runs, in a file of that try in `test-results/network-changes/`, and as an annotation of the test. Its fixture `secondTry` lets a second try begin only when the first try has such a note, or did not run at all. Otherwise the second try fails at once, before `beforeEach` and before the test's own lines, with a message that says why. |
| `web/e2e/second-try-reporter.ts` | A reporter, the part of Playwright that hears how each try ended. It writes that down next to the notes, because only Playwright's runner knows a try that never ran. |
| `web/e2e/network-change.ts` | The exact word of Chrome, where the notes lie, and the reading of Lighthouse's record of what Chrome told it, for the speed test. |
| `web/e2e/shop.ts` | Its `test` builds on the one of `second-try.ts`, so every test that has a page gets the rule. |
| `web/e2e/shop.spec.ts` | Takes `test` from `second-try.ts`, because it tests `shop.ts` itself. |
| `web/e2e/speed.spec.ts` | Lighthouse starts a Chrome of its own, which the worker's watch does not see. After each run, what that Chrome dropped is noted. |
| `web/tests/second-try.test.ts` | Unit tests of the word, of the reading of Lighthouse's record and of the reporter, and checks of the files: one retry and nowhere more, the reporter in both configurations, every browser test through `shop.ts` or `second-try.ts`, and every Chrome that a test starts itself heard. |
| `web/e2e/second-try.spec.ts`, `web/e2e/tries/` | A browser test of the rule: it runs the tries in a Playwright of their own and reads which got a second try. |
| `web/.dockerignore` | Leaves `tests/second-try.test.ts` out of the website's image, as it already leaves out `e2e/` and `playwright.config.ts`, which that test reads. Without that line `next build` cannot check its types. |

### Three details

- **A failed `beforeAll`.** When the setup of a group of tests fails, Playwright fails the test that ran it and calls the group's other tests skipped.
Then it tries them all again, in a new worker, where the setup runs once more.
A drop during the setup is noted for the test that ran it, so that test is judged as any other.
The tests that were skipped did not run at all, so their second try is their first, and they may run: if the setup failed for another reason, the test that ran it fails and shows it.
The reporter is what tells a skipped try from a failed one.
- **The notes are files.** The second try runs in a new worker process, because Playwright starts a new one after a failure, so a note in memory would be gone.
Playwright empties `test-results/` when a run begins, so a note never outlives its run.
Playwright's UI mode keeps the folder; a person watching there might see a second try that an old note allowed.
A run with another reporter given on the command line writes no ending, and then a skipped test is refused its second try: the rule fails closed.
- **A second try is safe to run.** Each test makes its own shopper and data through the shop (the testing skill), so the second try does not meet what the first left behind.

### What a second try looks like

The list of results calls the test flaky, the annotation `network changed` names the addresses that Chrome dropped, and the second try prints why it runs.
The trace of the first try is kept, as for every failure.

### Limits

- **Only Chrome.** WebKit, on the iPhone, has no word that means only this: its message for a lost connection is the same when a server hangs up.
So an iPhone test gets no second try.
Neither case of this ticket was on WebKit.
- **A second change during the second try fails the test,** and so does a change during the one real run of a test that a failed setup skipped first.
- **A test that also has a fault of its own, in the same try as a change of network, gets its second try too.**
A real fault fails the second try as well and shows.
Only a fault that comes and goes, in the same test and in the same minute as a change of network, can pass unseen, and the result still calls it flaky.

## Not done here

- Nothing on the Mac or its network settings changed.
- WebKit, for the reason above.
