'use client'

import { useEffect, useRef } from 'react'
import { browserApi } from '@/lib/api/browser'
import { useVisitor } from '@/lib/visitor'

/**
 * Once the header knows that somebody is signed in, asks for their cart from the browser, once on each page that the
 * browser loads. The API then merges the cart that this browser filled as a guest into the account's, and its answer
 * makes the browser forget the guest cookie, which a page built on the server cannot do (#126). It shows nothing.
 *
 * The drawer of the cart (#128) will ask for the cart on every page, for its number, and then takes its place.
 */
export function JoinCarts() {
  const visitor = useVisitor()
  const asked = useRef(false)

  useEffect(() => {
    if (visitor?.signedIn !== true || asked.current) return
    asked.current = true
    // A failure loses nothing: the next page asks again, and every request of the cart merges too.
    browserApi.GET('/api/v1/cart').catch(() => {})
  }, [visitor])

  return null
}
