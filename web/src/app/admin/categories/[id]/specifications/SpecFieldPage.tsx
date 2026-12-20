import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { AdminFrame } from '../../../AdminFrame'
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
      <h1 className="text-2xl font-bold break-words">
        {known ? `Change ${known.label}` : `Add a specification to ${found.category.name}`}
      </h1>
      <SpecFieldForm
        category={category}
        field={known}
        groups={[...new Set(found.fields.map(({ group }) => group))]}
      />
      <p className="text-sm">
        <TextLink href={`/admin/categories/${category}`}>Back to {found.category.name}</TextLink>
      </p>
    </AdminFrame>
  )
}
