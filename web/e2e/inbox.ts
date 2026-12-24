import { expect } from '@playwright/test'

const INBOX = process.env.POLLUXKART_MAIL ?? 'http://localhost:8025'

interface Email {
  ID: string
  Subject: string
  Text: string
  HTML: string
  /** The pictures that travel inside the email, which its HTML names as cid:<ContentID>. */
  Inline: { PartID: string; FileName: string; ContentType: string; ContentID: string }[]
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

/**
 * The email's HTML as an email app shows it: each picture that travels inside it in its place. Show it with
 * `page.setContent` in a page that has not opened the shop, because the shop's rules for pages (its CSP)
 * allow pictures from the shop alone, and so refuse the pictures put in here.
 */
export async function asAnAppShows({ ID, HTML, Inline }: Email): Promise<string> {
  let html = HTML
  for (const { PartID, ContentType, ContentID } of Inline) {
    const picture = await (
      await fetch(`${INBOX}/api/v1/message/${ID}/part/${PartID}`)
    ).arrayBuffer()
    const inPage = `data:${ContentType};base64,${Buffer.from(picture).toString('base64')}`
    html = html.replaceAll(`"cid:${ContentID}"`, `"${inPage}"`)
  }
  return html
}

/** The page behind the only link of an email, at the address that the test uses for the shop. */
export function pageIn({ Text }: Email): string {
  const links = Text.match(/https?:\/\/\S+/g) ?? []
  expect(links).toHaveLength(1)
  const { pathname, hash } = new URL(links[0]!)
  return pathname + hash
}
