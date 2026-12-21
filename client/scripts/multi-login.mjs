import assert from 'node:assert/strict'
import { parseArgs } from 'node:util'
import { chromium } from 'playwright'

const { values } = parseArgs({
  options: {
    users: { type: 'string', default: '2' },
    'same-account': { type: 'boolean', default: false },
    url: { type: 'string', default: 'http://localhost:5173' },
    verify: { type: 'boolean', default: false },
    headless: { type: 'boolean', default: false },
    help: { type: 'boolean', short: 'h', default: false },
  },
})

if (values.help) {
  console.log(`npm run dev:multi -- [--users 2] [--same-account] [--url http://localhost:5173]
  --verify    브라우저 새로고침, WebSocket 연결, 로그아웃 및 세션 분리를 확인하고 종료
  --headless  --verify 실행 시 브라우저 창을 표시하지 않음`)
} else {
  await run().catch((error) => {
    console.error(error.message)
    process.exitCode = 1
  })
}

async function run() {
  const count = Number(values.users)
  assert(Number.isSafeInteger(count) && count > 0, '--users는 양의 정수여야 합니다.')
  assert(!values.verify || count >= 2, '--verify에는 두 명 이상의 사용자가 필요합니다.')
  assert(!values.headless || values.verify, '--headless는 --verify와 함께 지정하세요.')

  const origin = new URL(values.url)
  assert(origin.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(origin.hostname)
    && !origin.username && !origin.password && origin.pathname === '/' && !origin.search && !origin.hash,
  '--url에는 로컬 웹 출처만 지정할 수 있습니다.')

  const browser = await chromium.launch({ headless: values.headless })
  const users = []
  try {
    for (let index = 0; index < count; index += 1) {
      const name = `player-${values['same-account'] ? 1 : index + 1}`
      const context = await browser.newContext({ baseURL: origin.origin })
      try {
        const response = await context.request.post('/api/dev/login', {
          data: { testUser: name },
          headers: { Origin: origin.origin },
          maxRedirects: 0,
        })
        if (response.status() !== 200) {
          throw new Error(`테스트 로그인 실패 (HTTP ${response.status()}). 서버의 로컬 로그인 설정을 확인하세요.`)
        }
        const login = await response.json()
        const session = await readSession(context)
        assert.equal(session.playerId, login.playerId, '로그인과 세션의 사용자 ID가 일치해야 합니다.')
        assert.equal(session.displayName, name, '로그인한 사용자의 표시 이름이 일치해야 합니다.')
        const cookie = (await context.cookies()).find((entry) => entry.name === 'JSESSIONID')
        assert(cookie?.httpOnly, 'HttpOnly 세션 쿠키가 필요합니다.')

        const page = await context.newPage()
        await page.goto(origin.origin)
        await waitForHarbor(page, name)
        users.push({ name, context, page, session, sessionId: cookie.value })
        console.log(`${name} (사용자 ID ${session.playerId}) 접속 완료`)
      } catch (error) {
        throw new Error(`${name}: ${error.message}`, { cause: error })
      }
    }

    assert.equal(new Set(users.map((user) => user.sessionId)).size, count, '브라우저별 세션은 독립적이어야 합니다.')
    assert.equal(new Set(users.map((user) => user.session.playerId)).size,
      values['same-account'] ? 1 : count, '요청한 사용자 구성이 유지되어야 합니다.')

    if (values.verify) {
      await verifyConnections(users)
      console.log('세션 재사용, WebSocket 연결, 로그아웃 및 세션 분리 검증 완료')
    } else {
      console.log('각 브라우저에서 직접 플레이할 수 있습니다. 모든 창을 닫거나 Ctrl+C로 종료하세요.')
      await Promise.all(users.map(({ page }) => page.isClosed()
        ? Promise.resolve()
        : page.waitForEvent('close', { timeout: 0 })))
    }
  } finally {
    await browser.close()
  }
}

async function readSession(context) {
  const response = await context.request.get('/api/session', { maxRedirects: 0 })
  assert.equal(response.status(), 200, '인증 세션 조회에 실패했습니다.')
  const session = await response.json()
  assert(typeof session.playerId === 'string' && session.playerId.length > 0, '사용자 ID가 없습니다.')
  assert(typeof session.displayName === 'string' && Number.isFinite(Date.parse(session.expiresAt)), '세션 응답이 올바르지 않습니다.')
  return session
}

async function waitForHarbor(page, name) {
  await page.getByRole('main', { name: '코디버스 항구' }).waitFor()
  await page.getByText(`${name}님, 환영해요!`, { exact: true }).waitFor()
  await page.locator('.harbor-canvas--ready canvas').waitFor()
}

async function openHarborSocket(page) {
  return page.evaluateHandle(() => new Promise((resolve, reject) => {
    const url = new URL('/ws/harbor', location.origin)
    url.protocol = 'ws:'
    const socket = new WebSocket(url)
    const timeout = setTimeout(() => {
      socket.close()
      reject(new Error('WebSocket 연결 시간 초과'))
    }, 10000)
    socket.addEventListener('open', () => {
      clearTimeout(timeout)
      resolve(socket)
    }, { once: true })
    socket.addEventListener('error', () => {
      clearTimeout(timeout)
      reject(new Error('WebSocket 인증 또는 연결 실패'))
    }, { once: true })
  }))
}

async function verifyConnections(users) {
  const [first, ...others] = users
  await first.page.reload()
  await waitForHarbor(first.page, first.name)
  assert.equal((await readSession(first.context)).playerId, first.session.playerId)

  // P3 준비 단계에서는 현재 핸드셰이크와 로그인 세션 종료를 직접 확인한다.
  const sockets = await Promise.all(users.map(({ page }) => openHarborSocket(page)))
  for (const socket of sockets) {
    assert(await socket.evaluate((connection) => connection.readyState === WebSocket.OPEN), 'WebSocket이 열려 있어야 합니다.')
  }
  const [firstSocket, ...otherSockets] = sockets
  const closed = firstSocket.evaluate((socket) => new Promise((resolve, reject) => {
    if (socket.readyState === WebSocket.CLOSED) {
      resolve()
      return
    }
    const timeout = setTimeout(() => reject(new Error('로그아웃 후 WebSocket이 종료되지 않았습니다.')), 10000)
    socket.addEventListener('close', () => {
      clearTimeout(timeout)
      resolve()
    }, { once: true })
  }))
  await Promise.all([closed, first.page.getByRole('button', { name: '로그아웃', exact: true }).click()])
  await first.page.getByRole('button', { name: '디스코드로 로그인', exact: true }).waitFor()
  assert.equal((await first.context.request.get('/api/session')).status(), 401)

  for (const [index, user] of others.entries()) {
    assert.equal((await readSession(user.context)).playerId, user.session.playerId)
    assert(await otherSockets[index].evaluate((socket) => socket.readyState === WebSocket.OPEN),
      `${user.name}의 WebSocket이 유지되어야 합니다.`)
  }
  await Promise.all(others.map(({ page }) => page.getByRole('button', { name: '로그아웃', exact: true }).click()))
  await Promise.all(others.map(({ page }) => page.getByRole('button', { name: '디스코드로 로그인', exact: true }).waitFor()))
}
