# E04-01 Next.js app scaffold

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/`. Waiting for review.**
Ticket: #69 (E04-01), part of epic #14.
Test plan: [../test/issue-69-nextjs-scaffold.md](../test/issue-69-nextjs-scaffold.md)

## Words used below

- **Next.js:** a framework on top of React that builds pages on the server.
- **Route group:** a folder in brackets that keeps pages together, and is not part of the address.
- **pnpm:** the program that installs JavaScript libraries.
- **Lockfile:** the exact version of every library, so that every machine installs the same.

## What was already decided

- Next.js with TypeScript, built on the server, with admin in the same app (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Colours, fonts and theme stay as they are (owner decision, 2026-09-13).

## The change

`web/` is an app that builds, starts and answers on one address for each group of pages.
The table of addresses is in `web/README.md`.

### One page per group, and not one per address

An empty page at `/checkout` would answer "found" for something that does not exist.
So each group has one page, which shows where its pages belong. All other addresses answer "not found" until their ticket builds them.

### pnpm brings Node.js

`package.json` names the version of Node.js, and pnpm fetches it for this folder only.
Every machine then runs the same one, nobody has to switch, and the lockfile holds its checksum.
Dependabot (the GitHub service that proposes updates) does not see this version, so a person raises it.

### What the type check catches

- A value whose type is unknown, and an entry of a list that may be missing.
- A link to an address that does not exist.
- **Not yet:** the word `any` written out, which switches the check off for one value. TypeScript itself allows it, and the lint rules refuse it (E04-08).

### Left out on purpose

- Any colour or font. `globals.css` only loads Tailwind, the tool that turns class names into styles.
- Files for coding agents. While you work, Next.js would write one that tells agents to follow the upgrade messages it prints. This repository has its own instructions, so two settings in `next.config.ts` switch that off.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The API is not running during a build | The build works, because nothing asks the API |
| Someone uses npm instead of pnpm | It stops with a message about the version of Node.js, unless that is right by chance |
| Someone calls `/internal/revalidate` | "Not implemented" (501), and nothing else. The proxy will refuse it from outside (E05-01) |

## Questions on the ticket, and how they were settled

All four are delegated choices (2026-12-20), recorded in [decisions.md](../../platform/decisions.md), "The website's addresses, language and versions". The owner can change them.

1. **Node.js 24?** No, 26, the newest long-term version.
2. **Which addresses?** The short ones, free to change until the shop opens.
3. **Which language?** English only.
4. **Do old links lead anywhere?** No.
