# React + Vite

`support` contains the React workbench. Vite builds its static files into `bundle`. The generated Vue pages use [Arco SuperTable](supertable.md).

## Dev & build
```shell
pnpm install --frozen-lockfile
pnpm dev
pnpm build
```

## Development options

Fast Refresh supports [React with Babel](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react) or [SWC](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react-swc). [React Compiler](https://react.dev/learn/react-compiler/installation) is disabled. See the [TS template](https://github.com/vitejs/vite/tree/main/packages/create-vite/template-react-ts) for [type-aware linting](https://typescript-eslint.io).
