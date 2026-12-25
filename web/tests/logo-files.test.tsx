import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname } from 'node:path'
import { ImageResponse } from 'next/og'
import { renderToStaticMarkup as html } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import AppleIcon from '@/app/apple-icon'
import { LogoPicture, type Form } from '@/components/brand/Logo'
import { readPng, type Dot, type Picture } from '@/test/png'
import { channels } from './colours'

/**
 * The files that hold a copy of the logo, because they cannot draw it themselves. Each is made from the one
 * drawing in Logo.tsx. After a change of the drawing, `make logo` writes them all again (WRITE_LOGO=1), and
 * otherwise this test refuses a copy that differs from the drawing.
 */
const COPIES: { file: string; made: () => Buffer | Promise<Buffer> }[] = [
  { file: 'src/app/icon.svg', made: () => svgFile('tile', 32) },
  // Emails carry it inside, and load nothing (EmailLogo.java). Three times its size there, for sharp phones.
  {
    file: '../api/notification/src/main/resources/pictures/logo.png',
    made: () => painted('tile', 108),
  },
  // The PDF of an invoice, 30 points wide there, so sharp on paper too. All in one colour, as a paper is printed (#156).
  {
    file: '../api/invoice/src/main/resources/invoice/logo.png',
    made: () => painted('oneColour', 180),
  },
  // Razorpay's window gets it inside its options (windowOptions in payments.ts), sharp up to 64 wide on such phones.
  { file: 'src/lib/logo-for-razorpay.ts', made: () => logoForRazorpay() },
  ...(['tile', 'onDark', 'onWhite', 'oneColour'] as const).map((form) => ({
    file: `../docs/design/brand/power-p-${fileNameOf(form)}.svg`,
    made: () => svgFile(form, 64),
  })),
  { file: '../ops/maintenance/index.html', made: () => maintenancePage() },
]

const WRITING = process.env.WRITE_LOGO === '1'

describe('every copy of the logo', () => {
  it.each(COPIES)('$file is the drawing in Logo.tsx', async ({ file, made }) => {
    const copy = await made()
    if (WRITING) {
      mkdirSync(dirname(file), { recursive: true })
      writeFileSync(file, copy)
    }

    expect(
      readFileSync(file).equals(copy),
      `${file} is not the drawing in Logo.tsx: run make logo`,
    ).toBe(true)
  })

  it('is the power p that the owner chose on 2026-12-24, in its four forms', () => {
    for (const [form, chosen] of Object.entries(CHOSEN)) {
      expect(svgFile(form as Form, 64).toString()).toBe(`${chosen}\n`)
    }
  })
})

describe('the picture inside emails', () => {
  const picture = () => readPng(readFileSync(COPIES[1]!.file))

  it('is the tile, three times as large as an email shows it', () => {
    expect([picture().width, picture().height]).toEqual([108, 108])
  })

  it('has the colours of the theme, and nothing behind its round corners', () => {
    expectTheTile(picture())
  })
})

describe("the picture in Razorpay's window", () => {
  // Razorpay's script passes on what begins like this, and takes any other text for an address on our own page.
  const AS_RAZORPAY_TAKES_IT = /^data:image\/png;base64,([A-Za-z0-9+/]+={0,2})$/

  it('is a PNG inside an address of its own, 192 by 192, so the window loads nothing for it', () => {
    // Read, not imported: make logo writes the file while this test file runs already.
    const [, address] = /'(.*)'/.exec(readFileSync('src/lib/logo-for-razorpay.ts', 'utf8'))!
    const [, inside] = AS_RAZORPAY_TAKES_IT.exec(address!)!
    const picture = readPng(Buffer.from(inside!, 'base64'))

    expect([picture.width, picture.height]).toEqual([192, 192])
    expectTheTile(picture)
  })
})

describe('the icon for iPhones', () => {
  it('is the square form, solid to its corners, which an iPhone rounds itself', async () => {
    const answer = AppleIcon()
    expect(answer.headers.get('Content-Type')).toBe('image/png')
    const picture = readPng(new Uint8Array(await answer.arrayBuffer()))
    // In the square form, the drawing's 4 to 60 fills the picture.
    const at = (x: number, y: number) =>
      picture.at(Math.floor(((x - 4) * 180) / 56), Math.floor(((y - 4) * 180) / 56))

    expect([picture.width, picture.height]).toEqual([180, 180])
    for (const corner of [
      picture.at(0, 0),
      picture.at(179, 0),
      picture.at(0, 179),
      picture.at(179, 179),
    ]) {
      expect(corner).toEqual(solid('foreground'))
    }
    expect(at(23, 40)).toEqual(solid('primary'))
    expect(at(35, 14)).toEqual(solid('accent'))
  })
})

