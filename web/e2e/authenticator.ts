import { execFileSync } from 'node:child_process'
import { createHmac } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import type { Page } from '@playwright/test'
import { becomeShopper, PASSWORD, post } from './shopper'

/** What `make admin` and `make pincodes` run. */
export const COMMANDS = fileURLToPath(new URL('../../infra/compose/commands.py', import.meta.url))

/** Runs `make admin` against the shop that the tests use. It takes some seconds. */
export function makeAdmin(email: string) {
  execFileSync('python3', [COMMANDS, 'admin', email], { stdio: ['ignore', 'pipe', 'pipe'] })
}

/** Signs this browser in as an admin who has entered a code, without the pages. Returns the email address. */
export async function becomeAdmin(page: Page): Promise<string> {
  const email = await becomeShopper(page)
  // This signs them out.
  makeAdmin(email)
  await post(page, '/api/v1/auth/login', { email, password: PASSWORD })
  const { key } = (await (await post(page, '/api/v1/me/authenticator')).json()) as { key: string }
  await post(page, '/api/v1/auth/code', { code: codeOf(key) })
  return email
}

/** What an authenticator app shows for this key, now or some seconds later (RFC 6238). */
export function codeOf(key: string, later = 0): string {
  const bits = [...key.replaceAll(' ', '')]
    .map((letter) => 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(letter))
    .map((value) => value.toString(2).padStart(5, '0'))
    .join('')
  const bytes = bits.match(/.{8}/g)!.map((byte) => parseInt(byte, 2))
  const step = Buffer.alloc(8)
  step.writeBigUInt64BE(BigInt(Math.floor((Date.now() / 1000 + later) / 30)))
  const hash = createHmac('sha1', Buffer.from(bytes)).update(step).digest()
  const number = hash.readUInt32BE(hash.at(-1)! & 0xf) & 0x7fffffff
  return String(number % 1_000_000).padStart(6, '0')
}
