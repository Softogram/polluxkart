import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import type { Page } from '@playwright/test'
import { COMMANDS } from './authenticator'
import { put, remove } from './shopper'

/**
 * Made up: 10 pincodes that India Post does not use, in Uttar Pradesh, Ladakh, Goa and two more, with
 * points that are no real places. 999001 is in a city of Uttar Pradesh, 999021 in Goa, 999011 in Ladakh.
 * A circle of 15 km around 26.8, 80.9 covers 999001 (3 km away) and 999002 (12 km), but not 999003
 * (45 km). 999042 has no point.
 */
export const SAMPLE = fileURLToPath(
  new URL('../../infra/compose/sample-pincodes.csv', import.meta.url),
)
export const AREAS = '/api/v1/admin/inventory/delivery-areas'

/** What an area covers, before a test names its part. */
export const NOTHING = { states: [], districts: [], pincodes: [], circles: [] }

interface Listed {
  id: string
  name: string
  everywhereElse: boolean
  version: number
}

/** Runs `make pincodes` with the made-up file against the shop that the tests use, and gives what it said. */
export const importSample = () =>
  execFileSync('python3', [COMMANDS, 'pincodes', SAMPLE], {
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'pipe'],
  })

export const areasOf = async (admin: Page) =>
  ((await (await admin.request.get(AREAS)).json()) as { items: Listed[] }).items

/** Everywhere else, with this promise. The browser must be an admin's. */
export async function setEverywhereElse(admin: Page, promise: object) {
  const rest = (await areasOf(admin)).find((area) => area.everywhereElse)!
  await put(admin, `${AREAS}/${rest.id}?version=${rest.version}`, {
    name: 'Everywhere else',
    parts: NOTHING,
    cashOnDelivery: false,
    ...promise,
  })
}

/** Only Everywhere else, with this promise. The areas are the shop's, so a test puts them back at its end. */
export async function onlyEverywhereElse(admin: Page, promise: object) {
  for (const area of await areasOf(admin)) {
    if (!area.everywhereElse) await remove(admin, `${AREAS}/${area.id}?version=${area.version}`)
  }
  await setEverywhereElse(admin, promise)
}

/** As a new shop has it: Everywhere else alone, and not decided. */
export const startAfresh = (admin: Page) => onlyEverywhereElse(admin, { rule: 'NOT_DECIDED' })
