import type { Metadata } from 'next'
import { SHOP_NAME } from '@/lib/shop'
import { SpecFieldPage } from '../SpecFieldPage'

export const metadata: Metadata = {
  title: 'Add a specification',
  description: `Add a specification to a category of ${SHOP_NAME}, for the people who run it.`,
}

export default async function NewSpecFieldPage({
  params,
}: PageProps<'/admin/categories/[id]/specifications/new'>) {
  return <SpecFieldPage category={(await params).id} />
}
