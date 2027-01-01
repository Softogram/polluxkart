import { Banknote, Package, ReceiptIndianRupee } from 'lucide-react'
import type { Metadata } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { buttonStyle } from '@/components/ui/Button'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import {
  aboveTheLimit,
  areasWithCash,
  cashHint,
  ruleInWords,
  tilesOf,
} from '@/lib/cash-on-delivery'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { Box, Columns, Reads, RuleNow, Slip } from '../Look'
import { PageTitle } from '../PageTitle'
import { CashForm } from './CashForm'

export const metadata: Metadata = {
  title: 'Cash on Delivery',
  description: `How much one order may cost in cash at ${SHOP_NAME}, how many a shopper may have at once, and its fee.`,
}

const ICONS = { most: Banknote, atOnce: Package, fee: ReceiptIndianRupee }

/**
 * The rule of cash on delivery for the whole shop, which the checkout and placing an order apply: the rule in words,
 * its three questions, and beside them what shoppers read, what the law asks and where cash is offered (look B of
 * #427). The areas are asked only for how many offer cash, so a page without them still stands.
 */
export default async function CashOnDeliveryPage() {
  // Both questions leave at once. Only the rule is needed for the page to stand.
  const areas = serverApi.GET('/api/v1/admin/inventory/delivery-areas').then(
    (answer) => answer.data ?? null,
    () => null,
  )
  let rule
  try {
    rule = await unwrap(serverApi.GET('/api/v1/admin/checkout/cash-on-delivery'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/cash-on-delivery" />
  }
  const offering = (await areas)?.items.filter((area) => area.cashOnDelivery).length

  return (
    <AdminFrame>
      <PageTitle title="Cash on Delivery" line="When shoppers may pay the courier at the door." />
      <RuleNow
        words={ruleInWords(rule)}
        tiles={tilesOf(rule).map(({ label, value, kind }) => ({ label, value, icon: ICONS[kind] }))}
      />
      <Columns
        side={
          <>
            <Reads title="What shoppers read at checkout">
              <Slip>
                <p className="font-semibold">Cash on Delivery</p>
                <p>{cashHint(rule.feePaise)}</p>
              </Slip>
              <Slip>
                <p className="font-semibold">Above the highest total</p>
                <p>{aboveTheLimit(rule, 'Please pay online.')}</p>
              </Slip>
            </Reads>
            <Box title="What the law asks">
              <p className="text-sm">
                The orders at once times the highest total stay below ₹2 lakh, because India&apos;s
                income tax law forbids taking ₹2 lakh or more in cash from one person.
              </p>
            </Box>
            <Box title="Where cash is offered">
              <p className="text-sm">
                {offering === undefined ? '' : `${areasWithCash(offering)} `}That is set area by
                area.
              </p>
              <Link
                href="/admin/delivery-areas"
                className={buttonStyle({ kind: 'outline', size: 'phoneWide' })}
              >
                To the delivery areas
              </Link>
            </Box>
          </>
        }
      >
        <CashForm rule={rule} />
      </Columns>
    </AdminFrame>
  )
}
