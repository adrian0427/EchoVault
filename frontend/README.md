# EchoVault frontend

Install dependencies using `npm ci`. The locked jsdom version requires Node
22.22.2+, 24.15.0+, or 26+ (within its supported major ranges).

From `frontend/`, configure and start the app:

```sh
cp .env.example .env.local
npm run dev
```

Open exactly **http://localhost:5173**. Vite uses port 5173 with `strictPort: true`;
if it is occupied, stop the other server before retrying. Using 127.0.0.1, HTTPS,
or a different port changes the origin and does not match the deployed CORS origin.
Restart Vite after changing environment variables. `.env.local` is ignored by Git.
The API URL is public configuration; never place AWS credentials in Vite variables.

Creation and received listing call the configured backend. The active demo account
selects the POST sender and GET recipient through `X-Demo-User`; the form recipient
is independent. Switching accounts clears drafts and feedback and discards results
from previous account requests. An already submitted POST may still persist for the
original sender. Creation is never automatically retried or replaced with mock success.
If its network outcome is uncertain, check before submitting again.

## Verification

```sh
npm run test:run
npm run lint
npm run build
```

Tests stub the environment and fetch; they do not contact AWS or create capsules.
See [the API integration notes](../docs/capsule-api.md#frontend-integration-configuration)
for contracts and network diagnostics. On December 7, 2026, Pacific time, the owner
verified live GET and POST in Chrome at http://localhost:5173 after the IPv4-only API
Gateway configuration was deployed; normal terminal GET also returned HTTP 200.
Chrome displayed existing DynamoDB metadata and created capsule
`1d883ec2-9ff3-4b25-aefd-d990c992bdda` (`test3`, sender/recipient `user2`, status `PENDING`).
It then appeared in the recipient's received-capsules page without private message contents.
Previous local verification passed all 32 frontend tests, lint, and production build;
these checks were not rerun for this documentation update.

**Use Chrome for development and demonstration.** Safari still returned HTTP 403 during
CORS preflight. Private Relay or IP privacy behavior is suspected, not conclusively
verified. Developer B's network access remains unverified. See the
[Batch 0 manual verification record](../docs/deployment-runbook.md#batch-0-manual-browser-verification--december-7-2026-pacific-time)
for evidence and remaining limitations.

# React + TypeScript + Vite

This template provides a minimal setup to get React working in Vite with HMR and some ESLint rules.

Currently, two official plugins are available:

- [@vitejs/plugin-react](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react) uses [Oxc](https://oxc.rs)
- [@vitejs/plugin-react-swc](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react-swc) uses [SWC](https://swc.rs/)

## React Compiler

The React Compiler is not enabled on this template because of its impact on dev & build performances. To add it, see [this documentation](https://react.dev/learn/react-compiler/installation).

## Expanding the ESLint configuration

If you are developing a production application, we recommend updating the configuration to enable type-aware lint rules:

```js
export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      // Other configs...

      // Remove tseslint.configs.recommended and replace with this
      tseslint.configs.recommendedTypeChecked,
      // Alternatively, use this for stricter rules
      tseslint.configs.strictTypeChecked,
      // Optionally, add this for stylistic rules
      tseslint.configs.stylisticTypeChecked,

      // Other configs...
    ],
    languageOptions: {
      parserOptions: {
        project: ['./tsconfig.node.json', './tsconfig.app.json'],
        tsconfigRootDir: import.meta.dirname,
      },
      // other options...
    },
  },
])

```

You can also install [eslint-plugin-react-x](https://npmx.dev/package/eslint-plugin-react-x) and [eslint-plugin-react-dom](https://npmx.dev/package/eslint-plugin-react-dom) for React-specific lint rules:

```js
// eslint.config.js
import reactX from 'eslint-plugin-react-x'
import reactDom from 'eslint-plugin-react-dom'

export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      // Other configs...
      // Enable lint rules for React
      reactX.configs['recommended-typescript'],
      // Enable lint rules for React DOM
      reactDom.configs.recommended,
    ],
    languageOptions: {
      parserOptions: {
        project: ['./tsconfig.node.json', './tsconfig.app.json'],
        tsconfigRootDir: import.meta.dirname,
      },
      // other options...
    },
  },
])

```
