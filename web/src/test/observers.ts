import { act } from '@testing-library/react'
import { vi } from 'vitest'

/**
 * jsdom draws nothing, so it has no IntersectionObserver. This one says what the test says: whether what is
 * watched is in sight now. Call it before the page is rendered.
 */
export function watchSight() {
  const watching = new Set<{ element: Element; tell: IntersectionObserverCallback }>()
  class SeenByTheTest {
    constructor(private readonly tell: IntersectionObserverCallback) {}
    observe(element: Element) {
      watching.add({ element, tell: this.tell })
    }
    unobserve() {}
    disconnect() {
      watching.forEach((one) => one.tell === this.tell && watching.delete(one))
    }
    takeRecords() {
      return []
    }
  }
  vi.stubGlobal('IntersectionObserver', SeenByTheTest)
  return {
    /** How many things are watched now. */
    count: () => watching.size,
    /** Tells every observer that what it watches is in sight, or not. */
    isInSight(isIntersecting: boolean) {
      act(() =>
        watching.forEach(({ element, tell }) =>
          tell(
            [{ target: element, isIntersecting } as IntersectionObserverEntry],
            {} as IntersectionObserver,
          ),
        ),
      )
    },
  }
}

/**
 * jsdom has no ResizeObserver either, and every box in it is 0 pixels high. With this one, the test says how high
 * an element is, and its observers hear of it. Call it before the page is rendered.
 */
export function watchSizes() {
  const watching = new Set<{ element: Element; tell: ResizeObserverCallback }>()
  class MeasuredByTheTest {
    constructor(private readonly tell: ResizeObserverCallback) {}
    observe(element: Element) {
      watching.add({ element, tell: this.tell })
    }
    unobserve() {}
    disconnect() {
      watching.forEach((one) => one.tell === this.tell && watching.delete(one))
    }
  }
  vi.stubGlobal('ResizeObserver', MeasuredByTheTest)
  return {
    count: () => watching.size,
    /** Gives the element this place on the screen, and tells its observers when its height changed. */
    place(element: Element, top: number, height: number) {
      const before = element.getBoundingClientRect().height
      placeAt(element, top, height)
      if (height === before) return
      act(() =>
        watching.forEach(
          (one) =>
            one.element === element &&
            one.tell([{ target: element } as ResizeObserverEntry], {} as ResizeObserver),
        ),
      )
    },
  }
}

/** Gives an element a place on the screen, which jsdom never works out. */
export function placeAt(element: Element, top: number, height: number) {
  element.getBoundingClientRect = () =>
    ({
      top,
      bottom: top + height,
      height,
      left: 0,
      right: 360,
      width: 360,
      x: 0,
      y: top,
    }) as DOMRect
}
