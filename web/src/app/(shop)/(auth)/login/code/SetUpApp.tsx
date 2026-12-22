'use client'

import type { Route } from 'next'
import { useState } from 'react'
import { Button, buttonStyle } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { SHOP_NAME } from '@/lib/shop'
import { CodeForm } from './CodeForm'
import { QrCode } from './QrCode'

/** Connects an app with the account. Whoever sees the picture can make the codes, so it comes once. */
export function SetUpApp({ next }: { next: Route }) {
  const [app, setApp] = useState<{ key: string; address: string }>()
  const { form, mistakes, pending } = useForm([], async () => {
    setApp(await unwrap(browserApi.POST('/api/v1/me/authenticator')))
  })

  if (!app)
    return (
      <form {...form} className="space-y-4">
        {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
        <p>
          Install one first if you have none, such as Google Authenticator or Microsoft
          Authenticator.
        </p>
        <Button type="submit" pending={pending}>
          I have an app
        </Button>
      </form>
    )

  return (
    <>
      <section className="space-y-4">
        <h2 className="text-lg font-semibold">1. Add {SHOP_NAME} to the app</h2>
        <p>Choose &quot;add&quot; or &quot;+&quot; in the app, and scan this picture:</p>
        <QrCode text={app.address} label="Picture for your authenticator app" />
        <p>
          <a href={app.address} className={buttonStyle({ kind: 'outline' })}>
            Open the app on this phone
          </a>
        </p>
        <p className="text-sm">
          Or type this key into the app:{' '}
          <code className="font-medium break-all">{app.key.match(/.{1,4}/g)?.join(' ')}</code>
        </p>
      </section>
      <section className="space-y-4">
        <h2 className="text-lg font-semibold">2. Enter what the app shows</h2>
        <CodeForm next={next} />
      </section>
    </>
  )
}
