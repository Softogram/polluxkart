'use client'

import { MapPin } from 'lucide-react'
import Link from 'next/link'
import { useState } from 'react'
import { Empty } from '@/components/states/States'
import { Badge } from '@/components/ui/Badge'
import { Button, buttonStyle } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { useListChange } from '@/components/ui/useListChange'
import { linesOf, readablePhone, type Address } from '@/lib/address'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'

const at = (id: string) => ({ params: { path: { id } } })

const remove = (id: string) => unwrap(browserApi.DELETE('/api/v1/me/addresses/{id}', at(id)))

const makeDefault = (id: string) =>
  unwrap(browserApi.POST('/api/v1/me/addresses/{id}/default', at(id)))

/** The first address is the default one. */
export function AddressList({ addresses }: { addresses: Address[] }) {
  const { change, heading, mistake, news, pending } = useListChange()
  const [asked, setAsked] = useState<Address>()

  const confirmed = ({ id }: Address) => {
    setAsked(undefined)
    change(() => remove(id), 'The address is deleted.')
  }

  return (
    <>
      <h1 ref={heading} tabIndex={-1} className="text-2xl font-bold outline-none">
        Your addresses
      </h1>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {addresses.length === 0 ? (
        <Empty
          icon={MapPin}
          title="No address yet"
          next={{ href: '/account/addresses/new', text: 'Add an address' }}
        >
          Save where you want your orders, and ordering takes less time.
        </Empty>
      ) : (
        <>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {addresses.map((address, index) => {
              const { id, name, line1, phone } = address
              // With the buttons alone, somebody who cannot see the page would not know which is which.
              const which = <span className="sr-only">{`${name}, ${line1}`}</span>
              return (
                <li key={id} className="space-y-4 p-4">
                  <div className="space-y-1 text-sm break-words">
                    <p className="flex flex-wrap items-center gap-2 font-medium">
                      {name} {index === 0 && <Badge kind="secondary">Default</Badge>}
                    </p>
                    {linesOf(address).map((line, number) => (
                      <p key={number}>{line}</p>
                    ))}
                    <p className="text-muted-foreground">Phone: {readablePhone(phone)}</p>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <Link
                      href={`/account/addresses/${id}`}
                      className={buttonStyle({ kind: 'outline' })}
                    >
                      Change {which}
                    </Link>
                    {index > 0 && (
                      <Button
                        kind="outline"
                        disabled={pending}
                        onClick={() =>
                          change(() => makeDefault(id), `${name}, ${line1} is the default now.`)
                        }
                      >
                        Make default {which}
                      </Button>
                    )}
                    <Button kind="ghost" disabled={pending} onClick={() => setAsked(address)}>
                      Delete {which}
                    </Button>
                  </div>
                </li>
              )
            })}
          </ul>
          <Link href="/account/addresses/new" className={buttonStyle()}>
            Add an address
          </Link>
        </>
      )}
      <p role="status" className="text-sm">
        {news}
      </p>
      <ConfirmDialog
        open={asked !== undefined}
        title="Delete this address?"
        confirm="Delete the address"
        onConfirm={() => asked && confirmed(asked)}
        onClose={() => setAsked(undefined)}
      >
        {asked && `${asked.name}, ${linesOf(asked).join(', ')}. `}
        Orders that you have placed still go there.
      </ConfirmDialog>
    </>
  )
}
