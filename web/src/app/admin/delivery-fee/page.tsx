import { Gift, Truck } from 'lucide-react'
import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { checkoutLinesOf, ruleInWords, tilesOf } from '@/lib/delivery-fee'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { Columns, Reads, RuleNow, Slip } from '../Look'
import { PageTitle } from '../PageTitle'
import { FeeForm } from './FeeForm'

export const metadata: Metadata = {
  title: 'Delivery fee',
  description: `What an order at ${SHOP_NAME} pays for delivery, and from which value it is free.`,
}

/**
 * The rule of the delivery fee for the whole shop, which only the checkout applies: the rule in words at the top,
 * then its two questions with what shoppers read at checkout beside them (look B of #427).
 */
export default async function DeliveryFeePage() {
  let rule
  try {
    rule = await unwrap(serverApi.GET('/api/v1/admin/checkout/delivery-fee'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/delivery-fee" />
  }

  return (
    <AdminFrame>
      <PageTitle title="Delivery fee" line="What an order pays for delivery, in the whole shop." />
      <RuleNow
        words={ruleInWords(rule)}
        tiles={tilesOf(rule).map(({ label, value, isFree }) => ({
          label,
          value,
          icon: isFree ? Gift : Truck,
        }))}
      />
      <Columns
        side={
          <Reads title="What shoppers read at checkout">
            {checkoutLinesOf(rule).map(({ when, delivery, note }) => (
              <Slip key={when}>
                <p className="font-semibold">{when}</p>
                <p className="flex justify-between gap-3">
                  <span>Delivery</span>
                  <span className="tabular-nums">{delivery}</span>
                </p>
                {note && <p className="text-muted-foreground">{note}</p>}
              </Slip>
            ))}
          </Reads>
        }
      >
        <FeeForm rule={rule} />
      </Columns>
    </AdminFrame>
  )
}
