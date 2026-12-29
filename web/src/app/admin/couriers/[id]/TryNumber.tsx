'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input } from '@/components/ui/Field'
import { LINK } from '@/components/ui/TextLink'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'

type Tracking = components['schemas']['CourierAdminTrackingView']

const FIELDS = ['number'] as const

/**
 * Shows what a shopper would read for a parcel with a tracking number, with the link that the shop makes,
 * so that an admin can check a courier before its first parcel. It changes nothing.
 */
export function TryNumber({ courier }: { courier: { id: string } }) {
  const [tracking, setTracking] = useState<Tracking | null>(null)
  const { form, mistakes, pending } = useForm(FIELDS, async ({ number }) => {
    setTracking(null)
    setTracking(
      await unwrap(
        browserApi.GET('/api/v1/admin/shipping/couriers/{id}/tracking', {
          params: { path: { id: courier.id }, query: { number } },
        }),
      ),
    )
  })

  return (
    <div className="space-y-4">
      <form {...form} className="max-w-xl space-y-4">
        {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
        <Field
          label="Tracking number"
          hint="Any number of a parcel that this courier carries."
          error={mistakes.fields.number}
        >
          {(field) => (
            <Input
              {...field}
              name="number"
              required
              maxLength={40}
              autoComplete="off"
              spellCheck={false}
            />
          )}
        </Field>
        <Button type="submit" kind="outline" pending={pending}>
          Show the link
        </Button>
      </form>
      <div role="status">{tracking && <WhatShoppersRead tracking={tracking} />}</div>
    </div>
  )
}

function WhatShoppersRead({ tracking: { courier, trackingNumber, link } }: { tracking: Tracking }) {
  return (
    <div className="space-y-2 rounded-lg border border-border p-4 text-sm">
      <p className="font-medium">What shoppers read</p>
      <p className="wrap-anywhere">
        {courier}, tracking number {trackingNumber}
      </p>
      {link ? (
        <p>
          {/* Off our website, so with nothing that tells the courier which page of ours it came from. */}
          <a
            href={link}
            target="_blank"
            rel="noreferrer"
            className={`inline-flex min-h-11 items-center wrap-anywhere ${LINK}`}
          >
            {link}
          </a>
          <span className="block text-muted-foreground">
            The link opens the courier&apos;s page in a new tab.
          </span>
        </p>
      ) : (
        <p>
          No link: this courier has no tracking page here, so shoppers read its name and the
          tracking number.
        </p>
      )}
    </div>
  )
}
