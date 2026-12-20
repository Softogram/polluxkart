'use client'

import { ChevronLeft, ChevronRight, X } from 'lucide-react'
import { useRef, useState } from 'react'
import { Button } from '@/components/ui/Button'
import { ProductPicture, type PictureFile } from './ProductPicture'

interface Props {
  /** Of the product, for those who hear what opens. */
  name: string
  /** At least one. The first one is the first that somebody sees. */
  pictures: { files: PictureFile[]; alt: string }[]
}

/**
 * The pictures of a product. On a phone they stand side by side, for a finger to swipe, so the name and the
 * price are near the top, however many there are. On a laptop the first one is large, and the others are small
 * below it. A press shows one as large as the screen. That is the browser's own dialog, so
 * the keyboard stays inside, Escape closes it, and what was pressed has the focus again afterwards. Without our
 * script, the press opens the file itself.
 */
export function Gallery({ name, pictures }: Props) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [place, setPlace] = useState(0)
  const many = pictures.length
  // Another version can have fewer pictures.
  const large = pictures[place] ?? pictures[0]!
  // After the last one comes the first one again, so neither button ever disappears below somebody's finger.
  const go = (steps: number) => setPlace((place + steps + many) % many)

  return (
    <>
      <ul
        aria-label="Pictures"
        className="flex snap-x snap-mandatory gap-2 overflow-x-auto lg:grid lg:grid-cols-4 lg:overflow-visible"
      >
        {pictures.map(({ files, alt }, index) => (
          // A piece of the next one shows that there are more.
          <li
            key={files[0]!.address}
            className="shrink-0 basis-5/6 snap-start only:basis-full first:col-span-4 sm:basis-1/2"
          >
            <a
              href={files.at(-1)!.address}
              aria-label={`Show larger: ${alt}`}
              onClick={(event) => {
                event.preventDefault()
                setPlace(index)
                dialog.current!.showModal()
              }}
              // The list would cut off a ring that stands around it.
              className="block overflow-hidden rounded-lg border border-border -outline-offset-2"
            >
              <ProductPicture
                files={files}
                alt={alt}
                sizes={`(min-width: 1024px) ${index === 0 ? 30 : 8}rem, (min-width: 640px) 50vw, 85vw`}
                first={index === 0}
                className="w-full"
              />
            </a>
          </li>
        ))}
      </ul>
      <dialog
        ref={dialog}
        aria-label={`Pictures of ${name}`}
        className="m-0 h-dvh max-h-none w-full max-w-none bg-background text-foreground"
      >
        <div className="flex h-full flex-col gap-2 p-4">
          <div className="flex items-center justify-between">
            <p className="text-sm">{many > 1 && `${pictures.indexOf(large) + 1} of ${many}`}</p>
            <Button
              kind="ghost"
              size="icon"
              aria-label="Close"
              onClick={() => dialog.current!.close()}
            >
              <X aria-hidden />
            </Button>
          </div>
          <ProductPicture
            key={large.files[0]!.address}
            files={large.files}
            alt=""
            sizes="100vmin"
            className="min-h-0 w-full flex-1"
          />
          <div className="flex items-center justify-between gap-2">
            {many > 1 && (
              <Button
                kind="ghost"
                size="icon"
                aria-label="The picture before"
                onClick={() => go(-1)}
              >
                <ChevronLeft aria-hidden />
              </Button>
            )}
            <p role="status" className="min-w-0 grow text-center text-sm break-words">
              {large.alt}
            </p>
            {many > 1 && (
              <Button kind="ghost" size="icon" aria-label="The next picture" onClick={() => go(1)}>
                <ChevronRight aria-hidden />
              </Button>
            )}
          </div>
        </div>
      </dialog>
    </>
  )
}
