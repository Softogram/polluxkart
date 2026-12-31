'use client'

import type { Route } from 'next'
import { FormAlert } from '@/components/ui/Field'
import { Button } from '@/components/ui/Button'
import { useListChange } from '@/components/ui/useListChange'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { Product, Sku } from '@/lib/product'
import { DeleteButton } from '../DeleteButton'

/** Puts a product on sale, or takes it off. */
export function SaleButton({ product }: { product: Product }) {
  const { change, mistake, news, pending } = useListChange()
  const params = { path: { id: product.id }, query: { version: product.version } }
  const isOnSale = product.status === 'PUBLISHED'

  const pressed = () =>
    isOnSale
      ? change(
          () => unwrap(browserApi.POST('/api/v1/admin/catalog/products/{id}/archive', { params })),
          'Shoppers do not find it any more.',
        )
      : change(
          () => unwrap(browserApi.POST('/api/v1/admin/catalog/products/{id}/publish', { params })),
          'Shoppers can see it now.',
        )

  return (
    <div className="space-y-4">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <div className="flex flex-wrap items-center gap-4">
        <Button
          kind={isOnSale ? 'outline' : 'primary'}
          pending={pending}
          disabled={!isOnSale && product.missing.length > 0}
          onClick={pressed}
        >
          {isOnSale ? 'Take it off sale' : 'Put it on sale'}
        </Button>
        <p role="status" className="text-sm">
          {news}
        </p>
      </div>
    </div>
  )
}

/** Only for a product that shoppers never saw. Before that, it is a draft, and is called so. */
export function DeleteProduct({ product: { id, name, version, status } }: { product: Product }) {
  const params = { path: { id }, query: { version } }
  return (
    <DeleteButton
      what={status === 'DRAFT' ? 'draft' : 'product'}
      remove={() => unwrap(browserApi.DELETE('/api/v1/admin/catalog/products/{id}', { params }))}
      list="/admin/products"
    >
      {name} will be gone, with all its versions.
    </DeleteButton>
  )
}

export function DeleteSku({
  product: { id, version, status },
  sku,
}: {
  product: Product
  sku: Sku
}) {
  const params = { path: { id, sku: sku.id }, query: { version } }
  return (
    <DeleteButton
      what="version"
      remove={() =>
        unwrap(browserApi.DELETE('/api/v1/admin/catalog/products/{id}/skus/{sku}', { params }))
      }
      list={
        (status === 'DRAFT' ? `/admin/products/${id}/versions` : `/admin/products/${id}`) as Route
      }
    >
      {sku.code} will be gone.
    </DeleteButton>
  )
}
