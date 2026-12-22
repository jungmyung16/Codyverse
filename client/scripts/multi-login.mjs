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
  --verify    브라우저 새로고침, 실시간 이벤트, 재접속 또는 연결 교체, 로그아웃을 확인하고 종료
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
      console.log('세션 재사용, 실시간 이벤트, 연결 수명 및 로그아웃 검증 완료')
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

async function openHarborSocket(user) {
  const connection = await user.page.evaluateHandle(() => new Promise((resolve, reject) => {
    const url = new URL('/ws/harbor', location.origin)
    url.protocol = 'ws:'
    const socket = new WebSocket(url)
    const state = { socket, events: [] }
    socket.addEventListener('message', (event) => state.events.push(JSON.parse(event.data)))
    const timeout = setTimeout(() => {
      socket.close()
      reject(new Error('WebSocket 연결 시간 초과'))
    }, 10000)
    socket.addEventListener('open', () => {
      clearTimeout(timeout)
      resolve(state)
    }, { once: true })
    socket.addEventListener('error', () => {
      clearTimeout(timeout)
      reject(new Error('WebSocket 인증 또는 연결 실패'))
    }, { once: true })
  }))
  const snapshot = await receive(connection, 'HARBOR_SNAPSHOT')
  assert.equal(snapshot.mapId, 'harbor')
  assert.equal(snapshot.self.playerId, user.session.playerId)
  assert(!snapshot.players.some((player) => player.playerId === snapshot.self.playerId))
  assert.deepEqual(snapshot.self.equipment, { hat: null, faceAccessory: null, handheld: null })
  return { connection, snapshot }
}

async function receive(connection, type, playerId) {
  return connection.evaluate((state, expected) => new Promise((resolve, reject) => {
    const deadline = Date.now() + 10000
    function poll() {
      const index = state.events.findIndex((event) => event.type === expected.type
        && (expected.playerId === undefined
          || (event.payload.playerId ?? event.payload.player?.playerId) === expected.playerId))
      if (index !== -1) {
        resolve(state.events.splice(index, 1)[0].payload)
      } else if (state.socket.readyState === WebSocket.CLOSED || Date.now() >= deadline) {
        reject(new Error(expected.type + ' 이벤트를 받지 못했습니다.'))
      } else {
        setTimeout(poll, 20)
      }
    }
    poll()
  }), { type, playerId })
}

async function send(connection, type, payload = {}) {
  await connection.evaluate((state, event) => state.socket.send(JSON.stringify(event)), { type, payload })
}

async function waitForClosed(connection) {
  await connection.evaluate((state) => new Promise((resolve, reject) => {
    if (state.socket.readyState === WebSocket.CLOSED) {
      resolve()
      return
    }
    const timeout = setTimeout(() => reject(new Error('WebSocket이 종료되지 않았습니다.')), 10000)
    state.socket.addEventListener('close', () => {
      clearTimeout(timeout)
      resolve()
    }, { once: true })
  }))
}

async function logout(user) {
  await user.page.getByRole('button', { name: '로그아웃', exact: true }).click()
  await user.page.getByRole('button', { name: '디스코드로 로그인', exact: true }).waitFor()
  assert.equal((await user.context.request.get('/api/session')).status(), 401)
}

async function verifyConnections(users) {
  const [first] = users
  await first.page.reload()
  await waitForHarbor(first.page, first.name)
  assert.equal((await readSession(first.context)).playerId, first.session.playerId)

  // 클라이언트 P1은 게임 소켓이 없으므로 이 검증에서는 페이지에서 직접 연결한다.
  if (values['same-account']) {
    await verifyReplacement(users)
  } else {
    await verifyDistinctPlayers(users)
  }
}

