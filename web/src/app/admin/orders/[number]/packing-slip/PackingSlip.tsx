import { LogoPicture } from '@/components/brand/Logo'
import { linesOf, readablePhone } from '@/lib/address'
import { readableDay } from '@/lib/dates'
import { itemsIn } from '@/lib/items'
import type { ShownSeller } from '@/lib/seller'
import { SHOP_NAME } from '@/lib/shop'
import type { AdminOrder } from '../../words'
import { lineName, missingLine } from './slip'

interface Props {
  /** Only what the slip shows: never a price, a total, a tax or the way to pay. */
  order: Pick<AdminOrder, 'number' | 'placedAt' | 'deliverTo' | 'lines' | 'units'>
  of: 'sale' | 'replacement'
  /** Whom to tell when something is missing, once admins typed in who sells. */
  care: ShownSeller['customerCare'] | null
}

/**
 * The packing slip of one order (#454), as the drawing of #423 shows it: the shop, the order, where it goes, and each
 * line with a box to tick and how many. On a screen it is a sheet of its own; on paper it fills an A4 sheet between
 * its margins, and a line never breaks across two sheets. It is ink on white, so it prints the same without colour.
 */
export function PackingSlip({ order, of, care }: Props) {
  const { deliverTo } = order
  return (
    <section
      aria-label="The slip"
      className="mx-auto w-full max-w-4xl space-y-6 rounded-xl border border-border bg-card p-5 text-foreground shadow-sm sm:p-8 print:max-w-none print:rounded-none print:border-0 print:p-0 print:shadow-none"
    >
      <div className="flex items-start justify-between gap-4 border-b-2 border-foreground pb-4">
        <div className="flex items-center gap-2">
          <LogoPicture form="oneColour" size={36} aria-hidden className="shrink-0" />
          <span className="font-heading text-xl font-bold">{SHOP_NAME}</span>
        </div>
        <div className="text-right">
          <p className="font-heading text-2xl font-bold">Packing slip</p>
          {of === 'replacement' && <p className="text-sm font-semibold">of the replacement</p>}
        </div>
      </div>

      <div className="grid gap-6 sm:grid-cols-2 print:grid-cols-2">
        <div className="space-y-1">
          <p className="font-heading text-2xl font-bold wrap-anywhere">Order {order.number}</p>
          <p className="text-sm">Placed {readableDay(order.placedAt)}</p>
        </div>
        <div className="space-y-1">
          <h2 className="text-sm font-semibold">Deliver to</h2>
          <address className="text-sm/6 not-italic wrap-anywhere">
            <span className="block text-base font-semibold">{deliverTo.name}</span>
            {linesOf(deliverTo).map((line, place) => (
              <span key={place} className="block">
                {line}
              </span>
            ))}
            <span className="block">Phone {readablePhone(deliverTo.phone)}</span>
          </address>
        </div>
      </div>

      <div className="space-y-2">
        <div className="flex items-baseline justify-between gap-4">
          <h2 id="in-the-box" className="font-heading text-lg font-semibold">
            What goes in the box
          </h2>
          <p className="text-sm font-semibold">{itemsIn(order.units)}</p>
        </div>
        <table aria-labelledby="in-the-box" className="w-full border-collapse text-sm">
          <thead>
            <tr className="border-b-2 border-foreground text-left">
              <th scope="col" className="w-16 py-2 pr-3 font-semibold">
                Packed
              </th>
              <th scope="col" className="py-2 pr-3 font-semibold">
                Product
              </th>
              <th scope="col" className="w-20 py-2 text-right font-semibold">
                How many
              </th>
            </tr>
          </thead>
          <tbody>
            {order.lines.map((line, place) => (
              <tr key={place} className="break-inside-avoid border-b border-foreground/30">
                <td className="py-2 pr-3 align-top">
                  {/* An empty square to tick with a pen. */}
                  <span
                    aria-hidden
                    className="block size-5 rounded-sm border-2 border-foreground"
                  />
                </td>
                <td className="py-2 pr-3 align-top wrap-anywhere">
                  <span className="mr-2 text-xs font-semibold tracking-wide uppercase">
                    {line.brand}
                  </span>
                  <span className="font-medium">{lineName(line)}</span>
                </td>
                <td className="py-2 text-right align-top font-heading text-xl font-bold">
                  {line.quantity}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {care && <p className="text-sm">{missingLine(care)}</p>}
    </section>
  )
}
