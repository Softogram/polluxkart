import type { Route } from 'next'
import type { components } from './api/schema'

type Schemas = components['schemas']
export type ShownProduct = Schemas['ProductView']
export type Version = Schemas['ProductVersion']
type Picture = Schemas['ProductVersionPicture']

/**
 * The page of a product, or of one of its versions. A choice is written as in the filters of a list, such as
 * "colour:Blue", so a list can hand on what somebody looks for.
 */
export function pageOfProduct(slug: string, choices: string[] = []): Route {
  const asked = new URLSearchParams(choices.map((choice) => ['spec', choice]))
  return (asked.size === 0 ? `/p/${slug}` : `/p/${slug}?${asked}`) as Route
}

/**
 * What makes this version different from the others. A category can begin to ask for one more choice, and the
 * versions from before do not have it. Then nothing stands behind its name.
 */
export const choicesOf = ({ options }: ShownProduct, version: Version): string[] =>
  options.map(({ key }) => `${key}:${version.options[key] ?? ''}`)

/**
 * The version that fits most of what somebody asks for. Anybody can write an address, so it may ask for
 * something that we never sold, or for nothing at all. Then it is the cheapest one, as in lists.
 */
export const versionFor = (product: ShownProduct, asked: string[]): Version =>
  closest(product, product.versions, asked)

/** All values of a choice, each with the version that somebody gets who takes it instead. */
export function otherVersions(product: ShownProduct, now: Version, key: string) {
  const { values } = product.options.find((option) => option.key === key)!
  return [...values, undefined].flatMap((value) => {
    const having = product.versions.filter(({ options }) => options[key] === value)
    if (having.length === 0) return []
    const version = closest(product, having, choicesOf(product, now))
    // Not every colour comes in every size. Nobody should get another size without noticing.
    const changed = product.options.flatMap((option) =>
      option.key !== key && version.options[option.key] !== now.options[option.key]
        ? (version.options[option.key] ?? [])
        : [],
    )
    return [{ value, version, changed }]
  })
}

/** Of several that fit equally well, the first one, and the API names the cheapest first. */
function closest(product: ShownProduct, versions: Version[], asked: string[]): Version {
  const fitting = (version: Version) =>
    choicesOf(product, version).filter((choice) => asked.includes(choice)).length
  return versions.toSorted((one, other) => fitting(other) - fitting(one))[0]!
}

/**
 * The pictures of this version first, then those of all versions. A blue phone never stands on the page of the
 * black one, unless there is nothing else to show.
 */
export function picturesOf(
  { pictures }: ShownProduct,
  version: Version,
): { pictures: Picture[]; areOfOthers: boolean } {
  const showsAll = ({ key }: Picture) => key == null
  const own = pictures.filter(({ key, value }) => key != null && version.options[key] === value)
  const fitting = [...own, ...pictures.filter(showsAll)]
  return fitting.length > 0
    ? { pictures: fitting, areOfOthers: false }
    : { pictures, areOfOthers: true }
}

/** Such as "Samsung Galaxy A56". Some names begin with the brand already. */
export function fullName({ brand, name }: ShownProduct): string {
  const isNamed = name.toLowerCase().startsWith(brand.name.toLowerCase())
  return isNamed ? name : `${brand.name} ${name}`
}
