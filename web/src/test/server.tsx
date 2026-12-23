import {
  cloneElement,
  createElement,
  Fragment,
  isValidElement,
  Suspense,
  type ReactElement,
  type ReactNode,
} from 'react'

type Async = (props: object) => Promise<ReactNode>
type Boundary = ReactElement<{ children?: ReactNode; fallback?: ReactNode }>

const isAsync = (type: unknown): type is Async =>
  typeof type === 'function' && type.constructor.name === 'AsyncFunction'

/*
 * jsdom renders no async Server Component, so a test of a page whose parts come on their own renders what these
 * make of it (#163). An async component given as a child of another is found; one that another component makes
 * inside its own body is not, so keep such parts direct children of the page's tree.
 */

/**
 * A page as the server sends it once everything has come: each async Server Component awaited, and each Suspense
 * boundary with what it waited for in the place of its fallback.
 */
export function asTheServerSendsIt(node: ReactNode): Promise<ReactNode> {
  return walk(node, async (boundary) =>
    createElement(Fragment, null, await asTheServerSendsIt(boundary.props.children)),
  )
}

/**
 * A page as the server sends it in parts: first everything outside the Suspense boundaries, with each boundary's
 * fallback in its place, and then each boundary's part, in the order of the page, as soon as that part alone has
 * come. A part that waits for another is a mistake that this shows.
 */
export async function inParts(
  node: ReactNode,
): Promise<{ first: ReactNode; parts: Promise<ReactNode>[] }> {
  const parts: Promise<ReactNode>[] = []
  const first = await walk(node, (boundary) => {
    parts.push(asTheServerSendsIt(boundary.props.children))
    return walk(boundary.props.fallback, () => Promise.resolve(null))
  })
  return { first, parts }
}

async function walk(
  node: ReactNode,
  atBoundary: (boundary: Boundary) => Promise<ReactNode>,
): Promise<ReactNode> {
  if (Array.isArray(node)) {
    return Promise.all((node as readonly ReactNode[]).map((one) => walk(one, atBoundary)))
  }
  if (!isValidElement(node)) return node
  const element = node as Boundary
  if (isAsync(element.type)) return walk(await element.type(element.props), atBoundary)
  if (element.type === Suspense) return atBoundary(element)
  const children = element.props.children
  if (children === undefined) return element
  const resolved = await walk(children, atBoundary)
  const parts = Array.isArray(children) ? (resolved as ReactNode[]) : [resolved]
  return cloneElement(element, undefined, ...parts)
}
