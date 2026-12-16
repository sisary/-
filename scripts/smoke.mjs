import assert from 'node:assert/strict'

const base = process.env.CAMPUS_TEST_URL || 'http://127.0.0.1:8080'
const password = 'CampusDemo123!'

async function call(path, session, method = 'GET', body, expected = 200) {
  const headers = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (session) {
    headers.Cookie = session.cookie
    headers['X-CSRF-Token'] = session.csrf
  }
  const response = await fetch(base + path, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await response.text()
  assert.equal(response.status, expected, method + ' ' + path + ' ' + text)
  return { response, data: text ? JSON.parse(text) : null }
}

async function login(username) {
  const { response, data } = await call('/api/auth/login', null, 'POST', { username, password })
  return { cookie: response.headers.get('set-cookie').split(';')[0], csrf: data.csrf }
}

function beijingTime(hoursFromNow) {
  return new Date(Date.now() + (8 + hoursFromNow) * 3600000).toISOString().slice(0, 16)
}

assert.equal((await fetch(base)).status, 200)
await call('/api/activities', null, 'GET', undefined, 401)

const [organizer, first, second, third] = await Promise.all(
  ['organizer', 'student1', 'student2', 'student3'].map(login),
)
await call('/api/manage/activities', first, 'GET', undefined, 403)

const title = '自动验收 ' + Date.now()
await call('/api/manage/activities', organizer, 'POST', {
  title, location: '第一教学楼', description: '报名与候补流程验证', capacity: 2,
  deadline: beijingTime(24), startsAt: beijingTime(48), published: true,
})
const { data: list } = await call('/api/activities', first)
const activity = list.find(entry => entry.activity.title === title).activity
const booking = '/api/activities/' + activity.id + '/registrations'

const rejected = await fetch(base + booking, { method: 'POST', headers: { Cookie: first.cookie } })
assert.equal(rejected.status, 403)

assert.equal((await call(booking, first, 'POST')).data.status, 'CONFIRMED')
await call(booking, first, 'POST', undefined, 409)

const contenders = [second, third]
const results = await Promise.all(contenders.map(student => call(booking, student, 'POST')))
assert.deepEqual(results.map(result => result.data.status).sort(), ['CONFIRMED', 'WAITLISTED'])
const waiting = contenders[results.findIndex(result => result.data.status === 'WAITLISTED')]
assert.equal(results.find(result => result.data.status === 'WAITLISTED').data.queuePosition, 1)
const { data: overview } = await call('/api/manage/overview', organizer)
const progress = overview.find(item => item.activity.id === activity.id)
assert.equal(progress.confirmed, 2)
assert.equal(progress.waiting, 1)
await call(booking, first, 'DELETE')
const { data: mine } = await call('/api/me/registrations', waiting)
assert.equal(mine.find(entry => entry.activity.id === activity.id).status, 'CONFIRMED')
assert.equal(mine.find(entry => entry.activity.id === activity.id).queuePosition, null)

const roster = '/api/manage/activities/' + activity.id + '/roster'
const { data: entries } = await call(roster, organizer)
const attendee = entries.find(entry => entry.status === 'CONFIRMED')
await call(roster + '/' + attendee.id + '/sign', organizer, 'PUT')
assert.equal((await call(roster, organizer)).data.filter(entry => entry.signedAt).length, 1)
const { data: finalOverview } = await call('/api/manage/overview', organizer)
assert.equal(finalOverview.find(item => item.activity.id === activity.id).signed, 1)

await call('/api/manage/activities', organizer, 'POST', {
  title: title + ' 截止场', location: '第一教学楼', description: '截止规则验证', capacity: 2,
  deadline: beijingTime(-1), startsAt: beijingTime(48), published: true,
})
const { data: updatedList } = await call('/api/activities', first)
const closed = updatedList.find(entry => entry.activity.title === title + ' 截止场').activity
await call('/api/activities/' + closed.id + '/registrations', first, 'POST', undefined, 409)
console.log('通过：首页、登录、越权、CSRF、重复报名、并发抢位、候补递补、签到、截止限制')

