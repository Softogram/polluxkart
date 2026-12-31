import type { ReactNode } from 'react'

/**
 * The part of every admin page beside the menu of the layout (#424): its `<main>`, up to 1,280 pixels wide in the
 * middle of the room, with 32 pixels at each side, and 16 on a phone.
 */
export function AdminFrame({ children }: { children: ReactNode }) {
  return (
    <main className="mx-auto w-full max-w-7xl space-y-6 px-4 py-6 sm:px-8 lg:py-8">{children}</main>
  )
}
