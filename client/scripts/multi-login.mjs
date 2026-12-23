import assert from 'node:assert/strict'
import { parseArgs } from 'node:util'
import { setTimeout as delay } from 'node:timers/promises'
import { chromium } from 'playwright'

const AVATARS = [
  { id: 'harbor-spirit', name: '항구 정령' },
  { id: 'baby-seal', name: '아기 물범' },
  { id: 'sea-otter', name: '바다 해달' },
]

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
  --verify    아바타 선택·변경·공유와 실제 게임 소켓의 입장·이동·보정·손인사·재접속·퇴장 및 연결 교체를 확인하고 종료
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

        const user = { name, context, session, sessionId: cookie.value, url: origin.origin, preferredAvatar: AVATARS[index % AVATARS.length] }
        await openHarborPage(user)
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

async function readAppearance(context) {
  const response = await context.request.get('/api/avatar/appearance')
  assert.equal(response.status(), 200, '저장된 외형 조회에 실패했습니다.')
  return response.json()
}

async function openHarborPage(user) {
  user.page = await user.context.newPage()
  user.sockets = observeHarborSockets(user.page)
  if (values.verify) await installVerificationControls(user.page)
  const stored = await readAppearance(user.context)
  await user.page.goto(user.url)
  if (stored.avatarId === null) {
    const enter = user.page.getByRole('button', { name: '이 아바타로 입장', exact: true })
    await enter.waitFor()
    assert(await enter.isDisabled(), '기본 아바타를 선택하기 전에 입장할 수 없어야 합니다.')
    assert.equal(user.sockets.length, 0, '아바타 선택 전에는 게임 소켓을 연결하지 않아야 합니다.')
    await user.page.getByRole('button', { name: user.preferredAvatar.name, exact: true }).click()
    await enter.click()
  }
  await waitForGameSocket(user, 0)
  user.appearance = await readAppearance(user.context)
  assert.equal(user.appearance.avatarId, stored.avatarId ?? user.preferredAvatar.id)
  assert.deepEqual(user.appearance.equipment, stored.equipment, '기존 장착 상태를 유지해야 합니다.')
}

async function waitForGameSocket(user, start) {
  user.socket = await waitFor(() => user.sockets.slice(start).find((socket) => !socket.closed && snapshot(socket)),
    `${user.name}의 게임 소켓 입장 스냅샷을 기다리다 실패했습니다.`)
  await waitForHarbor(user.page, user.name)
}

