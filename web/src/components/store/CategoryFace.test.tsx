// @vitest-environment jsdom
import { cleanup, render } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { ICON_NAMES, ICONS, PARCEL } from '@/lib/category-icons'
import { CategoryFace } from './CategoryFace'

// F1 to F4 of docs/design/test/issue-437-category-tiles.md.

afterEach(cleanup)

const PICTURE = {
  files: [
    { address: 'https://media.example/tall-320.jpg', width: 180, height: 320 },
    { address: 'https://media.example/tall-640.jpg', width: 360, height: 640 },
    { address: 'https://media.example/tall-1280.jpg', width: 720, height: 1280 },
  ],
}

const drawn = (look: Parameters<typeof CategoryFace>[0]['category'], place: 'tile' | 'menu') =>
  render(<CategoryFace category={look} place={place} />).container.firstElementChild!

const drawingOf = (face: Element) => face.querySelector('svg')?.getAttribute('class') ?? ''

it('shows the picture whole on sage, also a tall one, with the icon left out', () => {
  const face = drawn({ icon: 'PHONE', picture: PICTURE }, 'tile')

  expect(face.className).toContain('bg-secondary')
  const picture = face.querySelector('img')!
  // Each file by its longer side, which is the height here.
  expect(picture.getAttribute('srcset')).toBe(
    'https://media.example/tall-320.jpg 320w, https://media.example/tall-640.jpg 640w, https://media.example/tall-1280.jpg 1280w',
  )
  expect(picture.getAttribute('src')).toBe('https://media.example/tall-1280.jpg')
  expect([picture.getAttribute('width'), picture.getAttribute('height')]).toEqual(['720', '1280'])
  // Whole, and nothing of its own around it: a white ground would make a white box on the sage.
  expect(picture.className).toContain('object-contain')
  expect(picture.className).not.toMatch(/\bbg-/)
  expect(picture.getAttribute('alt')).toBe('')
  expect(face.querySelector('svg')).toBeNull()
})

/** The drawing as Lucide draws it, to compare with what the face drew. */
function asDrawn(Drawing: (typeof ICONS)[keyof typeof ICONS]['Drawing']) {
  const { container } = render(<Drawing />)
  const drawing = container.querySelector('svg')!.innerHTML
  cleanup()
  return drawing
}

it('draws each of the 24 icons thin and in deep teal until there is a picture, and a parcel for none', () => {
  for (const name of ICON_NAMES) {
    const expected = asDrawn(ICONS[name].Drawing)
    const drawing = drawn({ icon: name, picture: null }, 'tile').querySelector('svg')!
    expect(drawing.innerHTML, name).toBe(expected)
    expect(drawing.getAttribute('class')).toContain('text-secondary-foreground')
    expect(drawing.getAttribute('stroke-width')).toBe('1.5')
    expect(drawing.getAttribute('aria-hidden')).toBe('true')
    cleanup()
  }
  const parcel = asDrawn(PARCEL)
  expect(drawn({ icon: null, picture: null }, 'tile').querySelector('svg')!.innerHTML).toBe(parcel)
})

it('has the sizes of the pick: 136 and 236 pixels high in a tile, 56 square in the menu', () => {
  const tile = drawn({ icon: 'TABLET', picture: null }, 'tile')
  expect(tile.className.split(' ')).toEqual(expect.arrayContaining(['h-34', 'lg:h-59']))
  expect(drawingOf(tile).split(' ')).toEqual(expect.arrayContaining(['size-14', 'lg:size-20']))
  cleanup()

  const row = drawn({ icon: 'TABLET', picture: null }, 'menu')
  expect(row.className.split(' ')).toEqual(expect.arrayContaining(['size-14', 'shrink-0']))
  expect(drawingOf(row).split(' ')).toContain('size-7')
})

it('waits with a picture until somebody is about to see it, unless it is told otherwise', () => {
  const at = (
    props: { isSeenFirst?: boolean; first?: boolean },
    place: 'tile' | 'menu' = 'tile',
  ) => {
    const { container } = render(
      <CategoryFace category={{ icon: null, picture: PICTURE }} place={place} {...props} />,
    )
    const picture = container.querySelector('img')!
    const seen = [
      picture.getAttribute('loading'),
      picture.getAttribute('fetchpriority'),
      picture.getAttribute('sizes'),
    ]
    cleanup()
    return seen
  }

  expect(at({})).toEqual([
    'lazy',
    'auto',
    '(min-width: 1280px) 376px, (min-width: 640px) 33vw, 50vw',
  ])
  expect(at({ isSeenFirst: true })[0]).toBe('eager')
  expect(at({ first: true }).slice(0, 2)).toEqual(['eager', 'high'])
  // The menu is closed until somebody opens it, on every page.
  expect(at({}, 'menu')).toEqual(['lazy', 'auto', '48px'])
})
