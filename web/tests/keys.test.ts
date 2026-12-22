import { randomBytes } from 'node:crypto'
import {
  existsSync,
  lstatSync,
  mkdirSync,
  mkdtempSync,
  readdirSync,
  readFileSync,
  readlinkSync,
  rmSync,
  writeFileSync,
} from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { forget, KEYS, prepare } from '../keys.mjs'

// A folder .next as next build leaves it, with keys in the places where Next.js 16 writes them.
const PREVIEW = {
  previewModeId: randomBytes(16).toString('hex'),
  previewModeSigningKey: randomBytes(32).toString('hex'),
  previewModeEncryptionKey: randomBytes(32).toString('hex'),
}
const ENCRYPTION = randomBytes(32).toString('base64')
const SECRETS = [...Object.values(PREVIEW), ENCRYPTION]

let folder: string
let next: string
let keys: string

function write(path: string, text: string) {
  mkdirSync(join(path, '..'), { recursive: true })
  writeFileSync(path, text)
}

function everything(where: string): string {
  return readdirSync(where, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => readFileSync(join(entry.parentPath, entry.name), 'latin1'))
    .join('\n')
}

beforeEach(() => {
  folder = mkdtempSync(join(tmpdir(), 'polluxkart-keys-'))
  next = join(folder, '.next')
  keys = join(folder, 'keys')
  const actions = JSON.stringify({ node: {}, edge: {}, encryptionKey: ENCRYPTION }, null, 2)
  write(join(next, 'server/preview-props.json'), JSON.stringify(PREVIEW))
  write(join(next, 'server/server-reference-manifest.json'), actions)
  write(
    join(next, 'server/server-reference-manifest.js'),
    `self.__RSC_SERVER_MANIFEST=${JSON.stringify(actions)}`,
  )
  write(
    join(next, 'prerender-manifest.json'),
    JSON.stringify({ version: 4, routes: { '/robots.txt': {} }, preview: PREVIEW }),
  )
  write(join(next, 'cache/.previewinfo'), JSON.stringify(PREVIEW))
  write(join(next, 'cache/.rscinfo'), JSON.stringify({ encryption: ENCRYPTION }))
  write(join(next, 'server/app/page.js'), 'export default 1')
})

afterEach(() => rmSync(folder, { recursive: true, force: true }))

describe('the build forgets the keys of Next.js', () => {
  it('leaves none of them in any file', () => {
    expect(SECRETS.some((secret) => everything(next).includes(secret))).toBe(true)

    forget(next, keys)

    for (const secret of SECRETS) expect(everything(next)).not.toContain(secret)
    expect(existsSync(join(next, 'cache'))).toBe(false)
    expect(readFileSync(join(next, 'server/app/page.js'), 'utf8')).toBe('export default 1')
  })

  it('points the files that need keys to where each start writes them', () => {
    forget(next, keys)

    for (const [file, target] of [
      ['server/preview-props.json', 'preview-props.json'],
      ['prerender-manifest.json', 'prerender-manifest.json'],
    ]) {
      expect(lstatSync(join(next, file!)).isSymbolicLink()).toBe(true)
      expect(readlinkSync(join(next, file!))).toBe(join(keys, target!))
    }
    const kept: unknown = JSON.parse(
      readFileSync(join(next, 'prerender-manifest.json.without-keys'), 'utf8'),
    )
    expect(kept).toEqual({
      version: 4,
      routes: { '/robots.txt': {} },
      preview: { previewModeId: '', previewModeSigningKey: '', previewModeEncryptionKey: '' },
    })
  })

  it('stops when the build does not look as it knows, rather than leave a key behind', () => {
    write(join(next, 'server/preview-props.json'), JSON.stringify({ previewModeId: 'short' }))
    expect(() => forget(next, keys)).toThrow('Has Next.js changed?')
  })

  it('stops when a key stands in a file that it does not know', () => {
    write(join(next, 'server/chunks/other.js'), `const id = "${PREVIEW.previewModeId}"`)
    expect(() => forget(next, keys)).toThrow(/still in .*other\.js/)
  })

  it('writes the keys of the image to /tmp, whose files nobody else can change', () => {
    expect(KEYS).toBe('/tmp/polluxkart-web')
  })
})

describe('each start makes new keys', () => {
  beforeEach(() => forget(next, keys))

  type Preview = typeof PREVIEW
  function start(environment: Record<string, string | undefined> = {}) {
    prepare(next, keys, environment)
    const read = (file: string): unknown => JSON.parse(readFileSync(join(next, file), 'utf8'))
    return {
      props: read('server/preview-props.json') as Preview,
      manifest: read('prerender-manifest.json') as { preview: Preview; routes: object },
      encryption: environment.NEXT_SERVER_ACTIONS_ENCRYPTION_KEY,
    }
  }

  it('gives Next.js the same new keys in both places, and none of the build', () => {
    const { props, manifest, encryption } = start()

    expect(manifest.preview).toEqual(props)
    expect(manifest.routes).toEqual({ '/robots.txt': {} })
    expect(props.previewModeId).toMatch(/^[0-9a-f]{32}$/)
    expect(props.previewModeSigningKey).toMatch(/^[0-9a-f]{64}$/)
    expect(props.previewModeEncryptionKey).toMatch(/^[0-9a-f]{64}$/)
    expect(Buffer.from(encryption!, 'base64')).toHaveLength(32)
    for (const secret of SECRETS) expect(JSON.stringify([props, encryption])).not.toContain(secret)
  })

  it('makes other keys at the next start', () => {
    const first = start()
    const second = start()
    expect(second.props.previewModeId).not.toBe(first.props.previewModeId)
    expect(second.props.previewModeSigningKey).not.toBe(first.props.previewModeSigningKey)
    expect(second.encryption).not.toBe(first.encryption)
  })

  it('keeps a key of Server Actions that the server was given', () => {
    expect(start({ NEXT_SERVER_ACTIONS_ENCRYPTION_KEY: ENCRYPTION }).encryption).toBe(ENCRYPTION)
  })

  it('lets only its own user read them', () => {
    start()
    expect(lstatSync(keys).mode & 0o777).toBe(0o700)
    expect(lstatSync(join(keys, 'preview-props.json')).mode & 0o777).toBe(0o600)
    expect(lstatSync(join(keys, 'prerender-manifest.json')).mode & 0o777).toBe(0o600)
  })
})
