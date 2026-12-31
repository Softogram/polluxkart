import { CornerDownRight, Plus, Tags } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Link from 'next/link'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty } from '@/components/states/States'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { asTree, percentOf, type Category } from '@/lib/category'
import { ICONS } from '@/lib/category-icons'
import { SHOP_NAME } from '@/lib/shop'
import type { ShownCategory } from '@/lib/shown-categories'
import { AdminFrame } from '../AdminFrame'
import { CARDS, MainLink, TABLE, TD, TD_NUMBER, TH, TH_NUMBER, Thumb } from '../Look'
import { PageTitle } from '../PageTitle'
import { onSaleIn, shownIfAny } from './read'

export const metadata: Metadata = {
  title: 'Categories',
  description: `The categories of ${SHOP_NAME}, for the people who run it.`,
}

/**
 * Every category in one table, those inside below the one that they stand in, with what the shop shows of each:
 * how many products are on sale, and its face on the front page. Both come from the shop's own list of
 * categories, which holds only those with something on sale (#436).
 */
export default async function CategoriesPage() {
  let categories, shown
  try {
    ;[{ items: categories }, shown] = await Promise.all([
      unwrap(serverApi.GET('/api/v1/admin/catalog/categories')),
      shownIfAny(),
    ])
  } catch (error) {
    return <PageFailed error={error} page="/admin/categories" />
  }
  const tree = asTree(categories)

  return (
    <AdminFrame>
      <PageTitle
        title="Categories"
        line="Every product stands in one. The front page shows those with something on sale."
        aside={
          categories.length > 0 && (
            <MainLink href="/admin/categories/new">
              <Plus aria-hidden />
              Add a category
            </MainLink>
          )
        }
      />
      {categories.length === 0 ? (
        <Empty
          icon={Tags}
          title="No category yet"
          next={{ href: '/admin/categories/new', text: 'Add a category' }}
        >
          Every product stands in a category, so begin here. Phones could be the first one.
        </Empty>
      ) : (
        <>
          {shown === null && (
            <p className="rounded-md border border-warning px-4 py-3 text-sm">
              What the shop shows of each category could not be read just now. Load the page again
              in a minute.
            </p>
          )}
          <Table tree={tree} shown={shown} />
          <Cards tree={tree} shown={shown} />
        </>
      )}
    </AdminFrame>
  )
}

type Tree = ReturnType<typeof asTree>

/** What the front page shows of a category at the top. */
function FrontPage({ category, shown }: { category: Category; shown: ShownCategory[] | null }) {
  if (shown === null) return <>Not known</>
  const face = shown.find(({ slug }) => slug === category.slug)
  if (!face) return <>Not shown, nothing is on sale</>
  if (face.picture) return <>A picture</>
  if (!face.icon) return <>A parcel, no icon or picture yet</>
  const { Drawing, words } = ICONS[face.icon]
  return (
    <span className="inline-flex items-center gap-2">
      <Drawing aria-hidden className="size-5 text-secondary-foreground" />
      {`${words}, an icon, no picture yet`}
    </span>
  )
}

const tax = ({ hsnCode, gstRateBps }: Category) => ({
  hsn: hsnCode ?? 'None',
  gst: gstRateBps == null ? 'None' : `${percentOf(gstRateBps)}%`,
})

const pageOf = ({ id }: Category) => `/admin/categories/${id}` as Route

function pictureOf(category: Category, shown: ShownCategory[] | null) {
  return shown?.find(({ slug }) => slug === category.slug)?.picture ?? null
}

/** On a laptop: one row for each category, those inside it below it. */
function Table({ tree, shown }: { tree: Tree; shown: ShownCategory[] | null }) {
  return (
    <table className={TABLE}>
      <caption className="sr-only">Categories</caption>
      <thead>
        <tr>
          <th scope="col" className={TH}>
            Category
          </th>
          <th scope="col" className={TH_NUMBER}>
            On sale
          </th>
          <th scope="col" className={TH}>
            HSN code
          </th>
          <th scope="col" className={TH_NUMBER}>
            GST
          </th>
          <th scope="col" className={TH}>
            On the front page
          </th>
        </tr>
      </thead>
      <tbody>
        {tree.flatMap(({ top, inside }) => [
          <tr key={top.id}>
            <td className={TD}>
              <div className="flex items-center gap-3">
                <Thumb picture={pictureOf(top, shown)} size="row" />
                <span className="font-semibold wrap-anywhere">
                  <TextLink href={pageOf(top)} standsAlone>
                    {top.name}
                  </TextLink>
                </span>
              </div>
            </td>
            <td className={TD_NUMBER}>{onSaleIn(top, shown)}</td>
            <td className={TD}>{tax(top).hsn}</td>
            <td className={TD_NUMBER}>{tax(top).gst}</td>
            <td className={TD}>
              <FrontPage category={top} shown={shown} />
            </td>
          </tr>,
          ...inside.map((category) => (
            <tr key={category.id}>
              <td className={TD}>
                <div className="flex items-center gap-2 pl-14">
                  <CornerDownRight aria-hidden className="size-4 shrink-0 text-muted-foreground" />
                  <span className="wrap-anywhere">
                    <TextLink href={pageOf(category)} standsAlone>
                      {category.name}
                    </TextLink>
                    <span className="sr-only">{`, inside ${top.name}`}</span>
                  </span>
                </div>
              </td>
              <td className={TD_NUMBER}>{onSaleIn(category, shown)}</td>
              <td className={TD}>{tax(category).hsn}</td>
              <td className={TD_NUMBER}>{tax(category).gst}</td>
              <td className={TD}>
                <span className="text-muted-foreground">As {top.name}</span>
              </td>
            </tr>
          )),
        ])}
      </tbody>
    </table>
  )
}

/** On a phone: a card for each category at the top, with those inside it. */
function Cards({ tree, shown }: { tree: Tree; shown: ShownCategory[] | null }) {
  return (
    <ul aria-label="Categories" className={CARDS}>
      {tree.map(({ top, inside }) => (
        <li key={top.id} className="space-y-3 p-4 text-sm">
          <div className="relative flex items-center gap-3">
            <Thumb picture={pictureOf(top, shown)} size="card" />
            <div className="min-w-0 space-y-1">
              {/* In a span, so that the link stays a part of the text: the whole card is what a thumb hits. */}
              <span className="wrap-anywhere">
                <Link
                  href={pageOf(top)}
                  className="font-semibold text-foreground underline decoration-primary-dark underline-offset-4 before:absolute before:inset-0"
                >
                  {top.name}
                </Link>
              </span>
              <p>{`${onSaleIn(top, shown)} on sale · HSN ${tax(top).hsn} · GST ${tax(top).gst}`}</p>
              <p className="text-muted-foreground">
                <FrontPage category={top} shown={shown} />
              </p>
            </div>
          </div>
          {inside.length > 0 && (
            <ul aria-label={`Inside ${top.name}`} className="space-y-1 border-t border-border pt-2">
              {inside.map((category) => (
                <li key={category.id} className="flex items-center justify-between gap-3">
                  <span className="flex min-w-0 items-center gap-2">
                    <CornerDownRight
                      aria-hidden
                      className="size-4 shrink-0 text-muted-foreground"
                    />
                    <TextLink href={pageOf(category)} standsAlone>
                      {category.name}
                    </TextLink>
                  </span>
                  <span className="tabular-nums">{`${onSaleIn(category, shown)} on sale`}</span>
                </li>
              ))}
            </ul>
          )}
        </li>
      ))}
    </ul>
  )
}
