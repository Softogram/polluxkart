import { choiceInWords } from '@/lib/product'
import type { ShownProduct } from '@/lib/product-page'

type Specification = ShownProduct['specifications'][number]

/**
 * What is known about a product, below the headings of its category. What nobody has told us says so, because a
 * gap could also mean "no".
 */
export function Specifications({ specifications }: Pick<ShownProduct, 'specifications'>) {
  return (
    <table className="w-full table-fixed text-sm">
      <colgroup>
        <col className="w-2/5 sm:w-1/3" />
        <col />
      </colgroup>
      {inGroups(specifications).map(([group, facts]) => (
        <tbody key={group}>
          <tr>
            <th
              scope="rowgroup"
              colSpan={2}
              className="pt-4 pb-2 text-left text-base font-semibold break-words"
            >
              {group}
            </th>
          </tr>
          {facts.map(({ label, value, ...kind }) => (
            <tr key={label} className="border-t border-border align-top">
              <th
                scope="row"
                className="py-2 pr-4 text-left font-normal break-words text-muted-foreground"
              >
                {label}
              </th>
              <td className={`py-2 break-words ${value == null ? 'text-muted-foreground' : ''}`}>
                {value == null ? 'Not specified' : choiceInWords(kind, value)}
              </td>
            </tr>
          ))}
        </tbody>
      ))}
    </table>
  )
}

/** A group stands where its first specification stands, also when an admin added another one much later. */
function inGroups(specifications: Specification[]): [group: string, Specification[]][] {
  return [...Map.groupBy(specifications, ({ group }) => group)]
}
