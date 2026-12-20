import { readableMoment } from '@/lib/dates'
import { afterIt, signed, whatHappened, type StockLine } from '@/lib/stock'

interface Props {
  lines: StockLine[]
  /** The names of the admins in these lines, by the ids of their accounts. */
  names: ReadonlyMap<string, string>
}

/**
 * Every change of the stock of a version, newest first: what happened, the change, and the number in the
 * shop after it. Three columns, so that it fits a phone without scrolling sideways. Only for the server,
 * because of the times.
 */
export function StockHistory({ lines, names }: Props) {
  if (lines.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">
        Nothing yet. The first receipt starts the history.
      </p>
    )
  }
  return (
    <table className="w-full text-sm">
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          <th scope="col" className="py-2 pr-3 font-medium">
            What happened
          </th>
          <th scope="col" className="px-3 py-2 text-right font-medium">
            Change
          </th>
          <th scope="col" className="py-2 pl-3 text-right font-medium">
            After
          </th>
        </tr>
      </thead>
      <tbody className="divide-y divide-border">
        {lines.map((line) => (
          <tr key={line.id} className="align-top">
            {/* A long email address breaks anywhere, so the table fits a phone of 360 pixels. */}
            <td className="space-y-1 py-2 pr-3 wrap-anywhere">
              <p className="font-medium">{whatHappened(line)}</p>
              {line.note && <p>{line.note}</p>}
              <p className="text-muted-foreground">
                {`${readableMoment(line.at)}, ${who(line, names)}`}
              </p>
            </td>
            <td className="px-3 py-2 text-right whitespace-nowrap tabular-nums">{change(line)}</td>
            <td className="py-2 pl-3 text-right tabular-nums">{afterIt(line)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** Such as "+10", or "+2 held" for units that an order holds. */
function change({ changeOnHand, changeReserved }: StockLine): string {
  if (changeOnHand === 0) return `${signed(changeReserved)} held`
  return signed(changeOnHand)
}

function who({ admin }: StockLine, names: ReadonlyMap<string, string>): string {
  if (!admin) return 'the shop, for an order'
  return names.get(admin) ?? 'an account that no longer exists'
}
