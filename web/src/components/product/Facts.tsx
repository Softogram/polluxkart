import type { ReactNode } from 'react'

/** What is not known is left out. */
export function Facts({ facts }: { facts: [name: string, value: ReactNode][] }) {
  const known = facts.filter(([, value]) => Boolean(value))
  if (known.length === 0) return <p className="text-sm text-muted-foreground">None known yet.</p>
  return (
    <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-3">
      {known.map(([name, value]) => (
        <div key={name} className="sm:contents">
          <dt className="text-muted-foreground">{name}</dt>
          <dd className="break-words sm:col-span-2">{value}</dd>
        </div>
      ))}
    </dl>
  )
}
