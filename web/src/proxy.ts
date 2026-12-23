import { randomBytes } from 'node:crypto'
import { NextResponse, type NextRequest } from 'next/server'

/** Next.js runs this before every page. */
export function proxy(request: NextRequest) {
  const policy = policyWith(
    randomBytes(16).toString('base64'),
    PAYS.test(request.nextUrl.pathname) ? razorpay() : NOTHING_ELSE,
  )

  // Next.js reads the number from here and puts it on its own scripts.
  const headers = new Headers(request.headers)
  headers.set('Content-Security-Policy', policy)

  const response = NextResponse.next({ request: { headers } })
  response.headers.set('Content-Security-Policy', policy)
  return response
}

export const config = { matcher: '/((?!_next/static|_next/image).*)' }

/**
 * What a browser may load and run on our pages: files of ours, pictures of products, and the scripts inside
 * a page that carry this page's number. A script that somebody smuggles into a page does not know the number.
 *
 * Another company's address joins only on the page that needs it, never here for all.
 */
function policyWith(nonce: string, also: Others): string {
  // Only in "pnpm dev": React and Next.js explain errors in a window that needs both.
  const developing = process.env.NODE_ENV === 'development'
  return [
    "default-src 'self'",
    `script-src 'self' 'nonce-${nonce}'${developing ? " 'unsafe-eval'" : ''}${also.scripts}`,
    ...(developing ? ["style-src 'self' 'unsafe-inline'"] : []),
    // Looks that are written on one element, as next/image does. Not whole style sheets.
    "style-src-attr 'unsafe-inline'",
    `img-src 'self'${picturesFromElsewhere()}${also.pictures}`,
    ...(also.frames ? [`frame-src${also.frames}`] : []),
    ...(also.talksTo ? [`connect-src 'self'${also.talksTo}`] : []),
    "object-src 'none'",
    "base-uri 'none'",
    "form-action 'self'",
    // No other website can show our pages inside its own and trick people into clicking.
    "frame-ancestors 'none'",
  ].join('; ')
}

/** The page that pays one order (#138): the only one where Razorpay's script and window may join. */
const PAYS = /^\/orders\/[^/]+\/pay$/

/** What another company adds to a page's policy, each address with a space in front. */
interface Others {
  scripts: string
  pictures: string
  frames: string
  talksTo: string
}

const NOTHING_ELSE: Others = { scripts: '', pictures: '', frames: '', talksTo: '' }

/**
 * Razorpay's window: its script, the frame of the window, and what that script talks to and shows on the page. Its
 * documentation names no list, so these are the addresses that a page with its window loads from (seen 2026-12-23).
 * Staging tries them with Razorpay's test keys (E18-08). Its stand-in on this machine serves all of it itself.
 */
function razorpay(): Others {
  const script = process.env.RAZORPAY_CHECKOUT ?? ''
  const home = URL.parse(script)?.origin ?? ''
  if (home === 'https://checkout.razorpay.com') {
    return {
      scripts: ' https://checkout.razorpay.com https://cdn.razorpay.com',
      pictures: ' https://cdn.razorpay.com',
      frames: ' https://api.razorpay.com https://checkout.razorpay.com',
      talksTo: ' https://api.razorpay.com https://lumberjack.razorpay.com',
    }
  }
  // The website does not start with any other value (src/lib/settings.ts), so this is the stand-in.
  if (!/^https:\/\/localhost(:[0-9]+)?$/.test(home)) return NOTHING_ELSE
  return { scripts: ` ${home}`, pictures: '', frames: ` ${home}`, talksTo: '' }
}

/** On a server, the pictures of products have an address of their own. On your machine they are a part of the shop. */
function picturesFromElsewhere(): string {
  const { MEDIA_ADDRESS = '' } = process.env
  return MEDIA_ADDRESS.startsWith('https:') ? ` ${MEDIA_ADDRESS}` : ''
}
