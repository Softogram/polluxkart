'use client'

import { useRouter } from 'next/navigation'
import { useId, useState, useTransition, type ChangeEvent } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { components } from '@/lib/api/schema'
import type { Category } from '@/lib/category'
import { ICONS, ICON_NAMES, PARCEL, type CategoryIcon } from '@/lib/category-icons'
import { asJpeg, NoPicture, READABLE } from '@/lib/jpeg'

export type Look = components['schemas']['CategoryAdminLookView']

const FIELDS = ['icon', 'picture'] as const

interface Props {
  /** A category at the top, because only it has a tile. */
  category: Category
  look: Look
}

/**
 * The icon and the picture of a category, for its tile on the front page and the menu (#436). The tile shows the
 * picture, the icon until there is one, and a parcel without either. Nothing counts before "Save".
 */
export function CategoryLookForm({ category, look }: Props) {
  const router = useRouter()
  const [refreshing, startRefreshing] = useTransition()
  const [picture, setPicture] = useState(look.picture ?? null)
  const [news, setNews] = useState('')
  const [refused, setRefused] = useState('')
  const [uploading, setUploading] = useState(false)
  const hint = useId()
  const { form, mistakes, pending } = useForm(FIELDS, async ({ icon }) => {
    setNews('')
    await unwrap(
      browserApi.PUT('/api/v1/admin/catalog/categories/{id}/look', {
        params: { path: { id: category.id }, query: { version: category.version } },
        body: { icon: (icon || null) as CategoryIcon | null, picture: picture?.id ?? null },
      }),
    )
    setNews('Saved.')
    startRefreshing(() => router.refresh())
  })

  async function upload({ currentTarget: input }: ChangeEvent<HTMLInputElement>) {
    const file = input.files?.[0]
    if (!file) return
    setUploading(true)
    setRefused('')
    setNews('Uploading ...')
    try {
      const { id, files } = await send(await asJpeg(file))
      setPicture({ id, files })
      setNews('Uploaded. Press "Save" to show it.')
    } catch (error) {
      setNews('')
      setRefused(`${file.name}: ${error instanceof NoPicture ? error.message : explain(error)}`)
    } finally {
      setUploading(false)
      // So that the same file can be chosen again.
      input.value = ''
    }
  }

  return (
    <form {...form} className="max-w-3xl space-y-6">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <fieldset className="space-y-2" aria-describedby={hint}>
        <legend className="text-sm font-medium">Icon</legend>
        <p id={hint} className="text-sm text-muted-foreground">
          The tile shows it until the category has a picture.
        </p>
        <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
          <Choice value="" words="None, a parcel" Drawing={PARCEL} checked={!look.icon} />
          {ICON_NAMES.map((name) => (
            <Choice
              key={name}
              value={name}
              words={ICONS[name].words}
              Drawing={ICONS[name].Drawing}
              checked={look.icon === name}
            />
          ))}
        </div>
      </fieldset>

      <div className="space-y-4">
        {picture && (
          <div className="flex flex-wrap items-end gap-4">
            <ProductPicture
              files={picture.files}
              alt={`The picture of ${category.name}`}
              sizes="10rem"
              className="size-40 rounded-md border border-border"
            />
            <Button
              kind="outline"
              disabled={uploading}
              onClick={() => {
                setPicture(null)
                setNews('The picture is out. Press "Save" to keep it so.')
              }}
            >
              Remove the picture
            </Button>
          </div>
        )}
        <Field
          label={picture ? 'Change the picture' : 'Upload a picture'}
          hint="JPEG, PNG, WebP or AVIF, best with 1280 pixels or more on one side. The tile shows it whole."
          error={mistakes.fields.picture}
        >
          {(control) => (
            <input
              {...control}
              type="file"
              name="picture"
              accept={READABLE.join(',')}
              disabled={uploading}
              onChange={(event) => void upload(event)}
              className="block h-11 w-full text-sm file:mr-4 file:h-11 file:rounded-md file:border file:border-solid file:border-input file:bg-background file:px-4 file:font-medium"
            />
          )}
        </Field>
        {refused && <FormAlert>{refused}</FormAlert>}
      </div>

      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" pending={pending || refreshing} disabled={uploading}>
          Save
        </Button>
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </form>
  )
}

interface ChoiceProps {
  value: CategoryIcon | ''
  words: string
  Drawing: (typeof ICONS)[CategoryIcon]['Drawing']
  checked: boolean
}

function Choice({ value, words, Drawing, checked }: ChoiceProps) {
  return (
    <label className="flex min-h-11 cursor-pointer items-center gap-3 rounded-md border border-input px-3 text-sm has-checked:border-foreground">
      <input
        type="radio"
        name="icon"
        value={value}
        defaultChecked={checked}
        className="size-4 shrink-0 accent-primary"
      />
      <Drawing aria-hidden className="size-6 shrink-0 text-secondary-foreground" />
      <span className="min-w-0 break-words">{words}</span>
    </label>
  )
}

function send(jpeg: Blob) {
  return unwrap(
    browserApi.POST('/api/v1/admin/media/pictures', {
      headers: { 'Content-Type': 'image/jpeg' },
      // The description of the API has no word for the bytes of a file, and calls them a text.
      body: jpeg as unknown as string,
      bodySerializer: (body) => body as unknown as Blob,
    }),
  )
}
