'use client'

import { Printer } from 'lucide-react'
import { Button } from '@/components/ui/Button'

/** Opens the browser's own print window for the page (#454). Without JavaScript, the browser's menu prints it. */
export function PrintButton() {
  return (
    <div className="space-y-2">
      <Button size="phoneWide" onClick={() => window.print()}>
        <Printer aria-hidden />
        Print it
      </Button>
      <p className="hidden text-sm text-muted-foreground noscript:block">
        This button needs JavaScript: print the page from your browser&apos;s menu.
      </p>
    </div>
  )
}
