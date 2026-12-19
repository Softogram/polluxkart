// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Badge } from './Badge'
import { Button } from './Button'
import { ConfirmDialog } from './ConfirmDialog'
import { Checkbox, Field, FormAlert, Input, Radio, Select, Textarea } from './Field'
import { TextLink } from './TextLink'

// The test environment has no showModal. In a browser it also keeps the focus inside.
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}

afterEach(cleanup)

describe('Button', () => {
  it('works with the keyboard, and sends no form unless told to', async () => {
    const onClick = vi.fn()
    const onSubmit = vi.fn()
    render(
      <form onSubmit={onSubmit}>
        <Button onClick={onClick}>Add to cart</Button>
      </form>,
    )

    await userEvent.tab()
    await userEvent.keyboard('{Enter} ')

    expect(onClick).toHaveBeenCalledTimes(2)
    expect(onSubmit).not.toHaveBeenCalled()
  })

  it('cannot be pressed twice while the first press is being worked on', async () => {
    const onClick = vi.fn()
    render(
      <Button pending onClick={onClick}>
        Place order
      </Button>,
    )
    const button = screen.getByRole('button', { name: 'Place order' })

    await userEvent.click(button)

    expect(onClick).not.toHaveBeenCalled()
    expect(button.getAttribute('aria-busy')).toBe('true')
  })
})

describe('TextLink', () => {
  it('is a real link', () => {
    render(<TextLink href="/about">About us</TextLink>)

    expect(screen.getByRole('link', { name: 'About us' }).getAttribute('href')).toBe('/about')
  })
})

describe('Badge', () => {
  it('always says in words what its colour means', () => {
    render(<Badge kind="success">Delivered</Badge>)

    expect(screen.getByText('Delivered').textContent).toBe('Delivered')
  })
})

describe('Field', () => {
  it.each([
    [
      'textbox',
      <Field key="i" label="Pincode">
        {(field) => <Input {...field} />}
      </Field>,
    ],
    [
      'textbox',
      <Field key="t" label="Pincode">
        {(field) => <Textarea {...field} />}
      </Field>,
    ],
    [
      'combobox',
      <Field key="s" label="Pincode">
        {(field) => <Select {...field} />}
      </Field>,
    ],
  ])('names its %s', (role, field) => {
    render(field)

    const control = screen.getByRole(role, { name: 'Pincode' })
    expect(control.hasAttribute('aria-invalid')).toBe(false)
    expect(control.hasAttribute('aria-describedby')).toBe(false)
  })

  it('reads out the hint and the mistake with the field', () => {
    render(
      <Field label="Pincode" hint="Six digits" error="This pincode does not exist.">
        {(field) => <Input {...field} />}
      </Field>,
    )

    const input = screen.getByRole('textbox', { name: 'Pincode' })
    expect(input.getAttribute('aria-invalid')).toBe('true')
    expect(describedBy(input)).toBe('Six digits This pincode does not exist.')
  })

  it('keeps two fields with the same label apart', async () => {
    const two = [1, 2].map((key) => (
      <Field key={key} label="Name">
        {(field) => <Input {...field} />}
      </Field>
    ))
    render(two)

    await userEvent.click(screen.getAllByText('Name')[1]!)

    expect(document.activeElement).toBe(screen.getAllByRole('textbox')[1])
  })
})

describe('Checkbox and Radio', () => {
  it('start empty, and the whole line can be pressed', async () => {
    render(
      <>
        <Checkbox label="Send me offers" />
        <Radio name="pay" label="Cash on Delivery" />
      </>,
    )
    const boxes = [screen.getByRole('checkbox'), screen.getByRole('radio')] as HTMLInputElement[]
    expect(boxes.map((box) => box.checked)).toEqual([false, false])

    await userEvent.click(screen.getByText('Send me offers'))
    await userEvent.click(screen.getByText('Cash on Delivery'))

    expect(boxes.map((box) => box.checked)).toEqual([true, true])
  })
})

describe('FormAlert', () => {
  it('is read out as soon as it appears', () => {
    render(<FormAlert>Your cart has changed.</FormAlert>)

    expect(screen.getByRole('alert').textContent).toBe('Your cart has changed.')
  })
})

describe('ConfirmDialog', () => {
  const dialog = (props: Partial<Parameters<typeof ConfirmDialog>[0]> = {}) => (
    <ConfirmDialog
      open
      title="Cancel order PK-1024?"
      confirm="Cancel the order"
      onConfirm={vi.fn()}
      onClose={vi.fn()}
      {...props}
    >
      ₹24,999 goes back to the shopper.
    </ConfirmDialog>
  )

  // A browser puts the focus on the first button, so Enter does no harm.
  it('says what will happen, and has the harmless answer first', () => {
    render(dialog())

    const box = screen.getByRole('alertdialog', { name: 'Cancel order PK-1024?' })
    expect(describedBy(box)).toBe('₹24,999 goes back to the shopper.')
    expect(screen.getAllByRole('button')[0]!.textContent).toBe('Go back')
  })

  it('tells the page which answer was given', async () => {
    const onConfirm = vi.fn()
    const onClose = vi.fn()
    render(dialog({ onConfirm, onClose }))

    await userEvent.click(screen.getByRole('button', { name: 'Go back' }))
    expect([onConfirm, onClose].map((f) => f.mock.calls.length)).toEqual([0, 1])

    await userEvent.click(screen.getByRole('button', { name: 'Cancel the order' }))
    expect(onConfirm).toHaveBeenCalledOnce()
  })

  it('opens and closes as the page says', () => {
    const { rerender } = render(dialog({ open: false }))
    expect(screen.queryByRole('alertdialog')).toBeNull()

    rerender(dialog())
    expect(screen.queryByRole('alertdialog')).not.toBeNull()

    rerender(dialog({ open: false }))
    expect(screen.queryByRole('alertdialog')).toBeNull()
  })

  it('cannot be left while the answer is being worked on', () => {
    const onClose = vi.fn()
    render(dialog({ pending: true, onClose }))
    const escape = new Event('cancel', { cancelable: true })

    screen.getByRole('alertdialog').dispatchEvent(escape)

    expect(escape.defaultPrevented).toBe(true)
    expect(onClose).not.toHaveBeenCalled()
  })
})

function describedBy(element: HTMLElement) {
  const ids = element.getAttribute('aria-describedby')!.split(' ')
  return ids.map((id) => document.getElementById(id)!.textContent).join(' ')
}
