'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useTransition } from 'react'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'

interface Device {
  id: string
  name: string
  current: boolean
  signedIn: string
  lastUsed: string
}

const signOut = (id: string) =>
  unwrap(browserApi.DELETE('/api/v1/me/sessions/{id}', { params: { path: { id } } }))

const signOutOthers = () => unwrap(browserApi.POST('/api/v1/auth/logout-others'))

export function DeviceList({ devices }: { devices: Device[] }) {
  const router = useRouter()
  const heading = useRef<HTMLHeadingElement>(null)
  const [news, setNews] = useState('')
  const [mistake, setMistake] = useState('')
  const [pending, startTransition] = useTransition()

  const end = (work: () => Promise<unknown>, done: string) =>
    startTransition(async () => {
      const failed = await work().then(() => '', explain)
      setMistake(failed)
      setNews(failed ? '' : done)
      // The button that was pressed is about to go, and the keyboard must not start at the top again.
      if (!failed) heading.current?.focus()
      // Also after a mistake: the list may be older than what happened on another device.
      router.refresh()
    })

  return (
    <section className="space-y-4">
      <h2 ref={heading} tabIndex={-1} className="text-lg font-semibold outline-none">
        Where you are signed in
      </h2>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <ul className="divide-y divide-border rounded-lg border border-border">
        {devices.map(({ id, name, current, signedIn, lastUsed }) => (
          <li key={id} className="flex flex-wrap items-center justify-between gap-4 p-4">
            <div className="space-y-1">
              <p className="flex flex-wrap items-center gap-2 font-medium">
                {name} {current && <Badge kind="secondary">This device</Badge>}
              </p>
              <p className="text-sm text-muted-foreground">Signed in on {signedIn}</p>
              {!current && <p className="text-sm text-muted-foreground">Last used on {lastUsed}</p>}
            </div>
            {!current && (
              <Button
                kind="outline"
                disabled={pending}
                onClick={() => end(() => signOut(id), `${name} is signed out.`)}
              >
                Sign out <span className="sr-only">{name}</span>
              </Button>
            )}
          </li>
        ))}
      </ul>
      {devices.length > 1 && (
        <Button
          kind="outline"
          disabled={pending}
          onClick={() => end(signOutOthers, 'All other devices are signed out.')}
        >
          Sign out everywhere else
        </Button>
      )}
      <p role="status" className="text-sm">
        {news}
      </p>
    </section>
  )
}
