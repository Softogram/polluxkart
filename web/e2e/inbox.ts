import { expect } from '@playwright/test'

const INBOX = process.env.POLLUXKART_MAIL ?? 'http://localhost:8025'

interface Email {
  Subject: string
  Text: string
  HTML: string
}

/** An address that no other test uses, so that tests never read each other's emails. */
export const newAddress = () => `shopper-${crypto.randomUUID()}@example.com`

/** Waits for the emails to one address and reads them in the fake inbox, the newest first. */
export async function emailsTo(address: string, howMany = 1): Promise<Email[]> {
  const search = `${INBOX}/api/v1/search?query=${encodeURIComponent(`to:"${address}"`)}`
  let found: { ID: string }[] = []
  // The shop sends what waits every five seconds.
  await expect
    .poll(
      async () => {
        found = ((await (await fetch(search)).json()) as { messages: typeof found }).messages
        return found.length
      },
      { message: `emails to ${address}`, timeout: 20_000 },
    )
    .toBe(howMany)
  return Promise.all(
    found.map(
      async ({ ID }) => (await fetch(`${INBOX}/api/v1/message/${ID}`)).json() as Promise<Email>,
    ),
  )
}

/** The page behind the only link of an email, at the address that the test uses for the shop. */
export function pageIn({ Text }: Email): string {
  const links = Text.match(/https?:\/\/\S+/g) ?? []
  expect(links).toHaveLength(1)
  const { pathname, hash } = new URL(links[0]!)
  return pathname + hash
}