async function installVerificationControls(page) {
  await page.addInitScript(() => {
    const nativeSend = WebSocket.prototype.send
    const control = { socket: null, corruptNextStop: false }
    window.__harborVerification = control
    // 실제 게임 연결에서만 검증용 잘못된 좌표를 한 번 전송한다.
    WebSocket.prototype.send = function (data) {
      if (new URL(this.url).pathname === '/ws/harbor') {
        control.socket = this
        if (control.corruptNextStop && typeof data === 'string') {
          const message = JSON.parse(data)
          if (message.type === 'MOVE' && !message.payload.moving) {
            control.corruptNextStop = false
            message.payload.x = -100
            data = JSON.stringify(message)
          }
        }
      }
      return nativeSend.call(this, data)
    }
  })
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
    const state = snapshot(user.socket)
    assert.equal(state.mapId, 'harbor')
    assert.equal(state.self.playerId, user.session.playerId, '스냅샷의 본인 ID가 일치해야 합니다.')
    assert(!state.players.some((player) => player.playerId === state.self.playerId))
    assert.equal(state.self.avatarId, user.appearance.avatarId)
    assert.deepEqual(state.self.equipment, user.appearance.equipment)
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
    assert.equal(inherited.avatarId, snapshot(first.socket).self.avatarId, '기본 아바타를 이어받아야 합니다.')
    assert.deepEqual(inherited.equipment, snapshot(first.socket).self.equipment, '기존 코디를 이어받아야 합니다.')
    for (const previous of users.slice(0, -1)) {
      await received(previous.socket, 'SESSION_REPLACED')
      await previous.page.getByText('다른 창에서 접속했어요.', { exact: true }).waitFor()
      await waitFor(() => previous.socket.closed, '교체된 소켓이 닫히지 않았습니다.')
      assert.equal((await readSession(previous.context)).playerId, newest.session.playerId)
      assert(!previous.sockets.some((socket) => !socket.closed), '교체된 창이 자동으로 다시 연결되었습니다.')
      await logout(previous)
      assert(!newest.socket.closed, '이전 로그인 종료가 새 활성 연결을 닫으면 안 됩니다.')
    }
    assert(!newest.socket.closed, '가장 최근 연결이 유지되어야 합니다.')
    await logout(newest)
    return
  }

  const [first, second, ...others] = users
  const peers = [second, ...others]
  for (let index = 1; index < users.length; index += 1) {
    const current = users[index]
    for (const previous of users.slice(0, index)) {
      const remote = snapshot(current.socket).players.find((player) => player.playerId === previous.session.playerId)
      assert.equal(remote?.avatarId, previous.appearance.avatarId, '상대의 기본 아바타 ID가 일치해야 합니다.')
      await received(previous.socket, 'PLAYER_JOINED', ({ player }) => player.playerId === current.session.playerId)
    }
  }
  const firstSpawn = snapshot(first.socket).self
  const secondSpawn = snapshot(second.socket).self
  assert.notDeepEqual([firstSpawn.x, firstSpawn.y], [secondSpawn.x, secondSpawn.y])

  await verifyAvatarChange(first, peers)

  const moveStarts = peers.map((peer) => peer.socket.received.length)
  const final = await walk(first)
  await Promise.all(peers.map((peer, index) => received(peer.socket, 'PLAYER_MOVED', (payload) =>
    payload.playerId === first.session.playerId && !payload.moving && samePosition(payload, final), moveStarts[index])))

  const accepted = await verifyCorrection(first, peers)

  // 기본 분산 시작점에서 광장 방향으로 조금 움직이면 상대와 손인사 거리 안에 있다.
  const firstWaveStart = first.socket.received.length
  const waveStarts = peers.map((peer) => peer.socket.received.length)
  await first.page.keyboard.press('KeyF')
  await Promise.all([
    received(first.socket, 'WAVE', ({ playerId }) => playerId === first.session.playerId, firstWaveStart),
    ...peers.flatMap((peer, index) => {
      const position = snapshot(peer.socket).self
      return Math.hypot(position.x - accepted.x, position.y - accepted.y) <= 128
        ? [received(peer.socket, 'WAVE', ({ playerId }) => playerId === first.session.playerId, waveStarts[index])]
        : []
    }),
  ])

  await verifyReconnect(first, peers, accepted)

  const beforeReload = first.sockets.length
  await first.page.reload()
  await waitForGameSocket(first, beforeReload)
  assert.equal((await readSession(first.context)).playerId, first.session.playerId)
  assert.equal(snapshot(first.socket).self.avatarId, first.appearance.avatarId)
  assert.deepEqual(snapshot(first.socket).self.equipment, first.appearance.equipment)

  const beforeLeave = second.socket.received.length
  await first.page.getByRole('button', { name: '항구 나가기', exact: true }).click()
  await received(second.socket, 'PLAYER_LEFT', ({ playerId }) => playerId === first.session.playerId, beforeLeave)
  await first.page.getByText('항구에서 나왔어요.', { exact: true }).waitFor()
  assert.equal((await readSession(first.context)).playerId, first.session.playerId)
  const beforeRejoin = first.sockets.length
  await first.page.getByRole('button', { name: '다시 입장', exact: true }).click()
  await waitForGameSocket(first, beforeRejoin)

  const beforeLogout = second.socket.received.length
  await logout(first)
  await received(second.socket, 'PLAYER_LEFT', ({ playerId }) => playerId === first.session.playerId, beforeLogout)
  for (const user of [second, ...others]) {
    assert.equal((await readSession(user.context)).playerId, user.session.playerId)
    assert(!user.socket.closed, `${user.name}의 게임 연결이 유지되어야 합니다.`)
  }
  await Promise.all([second, ...others].map(logout))
}

