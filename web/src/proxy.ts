import { randomBytes } from 'node:crypto'
import { NextResponse, type NextRequest } from 'next/server'

/** Next.js runs this before every page. */
export function proxy(request: NextRequest) {
  const policy = policyWith(randomBytes(16).toString('base64'))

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
function policyWith(nonce: string): string {
  // Only in "pnpm dev": React and Next.js explain errors in a window that needs both.
  const developing = process.env.NODE_ENV === 'development'
  return [
    "default-src 'self'",
    `script-src 'self' 'nonce-${nonce}'${developing ? " 'unsafe-eval'" : ''}`,
    ...(developing ? ["style-src 'self' 'unsafe-inline'"] : []),
    // Looks that are written on one element, as next/image does. Not whole style sheets.
    "style-src-attr 'unsafe-inline'",
    `img-src 'self'${picturesFromElsewhere()}`,
    "object-src 'none'",
    "base-uri 'none'",
    "form-action 'self'",
    // No other website can show our pages inside its own and trick people into clicking.
    "frame-ancestors 'none'",
  ].join('; ')
}

/** On a server, the pictures of products have an address of their own. On your machine they are a part of the shop. */
function picturesFromElsewhere(): string {
  const { MEDIA_ADDRESS = '' } = process.env
  return MEDIA_ADDRESS.startsWith('https:') ? ` ${MEDIA_ADDRESS}` : ''
}
