import type { Route } from 'next'
import { Badge } from '@/components/ui/Badge'
import { STATUS } from '@/lib/product'
import { PageTitle } from '../PageTitle'
import type { readProduct } from './read'
import { Stepper } from './Stepper'
import type { Step } from './steps'

interface Props {
  found: Awaited<ReturnType<typeof readProduct>>
  step: Step
  /** Of the page of a product that was on sale, such as "Pictures of Galaxy A56". */
  title: string
  /** One quiet line below the title. */
  line: string
}

/**
 * The top of a page of one part of a product. A draft has its name with "Draft" and the five steps; a product
 * that was on sale has the title of the page, below where it stands.
 */
export function StepTitle({ found: { product, facts }, step, title, line }: Props) {
  const crumbs: { href: Route; text: string }[] = [{ href: '/admin/products', text: 'Products' }]
  if (product.status !== 'DRAFT') {
    return (
      <PageTitle
        crumbs={[...crumbs, { href: `/admin/products/${product.id}` as Route, text: product.name }]}
        title={title}
        line={line}
      />
    )
  }
  const { text, badge } = STATUS.DRAFT
  return (
    <>
      <PageTitle
        crumbs={crumbs}
        title={product.name}
        beside={<Badge kind={badge}>{text}</Badge>}
        line={line}
      />
      <Stepper product={product} facts={facts} now={step} />
    </>
  )
}
