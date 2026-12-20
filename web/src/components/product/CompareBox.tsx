'use client'

import { Checkbox } from '@/components/ui/Field'
import { tick, useChoice, type Candidate } from '@/lib/chosen-to-compare'

/**
 * Chooses a product to be compared with others. Its place is there from the beginning, so nothing jumps when
 * our script arrives. Nobody could tick it before that, so nobody sees it before.
 */
export function CompareBox(product: Candidate) {
  const choice = useChoice()
  return (
    <div className={`noscript:hidden ${choice === null ? 'invisible' : ''}`}>
      <Checkbox
        checked={choice?.products.includes(product.slug) ?? false}
        onChange={() => tick(product)}
        label={
          <>
            Compare <span className="sr-only">{product.name}</span>
          </>
        }
      />
    </div>
  )
}
