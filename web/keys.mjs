/**
 * Next.js makes three keys when it builds and writes them into .next: the id of its preview mode with
 * two keys, and the key that encrypts what Server Actions send. Every copy of the image would carry
 * them, and with the id anybody can make the server build a page again at once, as often as they like.
 * So the image holds none, and each start of the website makes its own.
 *
 *   node keys.mjs forget <folder>   in the image's build: takes them out of <folder>/.next
 *   node keys.mjs start             the image's command: new keys, then the server
 *
 * Design: docs/design/low-level/issue-86-container-images.md
 */
import { randomBytes } from 'node:crypto'
import {
  lstatSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  rmSync,
  symlinkSync,
  unlinkSync,
  writeFileSync,
} from 'node:fs'
import { basename, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const PREVIEW = ['previewModeId', 'previewModeSigningKey', 'previewModeEncryptionKey']
const PROPS = 'server/preview-props.json'
const MANIFEST = 'prerender-manifest.json'
const ACTIONS = ['server/server-reference-manifest.json', 'server/server-reference-manifest.js']
const WITHOUT_KEYS = `${MANIFEST}.without-keys`

/** Where each start writes its keys. The files of the image stay as they were built. */
export const KEYS = '/tmp/polluxkart-web'

/** @param {string} next the folder .next of a build, @param {string} keys where the start will write them */
export function forget(next, keys = KEYS) {
  // What next build keeps for the next build, its keys too. A server never builds.
  rmSync(join(next, 'cache'), { recursive: true, force: true })

  const props = JSON.parse(readFileSync(join(next, PROPS), 'utf8'))
  const actions = JSON.parse(readFileSync(join(next, ACTIONS[0]), 'utf8'))
  const secrets = [...PREVIEW.map((name) => props[name]), actions.encryptionKey]
  if (secrets.some((value) => typeof value !== 'string' || value.length < 16)) {
    throw new Error(`${next} does not hold the keys that this file knows. Has Next.js changed?`)
  }

  const manifest = JSON.parse(readFileSync(join(next, MANIFEST), 'utf8'))
  manifest.preview = Object.fromEntries(PREVIEW.map((name) => [name, '']))
  writeFileSync(join(next, WITHOUT_KEYS), JSON.stringify(manifest))
  for (const file of [PROPS, MANIFEST]) {
    unlinkSync(join(next, file))
    symlinkSync(join(keys, basename(file)), join(next, file))
  }
  // Next.js takes this key from NEXT_SERVER_ACTIONS_ENCRYPTION_KEY first, which the start sets.
  for (const file of ACTIONS) {
    const path = join(next, file)
    writeFileSync(path, readFileSync(path, 'utf8').replaceAll(actions.encryptionKey, ''))
  }

  const left = filesIn(next).filter((file) => {
    const text = readFileSync(file, 'latin1')
    return secrets.some((secret) => text.includes(secret))
  })
  if (left.length > 0) throw new Error(`a key of Next.js is still in ${left.join(', ')}`)
}

/**
 * New keys for this start. @param {string} next the folder .next, @param {string} keys where they go,
 * @param {Record<string, string | undefined>} environment
 */
export function prepare(next, keys = KEYS, environment = process.env) {
  mkdirSync(keys, { recursive: true, mode: 0o700 })
  const preview = {
    previewModeId: randomBytes(16).toString('hex'),
    previewModeSigningKey: randomBytes(32).toString('hex'),
    previewModeEncryptionKey: randomBytes(32).toString('hex'),
  }
  const manifest = JSON.parse(readFileSync(join(next, WITHOUT_KEYS), 'utf8'))
  writeFileSync(join(keys, basename(MANIFEST)), JSON.stringify({ ...manifest, preview }), {
    mode: 0o600,
  })
  writeFileSync(join(keys, basename(PROPS)), JSON.stringify(preview), { mode: 0o600 })
  // A server may give its own, so that two of them understand each other.
  environment.NEXT_SERVER_ACTIONS_ENCRYPTION_KEY ||= randomBytes(32).toString('base64')
}

/** @param {string} folder @returns {string[]} every file below it, without the links */
function filesIn(folder) {
  return readdirSync(folder).flatMap((name) => {
    const path = join(folder, name)
    const kind = lstatSync(path)
    if (kind.isSymbolicLink()) return []
    return kind.isDirectory() ? filesIn(path) : [path]
  })
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  const [command, folder] = process.argv.slice(2)
  if (command === 'forget' && folder) {
    forget(join(folder, '.next'))
  } else if (command === 'start') {
    prepare(join(import.meta.dirname, '.next'))
    // The server of Next.js's output "standalone", next to this file in the image.
    await import(pathToFileURL(join(import.meta.dirname, 'server.js')).href)
  } else {
    console.error('usage: node keys.mjs forget <folder> | node keys.mjs start')
    process.exit(2)
  }
}
