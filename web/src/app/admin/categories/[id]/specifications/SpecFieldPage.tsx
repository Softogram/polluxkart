import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import type { Route } from 'next'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { AdminFrame } from '../../../AdminFrame'
import { Box } from '../../../Look'
import { PageTitle } from '../../../PageTitle'
import { DeleteSpecField } from '../../DeleteSpecField'
import { SpecFieldForm } from '../../SpecFieldForm'

/** To add a specification to a category, or to change the one with this id. Both are ids. */
export async function SpecFieldPage({ category, field }: { category: string; field?: string }) {
  let found
  try {
    found = await unwrap(
      serverApi.GET('/api/v1/admin/catalog/categories/{id}', {
        params: { path: { id: category } },
      }),
    )
  } catch (error) {
    const page = `/admin/categories/${category}/specifications/${field ?? 'new'}`
    return <PageFailed error={error} page={page} />
  }
  const known = found.fields.find(({ id }) => id === field)
  if (field && !known) notFound()

  return (
    <AdminFrame>
      <PageTitle
        crumbs={[
          { href: '/admin/categories', text: 'Categories' },
          { href: `/admin/categories/${category}` as Route, text: found.category.name },
        ]}
        title={known ? `Change ${known.label}` : 'Add a specification'}
        line={`What shoppers read about each product of ${found.category.name}.`}
      />
      <SpecFieldForm
        category={category}
        field={known}
        groups={[...new Set(found.fields.map(({ group }) => group))]}
      />
      {known && (
        <Box title="If it must go">
          <p className="text-sm">Only while no product has a value of it.</p>
          <DeleteSpecField category={category} field={known} />
        </Box>
      )}
    </AdminFrame>
  )
}
