'use client'

import { useSyncExternalStore } from 'react'

/**
 * The part of the address after the #. A browser never sends that part anywhere, so the secret is in no
 * log of a server and reaches no other website. It is null while the page is built on the server.
 */
export function useSecretOfTheLink(): string | null {
  return useSyncExternalStore(
    onNewLink,
    () => window.location.hash.slice(1),
    () => null,
  )
}

function onNewLink(react: () => void) {
  window.addEventListener('hashchange', react)
  return () => window.removeEventListener('hashchange', react)
}
