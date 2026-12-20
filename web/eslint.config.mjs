import { defineConfig, globalIgnores } from 'eslint/config'
import tseslint from 'typescript-eslint'

const message = 'Call the API through a client in src/lib/api, see web/README.md.'

export default defineConfig([
  globalIgnores(['.next/', 'next-env.d.ts', 'src/lib/api/schema.d.ts']),
  {
    files: ['**/*.{ts,tsx,mjs}'],
    languageOptions: { parser: tseslint.parser },
    linterOptions: { reportUnusedDisableDirectives: 'error' },
  },
  {
    files: ['src/**'],
    ignores: ['src/lib/api/**', '**/*.test.{ts,tsx}'],
    rules: {
      'no-restricted-globals': ['error', { name: 'fetch', message }],
      'no-restricted-properties': [
        'error',
        { object: 'window', property: 'fetch', message },
        { object: 'globalThis', property: 'fetch', message },
      ],
      'no-restricted-imports': ['error', { name: 'openapi-fetch', message }],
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
      ],
    },
  },
])
