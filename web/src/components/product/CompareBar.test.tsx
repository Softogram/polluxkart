// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { hydrateRoot } from 'react-dom/client'
import { renderToString } from 'react-dom/server'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { choose, readAgain } from '@/lib/chosen-to-compare'
import { CompareBar } from './CompareBar'
import { CompareBox } from './CompareBox'

let page = '/c/phones'
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => page,
}))

const PHONES = { slug: 'phones', name: 'Phones' }
const CABLES = { slug: 'cables', name: 'Cables' }

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  sessionStorage.clear()
  readAgain()
  page = '/c/phones'
})

/** Five phones and a cable, as they stand in a list, and the bar below them. */
const Shop = () => (
  <>
    {[1, 2, 3, 4, 5].map((number) => (
      <CompareBox key={number} slug={`a${number}`} name={`Galaxy A${number}`} category={PHONES} />
    ))}
    <CompareBox slug="cable" name="Cable" category={CABLES} />
    <CompareBar />
  </>
)

const box = (name: string) =>
  screen.getByRole<HTMLInputElement>('checkbox', { name: `Compare ${name}` })
const tick = (...names: string[]) =>
  names.reduce((before, name) => before.then(() => userEvent.click(box(name))), Promise.resolve())
const ticked = () =>
  screen
    .getAllByRole<HTMLInputElement>('checkbox')
    .filter(({ checked }) => checked)
    .map(({ labels }) => labels![0]!.textContent)
const said = () => screen.getByRole('status').textContent
const bar = () => screen.queryByRole('region', { name: 'Compare' })
const toCompare = () => screen.queryByRole('link', { name: 'Compare' })?.getAttribute('href')

describe('the bar of what is chosen', () => {
  it('is not there as long as nothing is chosen', () => {
    render(<Shop />)

    expect(ticked()).toEqual([])
    expect(bar()).toBeNull()
    expect(said()).toBe('')
  })

  it('counts, and leads to the comparison as soon as there are two', async () => {
    render(<Shop />)

    await tick('Galaxy A2')
    expect(said()).toBe('One product chosen. Tick another one to compare.')
    expect(toCompare()).toBeUndefined()

    await tick('Galaxy A1')
    expect(said()).toBe('2 products chosen')
    expect(toCompare()).toBe('/compare?product=a2&product=a1')
    expect(ticked()).toEqual(['Compare Galaxy A1', 'Compare Galaxy A2'])

    await tick('Galaxy A2')
    expect(ticked()).toEqual(['Compare Galaxy A1'])
    expect(said()).toMatch(/^One product/)
  })

  it('says why a fifth one does not fit, and changes nothing', async () => {
    render(<Shop />)
    await tick('Galaxy A1', 'Galaxy A2', 'Galaxy A3', 'Galaxy A4')
    const before = toCompare()

    await tick('Galaxy A5')

    expect(said()).toBe(
      'No more than 4 products fit side by side. Untick another one to add Galaxy A5.',
    )
    expect(box('Galaxy A5').checked).toBe(false)
    expect(toCompare()).toBe(before)

    await tick('Galaxy A1', 'Galaxy A5')
    expect(said()).toBe('4 products chosen')
    expect(toCompare()).toBe('/compare?product=a2&product=a3&product=a4&product=a5')
  })

  it('says why something of another category does not fit, and changes nothing', async () => {
    render(<Shop />)
    await tick('Galaxy A1', 'Cable')

    expect(said()).toBe(
      'Only products of one category can be compared, and you chose from Phones. Clear your choice to begin with Cable.',
    )
    expect(ticked()).toEqual(['Compare Galaxy A1'])

    await userEvent.click(screen.getByRole('button', { name: 'Clear' }))
    expect(ticked()).toEqual([])
    expect(bar()).toBeNull()

    // Nothing is left of the phones, also not their category.
    await tick('Cable')
    expect(ticked()).toEqual(['Compare Cable'])
  })

  it('begins with any category again after the last one was taken away', async () => {
    render(<Shop />)

    await tick('Galaxy A1', 'Galaxy A1', 'Cable')

    expect(ticked()).toEqual(['Compare Cable'])
  })

  it('forgets on the next page what did not fit', async () => {
    const { rerender } = render(<Shop />)
    await tick('Galaxy A1', 'Cable')

    page = '/c/cables'
    rerender(<Shop />)

    expect(said()).toMatch(/^One product/)
  })

  it.each(['/', '/c/phones', '/brands/samsung', '/p/a1', '/search'])('stands on %s', (path) => {
    page = path
    render(<CompareBar />)
    act(() => choose(PHONES, ['a1']))

    expect(within(bar()!).getByRole('button', { name: 'Clear' })).toBeDefined()
  })

  // On the comparison itself it would say the same once more, and elsewhere it would be in the way.
  it.each(['/compare', '/checkout', '/cart', '/login', '/account/addresses', '/about'])(
    'does not stand on %s',
    (path) => {
      page = path
      render(<CompareBar />)
      act(() => choose(PHONES, ['a1', 'a2']))

      expect(bar()).toBeNull()
      expect(said()).toBe('')
    },
  )
})

