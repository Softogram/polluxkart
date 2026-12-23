import type { Metadata } from 'next'
import { SHOP_NAME } from '@/lib/shop'
import { SpecFieldPage } from '../SpecFieldPage'

export const metadata: Metadata = {
  title: 'Change a specification',
  description: `Change a specification of a category of ${SHOP_NAME}, for the people who run it.`,
}

export default async function ChangeSpecFieldPage({
  params,
}: PageProps<'/admin/categories/[id]/specifications/[field]'>) {
  const { id, field } = await params
  return <SpecFieldPage category={id} field={field} />
}
