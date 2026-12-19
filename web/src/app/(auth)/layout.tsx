import type { ReactNode } from 'react'

/** One narrow column for everything about signing in. */
export default function AuthLayout({ children }: { children: ReactNode }) {
  return <main className="mx-auto max-w-md space-y-6 px-4 py-12">{children}</main>
}
