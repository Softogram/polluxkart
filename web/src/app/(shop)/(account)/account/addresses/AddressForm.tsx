'use client'

import { useRouter } from 'next/navigation'
import { useTransition } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { STATES, type Address } from '@/lib/address'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { afterSaving } from '@/lib/checkout'

const FIELDS = ['name', 'phone', 'line1', 'line2', 'landmark', 'pincode', 'city', 'state'] as const

interface Props {
  /** To change, or none for a new one. */
  address?: Address
  /** It was opened from the checkout, and leads back there with the address chosen (#131). */
  forCheckout?: boolean
}

/** For a new address, or to change one. */
export function AddressForm({ address, forCheckout = false }: Props) {
  const router = useRouter()
  const [leaving, startLeaving] = useTransition()
  const { form, mistakes, pending } = useForm(FIELDS, async (values) => {
    const body = { ...values, state: values.state as Address['state'] }
    let saved
    if (address) {
      await unwrap(
        browserApi.PUT('/api/v1/me/addresses/{id}', { params: { path: { id: address.id } }, body }),
      )
      saved = address.id
    } else {
      saved = (await unwrap(browserApi.POST('/api/v1/me/addresses', { body }))).id
    }
    startLeaving(() => router.push(afterSaving(forCheckout, saved)))
  })
  const wrong = mistakes.fields

  return (
    <form {...form} className="space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field label="Full name" hint="Of whoever takes the parcel." error={wrong.name}>
        {(field) => (
          <Input {...field} name="name" autoComplete="name" required defaultValue={address?.name} />
        )}
      </Field>
      <Field
        label="Mobile number"
        hint="10 digits. The courier calls it when they cannot find you."
        error={wrong.phone}
      >
        {(field) => (
          <Input
            {...field}
            name="phone"
            type="tel"
            autoComplete="tel-national"
            required
            defaultValue={address?.phone}
          />
        )}
      </Field>
      <Field label="Flat, house number, building" error={wrong.line1}>
        {(field) => (
          <Input
            {...field}
            name="line1"
            autoComplete="address-line1"
            required
            defaultValue={address?.line1}
          />
        )}
      </Field>
      <Field label="Street and area (optional)" error={wrong.line2}>
        {(field) => (
          <Input
            {...field}
            name="line2"
            autoComplete="address-line2"
            defaultValue={address?.line2 ?? ''}
          />
        )}
      </Field>
      <Field
        label="Landmark (optional)"
        hint="Such as: next to the post office."
        error={wrong.landmark}
      >
        {(field) => <Input {...field} name="landmark" defaultValue={address?.landmark ?? ''} />}
      </Field>
      <Field label="Pincode" hint="6 digits." error={wrong.pincode}>
        {(field) => (
          <Input
            {...field}
            name="pincode"
            inputMode="numeric"
            autoComplete="postal-code"
            required
            defaultValue={address?.pincode}
          />
        )}
      </Field>
      <Field label="Town or city" error={wrong.city}>
        {(field) => (
          <Input
            {...field}
            name="city"
            autoComplete="address-level2"
            required
            defaultValue={address?.city}
          />
        )}
      </Field>
      <Field label="State" error={wrong.state}>
        {(field) => (
          <Select
            {...field}
            name="state"
            autoComplete="address-level1"
            required
            defaultValue={address?.state ?? ''}
          >
            <option value="">Choose a state</option>
            {Object.entries(STATES).map(([state, name]) => (
              <option key={state} value={state}>
                {name}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Button type="submit" pending={pending || leaving}>
        Save the address
      </Button>
    </form>
  )
}
