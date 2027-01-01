import { Check } from 'lucide-react'
import Link from 'next/link'
import type { SpecField } from '@/lib/category'
import type { Product } from '@/lib/product'
import { isDone, stepAddress, STEPS, type Step } from './steps'

interface Props {
  /** Null while the product is not added yet: then only the first step can be open. */
  product: Product | null
  facts: SpecField[]
  now: Step
}

/**
 * The five steps of a draft. On a laptop a row of circles with their names: a tick on deep teal when done, the
 * number on teal where you are, an outline when to come. On a phone "Step 2 of 5" above five bars. Each step
 * leads to its page, once the product is added.
 */
/** Each look on its own, so that a text stands only on its own ground. */
const CIRCLES = {
  now: 'bg-primary text-foreground',
  // White on deep teal, as large as a part that is not text: the tick is a drawing (#426).
  done: 'bg-primary-dark text-primary-foreground',
  'to do': 'border-2 border-border text-muted-foreground',
} as const

export function Stepper({ product, facts, now }: Props) {
  return (
    <nav aria-label="Steps" className="space-y-2">
      <p className="text-sm font-medium lg:hidden">{`Step ${now + 1} of ${STEPS.length}: ${STEPS[now].name}`}</p>
      <ol className="flex gap-1 lg:gap-3">
        {STEPS.map(({ name }, at) => {
          const step = at as Step
          const state =
            step === now ? 'now' : product && isDone(step, product, facts) ? 'done' : 'to do'
          const inside = (
            <>
              <span
                aria-hidden
                className={`h-1.5 w-full rounded-full lg:hidden ${state === 'now' ? 'bg-primary' : state === 'done' ? 'bg-primary-dark' : 'bg-border'}`}
              />
              <span
                aria-hidden
                className={`hidden size-7 shrink-0 items-center justify-center rounded-full text-sm font-semibold lg:flex ${CIRCLES[state]}`}
              >
                {state === 'done' ? <Check className="size-4" /> : at + 1}
              </span>
              <span className={`sr-only lg:not-sr-only ${state === 'now' ? 'font-semibold' : ''}`}>
                {name}
              </span>
              <span className="sr-only">{`, ${state}`}</span>
            </>
          )
          const look = 'flex min-h-11 w-full items-center gap-2 text-sm lg:w-auto'
          return (
            <li key={name} className="flex min-w-0 flex-1 items-center gap-3 lg:flex-none">
              {product && step !== now ? (
                <Link
                  href={stepAddress(product.id, step)}
                  className={`${look} text-foreground hover:underline`}
                >
                  {inside}
                </Link>
              ) : (
                <span aria-current={step === now ? 'step' : undefined} className={look}>
                  {inside}
                </span>
              )}
              {at < STEPS.length - 1 && (
                <span aria-hidden className="hidden h-px w-8 bg-border lg:block" />
              )}
            </li>
          )
        })}
      </ol>
    </nav>
  )
}
