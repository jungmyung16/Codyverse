import assert from 'node:assert/strict'
import { parseArgs } from 'node:util'
import { setTimeout as delay } from 'node:timers/promises'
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
  --verify    실제 게임 소켓의 입장·이동·손인사·퇴장 및 연결 교체를 확인하고 종료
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
        const sockets = observeHarborSockets(page)
        await page.goto(origin.origin)
        await waitForHarbor(page, name)
        const socket = await waitFor(() => sockets.find((connection) => connection.received.some(
          (message) => message.type === 'HARBOR_SNAPSHOT',
        )), `${name}의 게임 소켓 입장 스냅샷을 기다리다 실패했습니다.`)
        const user = { name, context, page, session, sessionId: cookie.value, socket, sockets }
        users.push(user)
        if (values.verify && values['same-account'] && index === 0) user.finalPosition = await walk(user)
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
      console.log('실제 게임 소켓과 다중 접속 검증 완료')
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
  await page.locator('.harbor-stage[data-connection="connected"] .harbor-canvas--ready canvas').waitFor()
}

function observeHarborSockets(page) {
  const sockets = []
  page.on('websocket', (socket) => {
    if (new URL(socket.url()).pathname !== '/ws/harbor') return
    const connection = { received: [], sent: [], closed: false }
    sockets.push(connection)
    function record(messages, payload) {
      try {
        messages.push(JSON.parse(payload.toString()))
      } catch {
        // 게임 이벤트 확인에는 JSON 프레임만 사용한다.
      }
    }
    socket.on('framereceived', ({ payload }) => record(connection.received, payload))
    socket.on('framesent', ({ payload }) => record(connection.sent, payload))
    socket.on('close', () => { connection.closed = true })
  })
  return sockets
}

async function waitFor(read, message) {
  const deadline = Date.now() + 15000
  while (Date.now() < deadline) {
    const result = read()
    if (result) return result
    await delay(25)
  }
  throw new Error(message)
}

function snapshot(socket) {
  return socket.received.find((message) => message.type === 'HARBOR_SNAPSHOT')?.payload
}

function received(socket, type, condition = () => true, start = 0) {
  return waitFor(() => socket.received.slice(start).find((message) =>
    message.type === type && condition(message.payload)), `${type} 수신을 확인하지 못했습니다.`)
}

async function walk(user) {
  const start = user.socket.sent.length
  await user.page.bringToFront()
  await user.page.keyboard.down('ArrowUp')
  try {
    await delay(350)
  } finally {
    await user.page.keyboard.up('ArrowUp')
  }
  const stop = await waitFor(() => user.socket.sent.slice(start).find((message) =>
    message.type === 'MOVE' && !message.payload.moving), '정지 좌표 전송을 확인하지 못했습니다.')
  const moves = user.socket.sent.slice(start).filter((message) => message.type === 'MOVE')
  assert(moves.some((message) => message.payload.moving), '이동 중 좌표를 전송해야 합니다.')
  for (let index = 1; index < moves.length; index += 1) {
    assert(moves[index].payload.seq > moves[index - 1].payload.seq, '이동 순번이 증가해야 합니다.')
  }
  return stop.payload
}

