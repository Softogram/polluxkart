'use client'

import { useRouter } from 'next/navigation'
import { useState, type SyntheticEvent } from 'react'
import { Button } from '@/components/ui/Button'
import { Field } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { addressOfSignature } from '@/lib/api/signature'
import { asJpeg, NoPicture, READABLE, SIGNATURE_SIDES } from '@/lib/jpeg'
import type { Signature } from '@/lib/tax-settings'
import { ClosePart } from './Part'

/** Shows the picture of the signature that invoices carry, and puts another one in its place. */
export function SignatureForm({ signature }: { signature: Signature }) {
  const router = useRouter()
  const [news, setNews] = useState('')
  const [mistake, setMistake] = useState('')
  const [pending, setPending] = useState(false)

  async function save(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const input = form.elements.namedItem('signature') as HTMLInputElement
    const file = input.files?.[0]
    setNews('')
    setMistake(file ? '' : 'Please choose a picture first.')
    if (!file) return input.focus()
    setPending(true)
    try {
      await upload(await asJpeg(file, SIGNATURE_SIDES), signature.version)
      form.reset()
      setNews('Saved.')
      router.refresh()
    } catch (error) {
      setMistake(error instanceof NoPicture ? error.message : explain(error))
      input.focus()
    } finally {
      setPending(false)
    }
  }

  return (
    <form method="post" noValidate onSubmit={(event) => void save(event)} className="space-y-4">
      {signature.sha256 == null ? (
        <p>There is no signature yet.</p>
      ) : (
        // Never next/image, which would keep a copy that everybody could open.
        // eslint-disable-next-line @next/next/no-img-element
        <img
          src={addressOfSignature(signature.sha256)}
          alt="The signature that invoices carry"
          className="max-h-40 max-w-full rounded-md border border-border bg-background"
        />
      )}
      <Field
        label="Picture of the signature"
        hint="Dark ink on white paper, with nothing else on the picture. JPEG, PNG, WebP or AVIF. Only admins see it here, and shoppers only on their invoices."
        error={mistake}
      >
        {(control) => (
          <input
            {...control}
            type="file"
            name="signature"
            accept={READABLE.join(',')}
            className="block h-11 w-full text-sm file:mr-4 file:h-11 file:rounded-md file:border file:border-solid file:border-input file:bg-background file:px-4 file:font-medium"
          />
        )}
      </Field>
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" pending={pending}>
          Save the signature
        </Button>
        <ClosePart />
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </form>
  )
}

function upload(jpeg: Blob, version: number) {
  return unwrap(
    browserApi.PUT('/api/v1/admin/invoices/settings/signature', {
      params: { query: { version } },
      headers: { 'Content-Type': 'image/jpeg' },
      // The description of the API has no word for the bytes of a file, and calls them a text.
      body: jpeg as unknown as string,
      bodySerializer: (body) => body as unknown as Blob,
    }),
  )
}
