import next from '@next/eslint-plugin-next'
import { defineConfig, globalIgnores } from 'eslint/config'
import accessibility from 'eslint-plugin-jsx-a11y'
import hooks from 'eslint-plugin-react-hooks'
import tseslint from 'typescript-eslint'

const message = 'Call the API through a client in src/lib/api, see web/README.md.'

// A class that does not exist simply has no effect, so nobody would notice these.
const COLOURS = 'bg|text|border|ring|outline|from|via|to|fill|stroke|divide|shadow|decoration|caret'
const outsideTheTheme = [
  [
    'a colour of Tailwind',
    new RegExp(`(^|[ :])(${COLOURS})-(white|black|[a-z]+-[0-9]{2,3})(?![0-9a-z-])`),
  ],
  ['a colour by its value', /#[0-9a-fA-F]{3,8}(?![0-9a-zA-Z])|(rgba?|hsla?|oklch)\(/],
  ['a size or colour in brackets', /[a-z]-\[[^\] ]+\](?!:)/],
  ['the dark mode, which does not exist', /(^|[ :])dark:/],
].flatMap(([what, pattern]) =>
  ['Literal[value=', 'TemplateElement[value.raw='].map((kind) => ({
    selector: `${kind}${pattern}]`,
    message: `This is ${what}. Use a name of the theme, see src/styles/globals.css.`,
  })),
)

export default defineConfig([
  globalIgnores(['.next/', 'next-env.d.ts', 'src/lib/api/schema.d.ts']),
  {
    files: ['**/*.{ts,tsx,mjs}'],
    languageOptions: { parser: tseslint.parser },
    linterOptions: { reportUnusedDisableDirectives: 'error' },
  },
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      tseslint.configs.recommendedTypeChecked,
      hooks.configs.flat.recommended,
      accessibility.flatConfigs.strict,
      next.configs['core-web-vitals'],
    ],
    languageOptions: { parserOptions: { projectService: true } },
  },
  {
    files: ['src/**'],
    // The logo is the one drawing with colours of its own.
    ignores: [
      'src/lib/api/**',
      'src/components/brand/Logo.tsx',
      'src/test/**',
      '**/*.test.{ts,tsx}',
    ],
    rules: {
      'no-restricted-globals': ['error', { name: 'fetch', message }],
      'no-restricted-properties': [
        'error',
        { object: 'window', property: 'fetch', message },
        { object: 'globalThis', property: 'fetch', message },
      ],
      'no-restricted-imports': [
        'error',
        {
          paths: [{ name: 'openapi-fetch', message }],
          patterns: [
            { group: ['@/test/*', '**/test/*'], message: 'Made-up data never reaches a shopper.' },
          ],
        },
      ],
      // An address built by hand has no type, so a change in the API would go unnoticed.
      // The clients take addresses too, as the first argument of GET, POST and so on.
      'no-restricted-syntax': [
        'error',
        {
          selector:
            ':not(CallExpression[callee.property.name=/^(GET|POST|PUT|PATCH|DELETE)$/]) > Literal[value=/^.?api.v1/]',
          message,
        },
        { selector: 'TemplateElement[value.raw=/api.v1/]', message },
        ...outsideTheTheme,
      ],
    },
  },
  {
    files: ['**/*.test.{ts,tsx}', 'e2e/**'],
    rules: {
      'no-restricted-syntax': [
        'error',
        {
          selector:
            'MemberExpression:matches([object.name=/^(it|test|describe)$/], [object.property.name="describe"])[property.name=/^(only|skip|skipIf|runIf|todo|fixme)$/]',
          message: 'A test that does not run looks like one that passed.',
        },
        {
          selector: 'MemberExpression[property.name="waitForTimeout"]',
          message:
            'Too short on a slow computer, and wasted on a fast one. Wait for what you need.',
        },
      ],
    },
  },
])