/** The owner's files of 2026-12-24 (#354, round 2, option A), as they were shown. */
const CHOSEN: Partial<Record<Form, string>> = {
  tile: '<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64" viewBox="0 0 64 64"><rect x="4" y="4" width="56" height="56" rx="14" fill="#1f292e"/><path d="M26.97 17.08 A12 12 0 1 0 43.03 17.08" fill="none" stroke="#20c5b5" stroke-width="7" stroke-linecap="round"/><path d="M23 26 V51" fill="none" stroke="#20c5b5" stroke-width="7" stroke-linecap="round"/><circle cx="35" cy="14" r="3.3" fill="#80cc33"/></svg>',
  onDark:
    '<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64" viewBox="0 0 64 64"><path d="M26.97 17.08 A12 12 0 1 0 43.03 17.08" fill="none" stroke="#20c5b5" stroke-width="7" stroke-linecap="round"/><path d="M23 26 V51" fill="none" stroke="#20c5b5" stroke-width="7" stroke-linecap="round"/><circle cx="35" cy="14" r="3.3" fill="#80cc33"/></svg>',
  onWhite:
    '<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64" viewBox="0 0 64 64"><path d="M26.97 17.08 A12 12 0 1 0 43.03 17.08" fill="none" stroke="#1f292e" stroke-width="7" stroke-linecap="round"/><path d="M23 26 V51" fill="none" stroke="#1f292e" stroke-width="7" stroke-linecap="round"/><circle cx="35" cy="14" r="3.3" fill="#20c5b5"/></svg>',
  oneColour:
    '<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64" viewBox="0 0 64 64"><path d="M26.97 17.08 A12 12 0 1 0 43.03 17.08" fill="none" stroke="#1f292e" stroke-width="7" stroke-linecap="round"/><path d="M23 26 V51" fill="none" stroke="#1f292e" stroke-width="7" stroke-linecap="round"/><circle cx="35" cy="14" r="3.3" fill="#1f292e"/></svg>',
}

/** The drawing as a file of its own, its empty elements closed in the short way. */
function svgFile(form: Form, size: number) {
  return Buffer.from(`${drawn(form, size)}\n`)
}

function drawn(form: Form, size: number, hidden = false) {
  return html(
    <LogoPicture form={form} size={size} {...(hidden && { 'aria-hidden': true })} />,
  ).replace(/><\/(rect|path|circle)>/g, '/>')
}

/** The drawing painted as a picture, by the same painter that paints the preview of a link. */
async function painted(form: Form, size: number) {
  const picture = new ImageResponse(<LogoPicture form={form} size={size} />, {
    width: size,
    height: size,
  })
  return Buffer.from(await picture.arrayBuffer())
}

/** The module that holds the tile as text, because Razorpay's window takes its picture as a part of its options. */
async function logoForRazorpay() {
  const address = `data:image/png;base64,${(await painted('tile', 192)).toString('base64')}`
  return Buffer.from(`// Written by make logo from the drawing in Logo.tsx. Change that one, never this file.

/** The logo in Razorpay's payment window (#378): the tile, 192 by 192, as a picture inside its own address. */
export const LOGO_FOR_RAZORPAY =
  '${address}'
`)
}

/** The page that stands while the shop is away: the logo above its words, and the icon of its tab inside it. */
function maintenancePage() {
  const page = readFileSync('../ops/maintenance/index.html', 'utf8')
  expect(page.match(/<svg/g), 'the page has exactly one drawing').toHaveLength(1)
  expect(page.match(TAB_ICON), 'the page has exactly one icon for its tab').toHaveLength(1)
  const icon = `data:image/svg+xml,${encodeURIComponent(drawn('tile', 32))}`
  return Buffer.from(
    page
      .replace(/<svg[\s\S]*?<\/svg>/, drawn('tile', 48, true))
      .replace(TAB_ICON, `<link rel="icon" type="image/svg+xml" href="${icon}">`),
  )
}

const TAB_ICON = /<link rel="icon"[^>]*>/g

function fileNameOf(form: Form) {
  return form.replace(/[A-Z]/g, (capital) => `-${capital.toLowerCase()}`)
}

/** The tile, looked at in the middle of each part, where no edge blends two colours. */
function expectTheTile(picture: Picture) {
  const at = (x: number, y: number) =>
    picture.at(Math.floor((x * picture.width) / 64), Math.floor((y * picture.height) / 64))

  expect(at(0, 0)[3]).toBe(0)
  expect(at(5, 5)[3]).toBe(0)
  expect(at(10, 32)).toEqual(solid('foreground'))
  expect(at(23, 40)).toEqual(solid('primary'))
  expect(at(35, 38)).toEqual(solid('primary'))
  expect(at(35, 14)).toEqual(solid('accent'))
}

/** A colour of the theme as a dot that is solid, rounded as a picture rounds it. */
function solid(name: string): Dot {
  return [...channels(name).map((part) => Math.round(255 * part)), 255] as Dot
}
