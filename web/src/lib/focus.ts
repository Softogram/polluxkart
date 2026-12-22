/**
 * Gives the focus to something that cannot take it otherwise, such as a heading or a price, when the button that had
 * it is gone. It can take the focus only until it loses it again. So it is never a stop of the Tab key, and never what
 * a dialog gives the focus to when it opens, which is the first thing inside that can take it.
 */
export function focusOn(element: HTMLElement | null | undefined): void {
  if (!element) return
  if (!element.hasAttribute('tabindex')) {
    element.setAttribute('tabindex', '-1')
    element.addEventListener('blur', () => element.removeAttribute('tabindex'), { once: true })
  }
  element.focus()
}
