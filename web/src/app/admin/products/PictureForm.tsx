'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useTransition, type ChangeEvent } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import type { SpecField } from '@/lib/category'
import { asJpeg, NoPicture, READABLE } from '@/lib/jpeg'
import type { Product } from '@/lib/product'

type Item = Product['pictures'][number]

/** As many as the API takes. */
const MOST = 12

interface Props {
  product: Product
  /** What makes versions, such as the colour. A picture can show only those of one colour. */
  choices: SpecField[]
}

/** The pictures of a product, in the order in which shoppers see them. Nothing counts before "Save". */
export function PictureForm({ product, choices }: Props) {
  const router = useRouter()
  const [leaving, startLeaving] = useTransition()
  const [items, setItems] = useState(product.pictures)
  const [news, setNews] = useState('')
  const { add, uploading, refused } = useUpload(items, setItems, setNews, product.name)
  const names = items.flatMap(({ picture }) => [`alt ${picture}`, `shows ${picture}`])
  const { form, mistakes, pending } = useForm(names, async (values) => {
    const sent = items.map(({ picture }) => {
      const [field = null, value = null] = JSON.parse(
        values[`shows ${picture}`] ?? '[]',
      ) as string[]
      return { picture, alt: values[`alt ${picture}`]!, field, value }
    })
    await unwrap(
      browserApi.PUT('/api/v1/admin/catalog/products/{id}/pictures', {
        params: { path: { id: product.id }, query: { version: product.version } },
        body: { items: sent },
      }),
    )
    startLeaving(() => router.push(`/admin/products/${product.id}`))
  })

  const list = useRef<HTMLOListElement>(null)
  const changed = (now: Item[], what: string, buttonIsGone: boolean) => {
    setItems(now)
    setNews(what)
    // Or whoever uses the keyboard would start again at the top of the page.
    if (buttonIsGone) list.current?.focus({ preventScroll: true })
  }
  const moveUp = (at: number) =>
    changed(
      items.with(at - 1, items[at]!).with(at, items[at - 1]!),
      `Picture ${at + 1} is number ${at} now.`,
      at === 1,
    )
  const remove = (at: number) =>
    changed(items.toSpliced(at, 1), `Picture ${at + 1} is out of the list.`, true)

  return (
    <form {...form} className="max-w-2xl space-y-4">
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <ol ref={list} tabIndex={-1} aria-label="Pictures" className="space-y-4 outline-none">
        {items.map((item, at) => (
          <li
            key={item.picture}
            className="flex flex-wrap gap-4 rounded-lg border border-border p-4"
          >
            <ProductPicture files={item.files} alt="" sizes="8rem" className="size-32" />
            <div className="min-w-56 flex-1 space-y-4">
              <Field
                label="What is to be seen on it"
                hint="For people who cannot see it, such as: Galaxy A56 from the back, in blue"
                error={mistakes.fields[`alt ${item.picture}`]}
              >
                {(control) => (
                  <Input
                    {...control}
                    name={`alt ${item.picture}`}
                    required
                    maxLength={200}
                    defaultValue={item.alt}
                  />
                )}
              </Field>
              {choices.length > 0 && (
                <Field label="Versions on it" error={mistakes.fields[`shows ${item.picture}`]}>
                  {(control) => (
                    <Select
                      {...control}
                      name={`shows ${item.picture}`}
                      defaultValue={item.field ? JSON.stringify([item.field, item.value]) : '[]'}
                    >
                      <option value="[]">All</option>
                      {choices.flatMap(({ id, label, choices: values }) =>
                        values.map((value) => (
                          <option key={`${id} ${value}`} value={JSON.stringify([id, value])}>
                            {`${label}: ${value}`}
                          </option>
                        )),
                      )}
                    </Select>
                  )}
                </Field>
              )}
              <div className="flex flex-wrap gap-4">
                {at > 0 && (
                  <Button kind="outline" disabled={uploading} onClick={() => moveUp(at)}>
                    Move up <span className="sr-only">picture {at + 1}</span>
                  </Button>
                )}
                <Button kind="ghost" disabled={uploading} onClick={() => remove(at)}>
                  Remove <span className="sr-only">picture {at + 1}</span>
                </Button>
              </div>
            </div>
          </li>
        ))}
      </ol>

      {items.length < MOST && (
        <Field
          label="Add pictures"
          hint={`JPEG, PNG, WebP or AVIF, best with 1280 pixels or more on one side. Up to ${MOST} pictures.`}
        >
          {(control) => (
            <input
              {...control}
              type="file"
              multiple
              accept={READABLE.join(',')}
              disabled={uploading}
              onChange={(event) => void add(event)}
              className="block h-11 w-full text-sm file:mr-4 file:h-11 file:rounded-md file:border file:border-solid file:border-input file:bg-background file:px-4 file:font-medium"
            />
          )}
        </Field>
      )}
      <p role="status" className="text-sm">
        {news}
      </p>
      {refused.length > 0 && (
        <FormAlert>
          {refused.map((text, at) => (
            <span key={at} className="block">
              {text}
            </span>
          ))}
        </FormAlert>
      )}
      <Button type="submit" pending={pending || leaving} disabled={uploading}>
        Save
      </Button>
    </form>
  )
}

/** One after another, so that a slow connection finishes at least the first ones. */
function useUpload(
  items: Item[],
  setItems: (items: Item[]) => void,
  setNews: (news: string) => void,
  name: string,
) {
  const [uploading, setUploading] = useState(false)
  const [refused, setRefused] = useState<string[]>([])

  async function add({ currentTarget: input }: ChangeEvent<HTMLInputElement>) {
    const files = [...(input.files ?? [])]
    const all = [...items]
    const problems: string[] = []
    setUploading(true)
    setNews('Uploading ...')
    for (const file of files) {
      try {
        if (all.length === MOST) throw new NoPicture(`A product has up to ${MOST} pictures.`)
        const { id, files: sizes } = await upload(await asJpeg(file))
        if (all.some(({ picture }) => picture === id))
          throw new NoPicture('It is in the list already.')
        all.push({ picture: id, files: sizes, alt: name, field: null, value: null })
        setItems([...all])
      } catch (error) {
        problems.push(
          `${file.name}: ${error instanceof NoPicture ? error.message : explain(error)}`,
        )
      }
    }
    setRefused(problems)
    setUploading(false)
    setNews(all.length > items.length ? 'Added. Press "Save" when the list is right.' : '')
    // So that the same file can be chosen again.
    input.value = ''
  }

  return { add, uploading, refused }
}

function upload(jpeg: Blob) {
  return unwrap(
    browserApi.POST('/api/v1/admin/media/pictures', {
      headers: { 'Content-Type': 'image/jpeg' },
      // The description of the API has no word for the bytes of a file, and calls them a text.
      body: jpeg as unknown as string,
      bodySerializer: (body) => body as unknown as Blob,
    }),
  )
}
