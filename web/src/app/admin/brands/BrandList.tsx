'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { FormAlert } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { useListChange } from '@/components/ui/useListChange'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { CARDS, TABLE, TD, TH } from '../Look'
import type { Brand } from './BrandForm'

/**
 * Every brand with its web address, to rename it on its page or delete it here. The list says what it deleted,
 * because the row and its button are gone then.
 */
export function BrandList({ brands }: { brands: Brand[] }) {
  const { change, heading, mistake, news, pending } = useListChange()
  const [asked, setAsked] = useState<Brand>()
  const confirmed = () => {
    if (!asked) return
    const { id, name } = asked
    setAsked(undefined)
    change(
      () =>
        unwrap(
          browserApi.DELETE('/api/v1/admin/catalog/brands/{id}', { params: { path: { id } } }),
        ),
      `${name} is deleted.`,
    )
  }
  const actions = (brand: Brand) => (
    <div className="flex flex-wrap items-center gap-2">
      <TextLink href={`/admin/brands/${brand.id}`} standsAlone>
        Rename <span className="sr-only">{brand.name}</span>
      </TextLink>
      <Button kind="ghost" disabled={pending} onClick={() => setAsked(brand)}>
        Delete <span className="sr-only">{brand.name}</span>
      </Button>
    </div>
  )

  return (
    <section aria-labelledby="brands" className="space-y-4">
      <h2
        id="brands"
        ref={heading}
        tabIndex={-1}
        className="font-heading text-xl font-semibold outline-none"
      >
        {brands.length === 0
          ? 'No brand yet'
          : brands.length === 1
            ? 'One brand'
            : `${brands.length.toLocaleString('en-IN')} brands`}
      </h2>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {brands.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          Every product has a brand. Add those that you sell, in the box above.
        </p>
      ) : (
        <>
          <table className={TABLE}>
            <caption className="sr-only">Brands, from A to Z</caption>
            <thead>
              <tr>
                {['Brand', 'Web address', 'Change'].map((head) => (
                  <th key={head} scope="col" className={TH}>
                    {head}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {brands.map((brand) => (
                <tr key={brand.id}>
                  <td className={`${TD} font-medium wrap-anywhere`}>{brand.name}</td>
                  <td className={`${TD} wrap-anywhere text-muted-foreground`}>
                    {`/brands/${brand.slug}`}
                  </td>
                  <td className={TD}>{actions(brand)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <ul aria-label="Brands, from A to Z" className={CARDS}>
            {brands.map((brand) => (
              <li key={brand.id} className="space-y-1 p-4 text-sm">
                <p className="font-medium wrap-anywhere">{brand.name}</p>
                <p className="wrap-anywhere text-muted-foreground">{`/brands/${brand.slug}`}</p>
                {actions(brand)}
              </li>
            ))}
          </ul>
        </>
      )}
      <p role="status" className="text-sm">
        {news}
      </p>
      <ConfirmDialog
        open={asked !== undefined}
        title="Delete this brand?"
        confirm="Delete the brand"
        onConfirm={confirmed}
        onClose={() => setAsked(undefined)}
      >
        {asked && `${asked.name} will be gone, and links to it will stop working.`}
      </ConfirmDialog>
    </section>
  )
}
