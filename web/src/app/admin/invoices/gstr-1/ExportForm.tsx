'use client'

import { useState } from 'react'
import { DownloadButton } from '@/components/ui/DownloadButton'
import { Field, Select } from '@/components/ui/Field'
import { fileNameOfGstr1, gstr1Of, type Period } from '@/lib/gstr1'

/** One list to choose a month or a quarter from, and one button. The last month that is over is chosen already. */
export function ExportForm({ months, quarters }: { months: Period[]; quarters: Period[] }) {
  const all = [...months, ...quarters]
  const [chosen, setChosen] = useState(() => keyOf(months.find(({ isRunning }) => !isRunning)!))
  const period = all.find((one) => keyOf(one) === chosen)!

  return (
    <div className="max-w-md space-y-4">
      <Field
        label="Month or quarter"
        hint="Ask your accountant whether they report every month or every quarter."
      >
        {(field) => (
          <Select {...field} value={chosen} onChange={(event) => setChosen(event.target.value)}>
            <optgroup label="One month">{months.map(choice)}</optgroup>
            <optgroup label="A quarter, three months">{quarters.map(choice)}</optgroup>
          </Select>
        )}
      </Field>
      <DownloadButton
        done="The file is downloading."
        getFile={async () => ({ file: await gstr1Of(period), name: fileNameOfGstr1(period) })}
      >
        Download the numbers
      </DownloadButton>
    </div>
  )
}

const keyOf = ({ month, span }: Period) => `${span} ${month}`

const choice = (period: Period) => (
  <option key={keyOf(period)} value={keyOf(period)}>
    {period.isRunning ? `${period.text} (not over yet)` : period.text}
  </option>
)