async function verifyReplacement(users) {
  let active
  for (const user of users) {
    const next = await openHarborSocket(user)
    if (active) {
      assert.equal(next.snapshot.self.x, active.snapshot.self.x)
      assert.equal(next.snapshot.self.y, active.snapshot.self.y)
      await receive(active.connection, 'SESSION_REPLACED')
      await waitForClosed(active.connection)
    }
    active = next
  }
  for (const user of users.slice(0, -1)) {
    assert.equal((await readSession(user.context)).playerId, user.session.playerId)
    await logout(user)
    assert(await active.connection.evaluate((state) => state.socket.readyState === WebSocket.OPEN),
      '이전 로그인 종료가 새 활성 연결을 닫으면 안 됩니다.')
  }
  const last = users.at(-1)
  assert.equal((await readSession(last.context)).playerId, last.session.playerId)
  await logout(last)
  await waitForClosed(active.connection)
}

async function verifyDistinctPlayers(users) {
  const connected = []
  for (const user of users) {
    const next = await openHarborSocket(user)
    for (const previous of connected) {
      assert(next.snapshot.players.some((player) => player.playerId === previous.snapshot.self.playerId))
      await receive(previous.connection, 'PLAYER_JOINED', user.session.playerId)
    }
    connected.push(next)
  }

  const [first, ...others] = connected
  const [firstUser, ...otherUsers] = users
  const self = first.snapshot.self
  assert.notDeepEqual([self.x, self.y], [others[0].snapshot.self.x, others[0].snapshot.self.y])
  // 첫 이동 요청까지 서버가 이동 허용 시간을 누적하도록 한다.
  await firstUser.page.waitForTimeout(150)
  const move = { x: self.x, y: self.y - 4, direction: 'UP', moving: true, seq: 1 }
  await send(first.connection, 'MOVE', move)
  for (const other of others) {
    const moved = await receive(other.connection, 'PLAYER_MOVED', self.playerId)
    assert.equal(moved.y, move.y)
  }
  await send(first.connection, 'MOVE', { ...move, x: -100, seq: 2 })
  const correction = await receive(first.connection, 'POSITION_CORRECTED')
  assert.equal(correction.seq, 2)
  assert.equal(correction.x, move.x)
  assert.equal(correction.y, move.y)

  await send(first.connection, 'WAVE')
  await receive(first.connection, 'WAVE', self.playerId)
  for (const other of others) {
    if (Math.hypot(other.snapshot.self.x - move.x, other.snapshot.self.y - move.y) <= 128) {
      await receive(other.connection, 'WAVE', self.playerId)
    }
  }

  // LEAVE 없이 연결을 닫으면 유예 시간 동안 마지막 위치가 유지된다.
  await first.connection.evaluate((state) => state.socket.close())
  await waitForClosed(first.connection)
  for (const other of others) {
    const stopped = await receive(other.connection, 'PLAYER_MOVED', self.playerId)
    assert.equal(stopped.moving, false)
  }
  const resumed = await openHarborSocket(firstUser)
  assert.equal(resumed.snapshot.self.x, move.x)
  assert.equal(resumed.snapshot.self.y, move.y)
  assert.equal(resumed.snapshot.self.moving, false)

  await resumed.connection.evaluate((state) => state.socket.close())
  await waitForClosed(resumed.connection)
  for (const other of others) {
    await receive(other.connection, 'PLAYER_LEFT', self.playerId)
  }
  const fresh = await openHarborSocket(firstUser)
  for (const other of others) {
    await receive(other.connection, 'PLAYER_JOINED', self.playerId)
  }

  await logout(firstUser)
  await waitForClosed(fresh.connection)
  for (const [index, user] of otherUsers.entries()) {
    await receive(others[index].connection, 'PLAYER_LEFT', self.playerId)
    assert.equal((await readSession(user.context)).playerId, user.session.playerId)
    assert(await others[index].connection.evaluate((state) => state.socket.readyState === WebSocket.OPEN))
  }
  for (const [index, user] of otherUsers.entries()) {
    await logout(user)
    await waitForClosed(others[index].connection)
  }
}