describe('what somebody has ticked', () => {
  it('is there again after the page was loaded anew', async () => {
    render(<Shop />)
    await tick('Galaxy A3', 'Galaxy A1')
    cleanup()

    act(readAgain)
    render(<Shop />)

    expect(ticked()).toEqual(['Compare Galaxy A1', 'Compare Galaxy A3'])
    expect(toCompare()).toBe('/compare?product=a3&product=a1')
  })

  it('is there without a sentence about what did not fit', async () => {
    render(<Shop />)
    await tick('Galaxy A1', 'Cable')

    act(readAgain)

    expect(said()).toMatch(/^One product/)
  })

  it('is the newest when the back button brings back an old page', async () => {
    render(<Shop />)
    await tick('Galaxy A1')
    sessionStorage.setItem('compare', JSON.stringify({ category: PHONES, products: ['a2', 'a3'] }))

    act(() => {
      window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: true }))
    })

    expect(ticked()).toEqual(['Compare Galaxy A2', 'Compare Galaxy A3'])
  })

  it.each([
    '{',
    'null',
    '[]',
    '"a1"',
    '{"category":null,"products":["a1"]}',
    '{"category":{"slug":"phones"}}',
  ])('is nothing when %s is kept, which we never write', (kept) => {
    sessionStorage.setItem('compare', kept)
    act(readAgain)
    render(<Shop />)

    expect(ticked()).toEqual([])
    expect(bar()).toBeNull()
  })

  it('can be compared by somebody whose browser keeps nothing', async () => {
    const refuse = () => {
      throw new DOMException('The operation is insecure.', 'SecurityError')
    }
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(refuse)
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(refuse)
    act(readAgain)
    render(<Shop />)

    await tick('Galaxy A1', 'Galaxy A2')

    expect(toCompare()).toBe('/compare?product=a1&product=a2')
  })

  // The server does not know it, so its page has no tick. React complains when the browser's first page differs.
  it('is shown only after the page of the server has arrived', async () => {
    const complaints = vi.spyOn(console, 'error')
    act(() => choose(PHONES, ['a1', 'a2']))
    const place = document.createElement('div')
    document.body.append(place)
    place.innerHTML = renderToString(<Shop />)
    expect(place.querySelectorAll('.invisible input')).toHaveLength(6)
    expect(place.querySelectorAll('[checked]')).toHaveLength(0)

    const root = await act(() => Promise.resolve(hydrateRoot(place, <Shop />)))

    expect(ticked()).toEqual(['Compare Galaxy A1', 'Compare Galaxy A2'])
    expect(place.querySelectorAll('.invisible')).toHaveLength(0)
    expect(complaints).not.toHaveBeenCalled()
    act(() => root.unmount())
    place.remove()
  })
})
