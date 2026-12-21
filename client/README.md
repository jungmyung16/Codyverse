# React + TypeScript + Vite

## 로컬 다중 접속 검증

개발자 한 명이 여러 아바타의 접속을 확인할 수 있도록 Playwright가 사용자별 브라우저 세션을 생성한다.

1. 로컬 개발 PostgreSQL을 사용하도록 서버를 구성하고 IntelliJ 실행 환경에 `SPRING_PROFILES_ACTIVE=local`, `LOCAL_TEST_LOGIN_ENABLED=true`를 지정한 후 서버를 실행한다. 기존 서버 실행에 필요한 DB 및 디스코드 설정도 준비한다.
2. 루트 `.env`에서 `VITE_API_BASE_URL`을 비우고 `API_PROXY_TARGET=http://localhost:8080`을 사용한다. 기본 웹 출처는 `http://localhost:5173`이며 서버의 `WEB_ORIGIN`과 일치해야 한다.
3. `client/`에서 의존성과 Chromium을 설치하고 Vite 개발 서버를 실행한다.

   ```bash
   npm ci
   npx playwright install chromium
   npm run dev
   ```

4. 별도 터미널의 `client/`에서 다음 명령을 실행한다.

   ```bash
   npm run dev:multi
   npm run dev:multi -- --users 3
   npm run dev:multi -- --users 2 --same-account
   ```

   기본 실행은 `player-1`, `player-2` 두 사용자를 자동 로그인한다. `--users`로 창 수를 지정하고 `--same-account`로 동일한 사용자 ID의 독립 세션을 열 수 있다. 로컬 웹 주소를 변경한 경우 `--url http://localhost:5173` 옵션에 해당 주소를 지정한다. 각 브라우저에서 직접 조작하고 모든 창을 닫거나 `Ctrl+C`로 종료한다.

P3 준비 단계의 자동 확인을 실행하려면 다음 명령을 사용한다. 새로고침 후 세션 재사용, `/ws/harbor` 연결, 한 창의 로그아웃과 해당 WebSocket 종료, 다른 창의 세션 유지를 검증한 뒤 종료한다.

```bash
npm run dev:multi -- --verify
npm run dev:multi -- --verify --same-account
npm run dev:multi -- --verify --headless
```

검증 모드의 WebSocket 연결은 현재 서버의 인증 핸드셰이크를 확인하기 위한 연결이다. P3 실시간 게임 연결 구현 시 해당 시나리오를 갱신한다. 서버에서 개발 로그인을 활성화하지 않았으면 로그인 요청이 실패한다. 사용을 마치면 `LOCAL_TEST_LOGIN_ENABLED=false`로 설정하고 서버를 재시작한다.

[개발 로그인 API](../docs/server/api.md#로컬-개발용-로그인)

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