async function verifyConnections(users) {
  for (const user of users) {
    assert.equal(snapshot(user.socket)?.self.playerId, user.session.playerId, '스냅샷의 본인 ID가 일치해야 합니다.')
  }

  if (values['same-account']) {
    const newest = users.at(-1)
    const [first, second] = users
    const final = first.finalPosition
    const correction = first.socket.received.findLast((message) => message.type === 'POSITION_CORRECTED' && message.payload.seq === final.seq)
    const accepted = correction?.payload ?? final
    const inherited = snapshot(second.socket).self
    assert(Math.abs(inherited.x - accepted.x) < 0.01 && Math.abs(inherited.y - accepted.y) < 0.01,
      '새 연결이 기존 아바타 위치를 이어받아야 합니다.')
    assert.deepEqual(inherited.equipment, snapshot(first.socket).self.equipment, '기존 코디를 이어받아야 합니다.')
    for (const previous of users.slice(0, -1)) {
      await received(previous.socket, 'SESSION_REPLACED')
      await previous.page.getByText('다른 창에서 접속했어요.', { exact: true }).waitFor()
      await waitFor(() => previous.socket.closed, '교체된 소켓이 닫히지 않았습니다.')
      assert.equal((await readSession(previous.context)).playerId, newest.session.playerId)
      assert(!previous.sockets.some((socket) => !socket.closed), '교체된 창이 자동으로 다시 연결되었습니다.')
    }
    assert(!newest.socket.closed, '가장 최근 연결이 유지되어야 합니다.')
    await logout(newest)
    return
  }

  const [first, second, ...others] = users
  assert(snapshot(second.socket).players.some((player) => player.playerId === first.session.playerId),
    '두 번째 방문자의 스냅샷에 첫 번째 아바타가 있어야 합니다.')
  await received(first.socket, 'PLAYER_JOINED', ({ player }) => player.playerId === second.session.playerId)

  const moveStart = second.socket.received.length
  const final = await walk(first)
  await received(second.socket, 'PLAYER_MOVED', (payload) => payload.playerId === first.session.playerId &&
    !payload.moving && Math.abs(payload.x - final.x) < 0.01 && Math.abs(payload.y - final.y) < 0.01, moveStart)

  // 기본 분산 시작점에서 광장 방향으로 조금 움직이면 상대와 손인사 거리 안에 있다.
  const firstWaveStart = first.socket.received.length
  const secondWaveStart = second.socket.received.length
  await first.page.keyboard.press('KeyF')
  await Promise.all([
    received(first.socket, 'WAVE', ({ playerId }) => playerId === first.session.playerId, firstWaveStart),
    received(second.socket, 'WAVE', ({ playerId }) => playerId === first.session.playerId, secondWaveStart),
  ])

  const beforeReload = first.sockets.length
  await first.page.reload()
  await waitForHarbor(first.page, first.name)
  first.socket = await waitFor(() => first.sockets.slice(beforeReload).find((socket) => snapshot(socket)),
    '새로고침 후 게임 소켓을 연결하지 못했습니다.')
  assert.equal((await readSession(first.context)).playerId, first.session.playerId)

  const beforeLeave = second.socket.received.length
  await first.page.getByRole('button', { name: '항구 나가기', exact: true }).click()
  await received(second.socket, 'PLAYER_LEFT', ({ playerId }) => playerId === first.session.playerId, beforeLeave)
  await first.page.getByText('항구에서 나왔어요.', { exact: true }).waitFor()
  assert.equal((await readSession(first.context)).playerId, first.session.playerId)
  const beforeRejoin = first.sockets.length
  await first.page.getByRole('button', { name: '다시 입장', exact: true }).click()
  await waitForHarbor(first.page, first.name)
  first.socket = await waitFor(() => first.sockets.slice(beforeRejoin).find((socket) => snapshot(socket)),
    '명시적 퇴장 후 재입장에 실패했습니다.')

  const beforeLogout = second.socket.received.length
  await logout(first)
  await received(second.socket, 'PLAYER_LEFT', ({ playerId }) => playerId === first.session.playerId, beforeLogout)
  for (const user of [second, ...others]) {
    assert.equal((await readSession(user.context)).playerId, user.session.playerId)
    assert(!user.socket.closed, `${user.name}의 게임 연결이 유지되어야 합니다.`)
  }
  await Promise.all([second, ...others].map(logout))
}

async function logout(user) {
  await user.page.getByRole('button', { name: '로그아웃', exact: true }).click()
  await user.page.getByRole('button', { name: '디스코드로 로그인', exact: true }).waitFor()
  await waitFor(() => user.socket.closed, '로그아웃 후 게임 소켓이 종료되지 않았습니다.')
  assert.equal((await user.context.request.get('/api/session')).status(), 401)
}
