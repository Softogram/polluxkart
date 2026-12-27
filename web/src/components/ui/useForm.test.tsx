// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ApiError, type ErrorCode, type FieldError } from '@/lib/api/errors'
import { Field, FormAlert, Input, Radio } from './Field'
import { useForm } from './useForm'

afterEach(cleanup)

const send = vi.fn<(values: Record<string, string>) => Promise<void>>()
beforeEach(() => {
  send.mockReset().mockResolvedValue()
})

function AddressForm() {
  const { form, mistakes, pending } = useForm(['name', 'pincode'], send)
  return (
    <form {...form}>
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Field label="Name" error={mistakes.fields.name}>
        {(field) => <Input {...field} name="name" minLength={3} required />}
      </Field>
      <Field label="Pincode" error={mistakes.fields.pincode}>
        {(field) => <Input {...field} name="pincode" pattern="[1-9][0-9]{5}" required />}
      </Field>
      <button disabled={pending}>Save</button>
    </form>
  )
}

const input = (name: string) => screen.getByRole('textbox', { name })
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))
const refusedWith = (code: ErrorCode, fieldErrors: FieldError[] = []) =>
  new ApiError({ code, status: 400, requestId: 'request-1', fieldErrors })

it('sends nothing while a rule is broken, says which one, and leads there', async () => {
  render(<AddressForm />)
  await userEvent.type(input('Name'), 'Priya')
  await userEvent.type(input('Pincode'), '012345')

  await save()

  expect(send).not.toHaveBeenCalled()
  expect(input('Name').getAttribute('aria-invalid')).toBeNull()
  expect(input('Pincode').getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByText('This does not look right. Please check it.')).toBeDefined()
  expect(document.activeElement).toBe(input('Pincode'))
})

it('leads to the first of several mistakes', async () => {
  render(<AddressForm />)

  await save()

  expect(screen.getAllByText('Please fill this in.')).toHaveLength(2)
  expect(document.activeElement).toBe(input('Name'))
})

it('leads to the first of a group of radio buttons that nobody chose', async () => {
  function RatingForm() {
    const { form, mistakes } = useForm(['rating'], send)
    return (
      <form {...form}>
        <fieldset>
          <legend>Your rating</legend>
          {['1', '2', '3'].map((stars) => (
            <Radio key={stars} name="rating" value={stars} required label={`${stars} stars`} />
          ))}
        </fieldset>
        {mistakes.fields.rating && <p>{mistakes.fields.rating}</p>}
        <button>Save</button>
      </form>
    )
  }
  render(<RatingForm />)

  await save()

  expect(send).not.toHaveBeenCalled()
  expect(screen.getAllByText('Please fill this in.')).toHaveLength(1)
  expect(document.activeElement).toBe(screen.getByRole('radio', { name: '1 stars' }))
})

it('sends what was typed, and forgets the mistakes of before', async () => {
  render(<AddressForm />)
  await save()
  await userEvent.type(input('Name'), 'Priya')
  await userEvent.type(input('Pincode'), '411001{Enter}')

  expect(send).toHaveBeenCalledExactlyOnceWith({ name: 'Priya', pincode: '411001' })
  expect(screen.queryByText('Please fill this in.')).toBeNull()
})

it('shows the mistakes that only the API finds in the same places', async () => {
  send.mockRejectedValue(
    refusedWith('validation_failed', [{ field: 'pincode', code: 'invalid_format' }]),
  )
  render(<AddressForm />)
  await userEvent.type(input('Name'), 'Priya')
  await userEvent.type(input('Pincode'), '999999{Enter}')

  expect(await screen.findByText('This does not look right. Please check it.')).toBeDefined()
  expect(document.activeElement).toBe(input('Pincode'))
  expect(screen.queryByRole('alert')).toBeNull()
})

it('says above the form what belongs to no field, and takes another try', async () => {
  send.mockRejectedValueOnce(refusedWith('service_unavailable'))
  render(<AddressForm />)
  await userEvent.type(input('Name'), 'Priya')
  await userEvent.type(input('Pincode'), '411001{Enter}')

  expect((await screen.findByRole('alert')).textContent).toMatch(/not available for a moment/)
  await save()

  expect(send).toHaveBeenCalledTimes(2)
  expect(screen.queryByRole('alert')).toBeNull()
})

it('takes no second press while the first is on its way', async () => {
  let answer = () => {}
  send.mockReturnValue(new Promise((done) => (answer = done)))
  render(<AddressForm />)
  await userEvent.type(input('Name'), 'Priya')
  await userEvent.type(input('Pincode'), '411001{Enter}')

  await save()
  expect(send).toHaveBeenCalledOnce()

  answer()
  await vi.waitFor(() => {
    expect(screen.getByRole<HTMLButtonElement>('button').disabled).toBe(false)
  })
})