async function verifyAvatarChange(user, peers) {
  const previous = user.appearance
  const choice = AVATARS.find((avatar) => avatar.id !== previous.avatarId && avatar.id !== peers[0].appearance.avatarId)
  const items = user.page.getByRole('button', { name: '아이템', exact: true })
  const dialog = user.page.getByRole('dialog', { name: '아이템' })
  await items.click()
  await dialog.getByRole('button', { name: choice.name, exact: true }).click()
  await dialog.getByRole('button', { name: '취소', exact: true }).click()
  assert.deepEqual(await readAppearance(user.context), previous, '취소하면 저장된 외형을 유지해야 합니다.')

  const starts = [user, ...peers].map((peer) => peer.socket.received.length)
  await items.click()
  await dialog.getByRole('button', { name: choice.name, exact: true }).click()
  await dialog.getByRole('button', { name: '적용', exact: true }).click()
  const changed = await Promise.all([user, ...peers].map((peer, index) => received(peer.socket, 'EQUIPMENT_CHANGED',
    (payload) => payload.playerId === user.session.playerId && payload.avatarId === choice.id, starts[index])))
  for (const message of changed) assert.deepEqual(message.payload.equipment, previous.equipment)
  await dialog.waitFor({ state: 'hidden' })
  user.appearance = await readAppearance(user.context)
  assert.deepEqual(user.appearance, { avatarId: choice.id, equipment: previous.equipment })
}

function samePosition(left, right) {
  return Math.abs(left.x - right.x) < 0.01 && Math.abs(left.y - right.y) < 0.01
}

async function verifyCorrection(user, peers) {
  const correctionStart = user.socket.received.length
  const moveStarts = peers.map((peer) => peer.socket.received.length)
  await user.page.evaluate(() => { window.__harborVerification.corruptNextStop = true })
  const invalid = await walk(user)
  assert.equal(invalid.x, -100, '검증용 좌표가 실제 게임 소켓으로 전송되어야 합니다.')
  const { payload: correction } = await received(user.socket, 'POSITION_CORRECTED',
    (payload) => payload.seq === invalid.seq, correctionStart)
  assert(correction.x >= 0 && correction.y >= 0, '서버가 허용한 좌표로 보정해야 합니다.')
  await Promise.all(peers.map((peer, index) => received(peer.socket, 'PLAYER_MOVED', (payload) =>
    payload.playerId === user.session.playerId && !payload.moving && samePosition(payload, correction), moveStarts[index])))
  return correction
}

async function verifyReconnect(user, peers, position) {
  const previous = user.socket
  const beforeReconnect = user.sockets.length
  await user.page.evaluate(() => window.__harborVerification.socket.close())
  await waitFor(() => previous.closed, '기존 소켓이 닫히지 않았습니다.')
  await waitForGameSocket(user, beforeReconnect)
  const resumed = snapshot(user.socket).self
  assert(samePosition(resumed, position) && !resumed.moving, '5초 유예 안에서 마지막 위치를 복원해야 합니다.')
  assert.equal(resumed.avatarId, user.appearance.avatarId, '재접속 시 기본 아바타를 복원해야 합니다.')
  assert.deepEqual(resumed.equipment, user.appearance.equipment)

  const leaveStarts = peers.map((peer) => peer.socket.received.length)
  await user.page.close()
  await Promise.all(peers.map((peer, index) => received(peer.socket, 'PLAYER_LEFT',
    ({ playerId }) => playerId === user.session.playerId, leaveStarts[index])))
  // 유예가 끝날 때까지 창을 닫아 자동 재접속을 막은 후 같은 HTTP 세션으로 다시 접속한다.
  const joinStarts = peers.map((peer) => peer.socket.received.length)
  await openHarborPage(user)
  assert(!samePosition(snapshot(user.socket).self, resumed), '유예가 끝나면 부두에서 새로 입장해야 합니다.')
  await Promise.all(peers.map((peer, index) => received(peer.socket, 'PLAYER_JOINED',
    ({ player }) => player.playerId === user.session.playerId, joinStarts[index])))
}

async function logout(user) {
  await user.page.getByRole('button', { name: '로그아웃', exact: true }).click()
  await user.page.getByRole('button', { name: '디스코드로 로그인', exact: true }).waitFor()
  await waitFor(() => user.socket.closed, '로그아웃 후 게임 소켓이 종료되지 않았습니다.')
  assert.equal((await user.context.request.get('/api/session')).status(), 401)
}
