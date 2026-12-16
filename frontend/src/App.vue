<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import Icon from './Icon.vue'
import EventCard from './EventCard.vue'
import OrganizerTools from './OrganizerTools.vue'
import StudentInbox from './StudentInbox.vue'
import campusImage from './assets/campus.jpg'
import { activityCover, activityDate, download, saveToCalendar } from './activity-display'

const session = ref(null)
const loading = ref(true)
const busy = ref(false)
const demoAccounts = ref(false)
const notice = ref('')
const error = ref('')
const credentials = ref({ username: '', password: '' })
const showPassword = ref(false)
const registering = ref(false)
const studentName = ref('')
const passwordAgain = ref('')
const tab = ref('browse')
const items = ref([])
const selected = ref(null)
const roster = ref([])
const form = ref(null)
const query = ref('')
const filter = ref('all')
const order = ref('soon')
const rosterQuery = ref('')
const rosterFilter = ref('all')
const cancelPending = ref(false)
const tool = ref(null)
const inbox = ref({ messages: [], unread: 0, nextBefore: null })
let inboxRequest = 0

const labels = { CONFIRMED: '已报名', WAITLISTED: '候补中', CANCELLED: '已取消', REMOVED: '已移除', SIGNED: '已签到' }
const isOrganizer = computed(() => session.value?.account.role === 'ORGANIZER')
const publishedEvents = computed(() => items.value.filter(item => item.activity.published))
const featured = computed(() => items.value.find(item => item.open && item.remaining > 0))
const signedRate = computed(() => totals.value.confirmed ? Math.round(100 * totals.value.signed / totals.value.confirmed) : 0)

const filters = computed(() => {
  if (isOrganizer.value) return [['all', '全部'], ['published', '已发布'], ['draft', '草稿']]
  if (tab.value === 'mine') return [['all', '全部'], ['CONFIRMED', '已报名'], ['WAITLISTED', '候补中'], ['CANCELLED', '已取消'], ['REMOVED', '已移除']]
  return [['all', '全部活动'], ['available', '可报名'], ['waitlist', '可候补'], ['closed', '已截止']]
})

const visibleItems = computed(() => {
  const term = query.value.trim().toLowerCase()
  return items.value.filter(item => {
    const activity = item.activity
    if (![activity.title, activity.location, activityCover(activity.title).category].some(value => value.toLowerCase().includes(term))) return false
    if (filter.value === 'all') return true
    if (isOrganizer.value) return activity.published === (filter.value === 'published')
    if (tab.value === 'mine') return (item.removed ? 'REMOVED' : item.status) === filter.value
    if (filter.value === 'closed') return !item.open
    return item.open && (filter.value === 'available' ? item.remaining > 0 : item.remaining === 0)
  }).sort((a, b) => {
    const comparison = a.activity.startsAt.localeCompare(b.activity.startsAt)
    return order.value === 'soon' ? comparison : -comparison
  })
})

const totals = computed(() => items.value.reduce((total, item) => ({
  published: total.published + Number(item.activity.published),
  confirmed: total.confirmed + (item.confirmed ?? 0),
  waiting: total.waiting + (item.waiting ?? 0),
  signed: total.signed + (item.signed ?? 0),
}), { published: 0, confirmed: 0, waiting: 0, signed: 0 }))

const confirmed = computed(() => roster.value.filter(entry => entry.status === 'CONFIRMED').length)
const signed = computed(() => roster.value.filter(entry => entry.signedAt).length)
const waitlisted = computed(() => roster.value.filter(entry => entry.status === 'WAITLISTED').length)
const visibleRoster = computed(() => roster.value.filter(entry =>
  [entry.name, entry.username ?? ''].some(name => name.toLowerCase().includes(rosterQuery.value.trim().toLowerCase())) &&
  (rosterFilter.value === 'all' || (rosterFilter.value === 'SIGNED' ? entry.signedAt :
    (entry.removed ? 'REMOVED' : entry.status) === rosterFilter.value)),
))

const formatDate = value => value?.slice(0, 16).replace('T', ' ').replaceAll('-', '/')
const dateParts = activityDate
const backToTop = () => window.scrollTo(0, 0)

function studentStatus(item) {
  if (item.removed) return ['已移除', 'muted']
  if (item.signedAt) return ['已签到', 'success']
  if (item.status) return [labels[item.status], item.status === 'CONFIRMED' ? 'success' : item.status === 'WAITLISTED' ? 'amber' : 'muted']
  if (!item.open) return ['已截止', 'muted']
  return item.remaining > 0 ? ['可报名', 'success'] : ['可候补', 'amber']
}

async function api(path, method = 'GET', body) {
  const headers = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (session.value && method !== 'GET') headers['X-CSRF-Token'] = session.value.csrf
  const response = await fetch('/api' + path, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body),
  })
  const contentType = response.headers.get('content-type') || ''
  const data = contentType.includes('application/json') ? await response.json() : undefined
  if (!response.ok) {
    if (response.status === 401) session.value = null
    throw new Error(data?.message || (response.status === 401 ? '账号或密码错误，或登录已失效。' : '请求失败，请重试。'))
  }
  return data
}

async function run(action) {
  if (busy.value) return
  busy.value = true
  notice.value = ''
  error.value = ''
  try {
    await action()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function refresh() {
  if (tab.value === 'notifications') return loadInbox()
  const path = isOrganizer.value ? '/manage/overview' :
    tab.value === 'mine' ? '/me/registrations' : '/activities'
  items.value = await api(path)
}

async function loadInbox(before) {
  const current = session.value
  const request = ++inboxRequest
  const data = await api('/me/notifications' + (before ? '?before=' + before : ''))
  if (session.value !== current || request !== inboxRequest) return
  inbox.value = before ? { ...data, messages: [...inbox.value.messages, ...data.messages] } : data
}

watch(session, (account, previous, cleanup) => {
  inboxRequest++
  inbox.value = { messages: [], unread: 0, nextBefore: null }
  if (account?.account.role !== 'STUDENT') return
  const refreshInbox = () => { if (!busy.value) loadInbox().catch(() => {}) }
  const stream = new EventSource('/api/me/notifications/stream')
  stream.addEventListener('changed', refreshInbox)
  const check = setInterval(refreshInbox, 25_000)
  loadInbox().catch(() => {})
  cleanup(() => {
    stream.close()
    clearInterval(check)
  })
})

function readNotifications(id) {
  return run(async () => {
    await api(id ? '/me/notifications/' + id + '/read' : '/me/notifications/read', 'PUT')
    await loadInbox()
  })
}

function resetDetail() {
  selected.value = null
  form.value = null
  cancelPending.value = false
  roster.value = []
  rosterQuery.value = ''
  rosterFilter.value = 'all'
}

function navigate(next) {
  return run(async () => {
    resetDetail()
    tab.value = next
    query.value = ''
    filter.value = 'all'
    order.value = 'soon'
    await refresh()
    backToTop()
  })
}

function login(create = false) {
  return run(async () => {
    if (create && credentials.value.password !== passwordAgain.value) throw new Error('两次输入的密码不同。')
    const body = create ? { ...credentials.value, name: studentName.value } : credentials.value
    session.value = await api(create ? '/auth/register' : '/auth/login', 'POST', body)
    credentials.value.password = ''
    passwordAgain.value = ''
    studentName.value = ''
    registering.value = false
    showPassword.value = false
    tab.value = 'browse'
    query.value = ''
    filter.value = 'all'
    order.value = 'soon'
    resetDetail()
    await refresh()
    backToTop()
  })
}

function toggleRegistration() {
  registering.value = !registering.value
  credentials.value.password = ''
  passwordAgain.value = ''
  showPassword.value = false
  error.value = ''
}

function demoLogin(username) {
  credentials.value = { username, password: 'CampusDemo123!' }
  return login()
}

function logout() {
  return run(async () => {
    await api('/auth/logout', 'POST')
    session.value = null
    items.value = []
    tool.value = null
    resetDetail()
  })
}

function openActivity(id) {
  return run(async () => {
    const fromList = !selected.value
    selected.value = await api('/activities/' + id)
    cancelPending.value = false
    if (fromList) backToTop()
  })
}

function changeRegistration(cancel) {
  return run(async () => {
    const id = selected.value.activity.id
    selected.value = await api('/activities/' + id + '/registrations', cancel ? 'DELETE' : 'POST')
    cancelPending.value = false
    notice.value = cancel ? '报名已取消。' : selected.value.status === 'WAITLISTED' ? '已加入候补。' : '报名成功。'
    await refresh()
  })
}

function editActivity(activity) {
  resetDetail()
  notice.value = ''
  error.value = ''
  form.value = activity ? {
    ...activity, deadline: activity.deadline.slice(0, 16), startsAt: activity.startsAt.slice(0, 16),
  } : { title: '', location: '', description: '', capacity: 20, deadline: '', startsAt: '', published: false }
  backToTop()
}

function saveActivity(event) {
  const publish = event.submitter ? event.submitter.value === 'publish' : form.value.published
  return run(async () => {
    const draft = form.value
    const path = '/manage/activities' + (draft.id ? '/' + draft.id : '')
    await api(path, draft.id ? 'PUT' : 'POST', { ...draft, published: publish })
    form.value = null
    filter.value = 'all'
    notice.value = publish ? '活动已发布。' : '草稿已保存。'
    await refresh()
  })
}

function openRoster(activity) {
  return run(async () => {
    roster.value = await api('/manage/activities/' + activity.id + '/roster')
    selected.value = activity
    form.value = null
    backToTop()
  })
}

function sign(entry) {
  return run(async () => {
    const path = '/manage/activities/' + selected.value.id + '/roster'
    await api(path + '/' + entry.id + '/sign', 'PUT')
    roster.value = await api(path)
    notice.value = '已为' + entry.name + '登记签到。'
    await refresh()
  })
}

function registrationRemoved() {
  tool.value = null
  return run(async () => {
    roster.value = await api('/manage/activities/' + selected.value.id + '/roster')
    await refresh()
    notice.value = '已移除报名，理由已发送给该同学。'
  })
}

function exportRoster() {
  const quote = value => {
    let text = String(value ?? '')
    if (/^[\s=+@-]/.test(text)) text = "'" + text
    return '"' + text.replaceAll('"', '""') + '"'
  }
  const lines = [['姓名', '报名状态', '签到时间（北京时间）'], ...roster.value.map(entry =>
    [entry.name, labels[entry.removed ? 'REMOVED' : entry.status], formatDate(entry.signedAt)],
  )]
  const content = lines.map(line => line.map(quote).join(',')).join('\r\n')
  download('\uFEFF' + content, 'text/csv;charset=utf-8', selected.value.title + '-报名名单.csv')
}

onMounted(async () => {
  try {
    demoAccounts.value = Boolean((await api('/auth/options'))?.demoAccounts)
    session.value = await api('/auth/session')
    await refresh()
  } catch (failure) {
    if (session.value) error.value = failure.message
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <a class="skip-link" href="#main">跳到主要内容</a>
  <header class="topbar">
    <div class="shell header-inner">
      <a class="brand" href="/" aria-label="校园活动首页">
        <span class="brand-icon"><Icon name="campus" :size="23" /></span>
        <span>校园活动</span>
      </a>
      <nav v-if="session" class="top-nav" aria-label="主要导航">
        <button v-if="isOrganizer" :aria-pressed="!selected && !form" :disabled="busy" @click="navigate('browse')">
          <Icon name="list" :size="17" />活动工作台
        </button>
        <template v-else>
          <button :aria-pressed="tab === 'browse'" :disabled="busy" @click="navigate('browse')">
            <Icon name="compass" :size="17" />活动广场
          </button>
          <button :aria-pressed="tab === 'mine'" :disabled="busy" @click="navigate('mine')">
            <Icon name="ticket" :size="17" />我的报名
          </button>
          <button :aria-pressed="tab === 'notifications'" :disabled="busy" @click="navigate('notifications')">
            <Icon name="bell" :size="17" />通知
            <span v-if="inbox.unread" class="unread-count" :aria-label="inbox.unread + ' 条未读'">{{ inbox.unread > 99 ? '99+' : inbox.unread }}</span>
          </button>
        </template>
      </nav>
      <div v-if="session" class="account">
        <span class="avatar" aria-hidden="true">{{ session.account.name[0] }}</span>
        <span class="account-name">{{ session.account.name }}</span>
        <button class="button ghost compact sign-out" :disabled="busy" @click="logout">
          <Icon name="logout" :size="18" />退出
        </button>
      </div>
      <span v-else class="entry-tag"><Icon name="lock" :size="14" />账号登录</span>
    </div>
  </header>

  <main id="main" class="shell" :class="{ 'guest-main': !session }">
    <p v-if="loading" class="panel empty" role="status">正在加载…</p>
    <template v-else>
      <p v-if="error" class="message error" role="alert">{{ error }}</p>
      <p v-if="notice" class="message success" role="status"><Icon name="check" :size="18" />{{ notice }}</p>

      <section v-if="!session" class="login-layout">
        <div class="login-story">
          <img :src="campusImage" alt="" fetchpriority="high">
          <div class="login-story-content">
            <h1>在校园里，<br>遇见下一场<span>好活动。</span></h1>
            <p>报名讲座和社团活动，随时掌握候补与签到进度。</p>
          </div>
        </div>
        <div class="login-panel">
          <form class="form login-form" @submit.prevent="login(registering)">
            <div class="login-heading">
              <h2>{{ registering ? '注册学生账号' : '登录校园活动' }}</h2>
              <p class="muted">{{ registering ? '注册后即可浏览和报名校园活动。' : '使用你的学生或活动负责人账号。' }}</p>
            </div>
            <label v-if="registering">姓名<input v-model.trim="studentName" required maxlength="60" autocomplete="name"></label>
            <label>
              账号
              <span class="input-shell">
                <Icon name="user" :size="18" />
                <input v-model.trim="credentials.username" required maxlength="32" autocomplete="username" autocapitalize="none"
                       :pattern="registering ? '[a-z0-9_]{3,32}' : undefined"
                       :placeholder="registering ? '小写字母、数字或下划线，3–32 位' : '请输入账号'">
              </span>
            </label>
            <label>
              密码
              <span class="input-shell">
                <Icon name="lock" :size="18" />
                <input v-model="credentials.password" required :type="showPassword ? 'text' : 'password'"
                       :autocomplete="registering ? 'new-password' : 'current-password'"
                       :minlength="registering ? 8 : undefined" :placeholder="registering ? '至少 8 个字符' : '请输入密码'">
                <button type="button" class="eye-button" :aria-label="showPassword ? '隐藏密码' : '显示密码'" @click="showPassword = !showPassword">
                  <Icon :name="showPassword ? 'eyeOff' : 'eye'" :size="18" />
                </button>
              </span>
            </label>
            <label v-if="registering">确认密码<input v-model="passwordAgain" type="password" required autocomplete="new-password"></label>
            <button class="button primary login-submit" :disabled="busy">
              {{ registering ? '注册并登录' : busy ? '登录中…' : '登录' }}<Icon name="arrow" :size="18" />
            </button>
          </form>
          <button type="button" class="button ghost compact auth-toggle" :disabled="busy" @click="toggleRegistration">
            {{ registering ? '返回登录' : '注册学生账号' }}
          </button>
          <div v-if="demoAccounts && !registering" class="demo">
            <p>快速体验</p>
            <div class="demo-buttons">
              <button class="button secondary compact demo-organizer" :disabled="busy" @click="demoLogin('organizer')">
                <Icon name="list" :size="15" />负责人
              </button>
              <button v-for="n in 3" :key="n" class="button secondary compact" :disabled="busy" @click="demoLogin('student' + n)">学生 {{ n }}</button>
            </div>
          </div>
        </div>
      </section>

      <template v-else-if="!isOrganizer">
        <StudentInbox v-if="tab === 'notifications'" :inbox="inbox" :busy="busy" @read="readNotifications"
                      @read-all="readNotifications()" @more="run(() => loadInbox(inbox.nextBefore))" />
        <section v-else-if="selected" class="detail-layout">
          <div class="subnav">
            <button class="button ghost" :disabled="busy" @click="cancelPending = false; selected = null">
              <Icon name="back" :size="17" />返回{{ tab === 'mine' ? '我的报名' : '活动广场' }}
            </button>
            <button class="button secondary compact" :disabled="busy" @click="openActivity(selected.activity.id)">
              <Icon name="refresh" :size="16" />刷新状态
            </button>
          </div>
          <div class="detail-cover">
            <img :src="activityCover(selected.activity.title).image || campusImage" alt="">
            <div>
              <span class="badge" :class="studentStatus(selected)[1]">{{ studentStatus(selected)[0] }}</span>
              <h1>{{ selected.activity.title }}</h1>
              <p><Icon name="calendar" :size="17" />{{ formatDate(selected.activity.startsAt) }}</p>
            </div>
          </div>
          <article class="panel detail-main">
            <h2>活动介绍</h2>
            <p class="description">{{ selected.activity.description }}</p>
            <dl class="details">
              <div><dt><Icon name="pin" :size="19" />地点</dt><dd>{{ selected.activity.location }}</dd></div>
              <div><dt><Icon name="calendar" :size="19" />开始时间</dt><dd>{{ formatDate(selected.activity.startsAt) }}</dd></div>
              <div><dt><Icon name="clock" :size="19" />报名截止</dt><dd>{{ formatDate(selected.activity.deadline) }}</dd></div>
            </dl>
          </article>
          <aside class="panel booking">
            <div class="booking-title"><span class="stat-icon"><Icon name="ticket" /></span><h2>报名信息</h2></div>
            <div class="seats"><span>剩余名额</span><div><strong>{{ selected.remaining }}</strong> <span>/ {{ selected.activity.capacity }}</span></div></div>
            <progress :value="selected.activity.capacity - selected.remaining" :max="selected.activity.capacity" aria-label="已报名人数"></progress>
            <p v-if="selected.removed" class="booking-status wait-note">负责人已移除你的报名，原因见站内通知。</p>
            <p v-else-if="selected.signedAt" class="booking-status done"><Icon name="check" :size="18" />签到时间 {{ formatDate(selected.signedAt) }}</p>
            <p v-else-if="selected.queuePosition" class="booking-status wait-note">
              当前候补 <strong>第 {{ selected.queuePosition }} 位</strong><span>名额释放后，系统按顺序递补。</span>
            </p>
            <p v-else-if="selected.status === 'CONFIRMED'" class="booking-status">报名已确认，请按时到场。</p>
            <p v-else-if="!selected.open" class="booking-status">报名已截止。</p>
            <p v-else-if="!selected.remaining" class="booking-status">名额已满，可以加入候补队列。</p>
            <button v-if="selected.status === 'CONFIRMED'" class="button secondary" @click="saveToCalendar(selected.activity)">
              <Icon name="calendar" :size="17" />加入日历
            </button>
            <div v-if="cancelPending" class="cancel-box">
              <p>确认取消？重新报名将按新的报名顺序处理。</p>
              <div class="actions">
                <button class="button danger compact" :disabled="busy" @click="changeRegistration(true)">确认取消</button>
                <button class="button secondary compact" :disabled="busy" @click="cancelPending = false">保留报名</button>
              </div>
            </div>
            <button v-else-if="selected.open && !selected.signedAt && ['CONFIRMED', 'WAITLISTED'].includes(selected.status)"
                    class="button secondary" :disabled="busy" @click="cancelPending = true">取消报名</button>
            <button v-else-if="selected.open && !selected.removed && !selected.signedAt && !['CONFIRMED', 'WAITLISTED'].includes(selected.status)"
                    class="button primary" :disabled="busy" @click="changeRegistration(false)">
              {{ selected.remaining > 0 ? '立即报名' : '加入候补' }}<Icon name="arrow" :size="18" />
            </button>
          </aside>
        </section>

        <section v-else>
          <div v-if="tab === 'browse'" class="hero">
            <img :src="campusImage" alt="" fetchpriority="high">
            <div class="hero-content">
              <h1>探索<span>校园活动</span></h1>
              <p>查找讲座、工作坊和社团活动，随时查看报名与候补进度。</p>
              <a href="#event-list" class="button hero-button">浏览活动<Icon name="down" :size="18" /></a>
            </div>
            <button v-if="featured" class="featured" :disabled="busy" @click="openActivity(featured.activity.id)">
              <time :datetime="featured.activity.startsAt">
                <strong>{{ dateParts(featured.activity.startsAt).day }}</strong>{{ dateParts(featured.activity.startsAt).month }}
              </time>
              <span><small>最近可报名</small><strong>{{ featured.activity.title }}</strong></span>
              <Icon name="diagonal" :size="19" />
            </button>
          </div>
          <div v-else class="page-title page-banner">
            <div><h1>我的报名</h1><p>随时查看候补排位、活动时间和签到结果。</p></div>
            <button class="button secondary" :disabled="busy" @click="run(refresh)"><Icon name="refresh" :size="17" />刷新状态</button>
          </div>
          <div id="event-list" class="section-heading">
            <h2>{{ tab === 'mine' ? '报名记录' : '活动列表' }}</h2>
            <span class="count">{{ visibleItems.length }} 项</span>
          </div>
          <div class="toolbar">
            <div class="filter-group" aria-label="活动筛选">
              <button v-for="[key, label] in filters" :key="key" :aria-pressed="filter === key" @click="filter = key">{{ label }}</button>
            </div>
            <div class="toolbar-inputs">
              <label class="search"><Icon name="search" :size="18" /><input v-model="query" type="search" aria-label="搜索活动" placeholder="搜索活动、地点或类别"></label>
              <select v-model="order" aria-label="按开始时间排序">
                <option value="soon">时间从早到晚</option><option value="late">时间从晚到早</option>
              </select>
            </div>
          </div>
          <div v-if="!visibleItems.length" class="panel empty">
            <span class="stat-icon"><Icon name="calendar" :size="24" /></span>
            <h3>{{ tab === 'mine' && !items.length ? '你还没有报名记录' : '暂无符合条件的活动' }}</h3>
            <button v-if="query || filter !== 'all'" class="button secondary compact" @click="query = ''; filter = 'all'">清除筛选</button>
            <button v-else-if="tab === 'mine'" class="button primary compact" @click="navigate('browse')">去活动广场<Icon name="arrow" :size="16" /></button>
          </div>
          <div v-else class="cards">
            <EventCard v-for="item in visibleItems" :key="item.activity.id" :item="item" :status="studentStatus(item)" :busy="busy" @open="openActivity" />
          </div>
        </section>
      </template>

      <template v-else>
        <section v-if="form" class="organizer-editor">
          <div class="subnav"><button class="button ghost" :disabled="busy" @click="form = null"><Icon name="back" :size="17" />返回工作台</button></div>
          <form class="panel form editor" @submit.prevent="saveActivity">
            <div class="editor-heading">
              <span class="stat-icon"><Icon name="calendar" /></span>
              <div><h1>{{ form.id ? '编辑活动' : '创建活动' }}</h1><p class="muted">填写学生报名时可见的信息。活动时间使用北京时间。</p></div>
            </div>
            <div class="fields two">
              <label>活动名称<input v-model.trim="form.title" required maxlength="100" placeholder="例如：校园摄影工作坊"></label>
              <label>活动地点<input v-model.trim="form.location" required maxlength="150" placeholder="例如：活动中心 204 室"></label>
            </div>
            <label>活动介绍<textarea v-model.trim="form.description" required maxlength="2000" rows="5" placeholder="活动内容、参加方式及需携带的物品"></textarea></label>
            <div class="fields three">
              <label>名额<input v-model.number="form.capacity" required type="number" min="1" max="10000"></label>
              <label>报名截止<input v-model="form.deadline" required type="datetime-local"></label>
              <label>活动开始<input v-model="form.startsAt" required type="datetime-local"></label>
            </div>
            <div class="actions editor-actions">
              <button class="button secondary" :disabled="busy" value="draft">{{ form.published ? '转为草稿' : '保存草稿' }}</button>
              <button class="button primary" :disabled="busy" value="publish">{{ form.published ? '保存更新' : '发布活动' }}<Icon name="arrow" :size="17" /></button>
            </div>
          </form>
        </section>

        <section v-else-if="selected">
          <div class="subnav"><button class="button ghost" :disabled="busy" @click="resetDetail"><Icon name="back" :size="17" />返回工作台</button></div>
          <div class="page-title page-banner">
            <div><h1>{{ selected.title }}</h1><p><Icon name="pin" :size="16" />{{ selected.location }}<span>·</span>{{ formatDate(selected.startsAt) }}</p></div>
            <div class="actions">
              <button v-if="selected.published" class="button secondary" :disabled="busy" @click="tool = {kind: 'lottery', activity: selected}"><Icon name="gift" :size="18" />抽奖</button>
              <button v-if="selected.published" class="button secondary" :disabled="busy" @click="tool = {kind: 'announcement', activity: selected}"><Icon name="bell" :size="18" />发通知</button>
              <button class="button secondary" :disabled="!roster.length || busy" @click="exportRoster"><Icon name="download" :size="18" />导出全部名单</button>
            </div>
          </div>
          <div class="stats three">
            <div class="stat"><span class="stat-icon"><Icon name="users" /></span><div>已报名<strong>{{ confirmed }}</strong></div></div>
            <div class="stat"><span class="stat-icon amber-icon"><Icon name="clock" /></span><div>候补中<strong>{{ waitlisted }}</strong></div></div>
            <div class="stat"><span class="stat-icon mint-icon"><Icon name="check" /></span><div>已签到<strong>{{ signed }}</strong></div></div>
          </div>
          <div class="panel table-panel">
            <div class="table-tools"><h2>报名名单 <span class="count">{{ visibleRoster.length }} 人</span></h2>
              <div class="toolbar-inputs">
                <label class="search"><Icon name="search" :size="18" /><input v-model="rosterQuery" type="search" aria-label="搜索学生姓名" placeholder="搜索姓名"></label>
                <select v-model="rosterFilter" aria-label="按报名状态筛选"><option value="all">全部状态</option><option v-for="(label, key) in labels" :key="key" :value="key">{{ label }}</option></select>
              </div>
            </div>
            <p v-if="!visibleRoster.length" class="table-empty">暂无符合条件的报名记录。</p>
            <div v-else class="table-scroll">
              <table>
                <thead><tr><th scope="col">姓名</th><th scope="col">报名状态</th><th scope="col">签到时间</th><th scope="col">操作</th></tr></thead>
                <tbody><tr v-for="entry in visibleRoster" :key="entry.id">
                  <th scope="row"><span class="roster-student"><span class="avatar" aria-hidden="true">{{ entry.name[0] }}</span>
                    <span>{{ entry.name }}<small class="roster-username">{{ entry.username }}</small></span></span></th>
                  <td><span class="badge" :class="entry.status === 'CONFIRMED' ? 'success' : entry.status === 'WAITLISTED' ? 'amber' : 'muted'">{{ labels[entry.removed ? 'REMOVED' : entry.status] }}</span></td>
                  <td>{{ formatDate(entry.signedAt) || '—' }}</td>
                  <td><div class="actions"><span v-if="entry.signedAt" class="done"><Icon name="check" :size="17" />已签到</span>
                    <button v-else-if="entry.status === 'CONFIRMED'" class="button secondary compact" :disabled="busy" @click="sign(entry)">登记签到</button>
                    <button v-if="entry.status !== 'CANCELLED'" class="button ghost compact remove-link" :disabled="busy"
                            @click="tool = {kind: 'remove', activity: selected, entry}">移除报名</button>
                    <span v-else>—</span></div></td>
                </tr></tbody>
              </table>
            </div>
          </div>
        </section>

        <section v-else>
          <div class="page-title organizer-banner">
            <div><h1>活动工作台</h1><p>发布活动、管理报名和发送通知。</p></div>
            <div class="actions organizer-actions">
              <button class="button organizer-utility" :disabled="busy || !publishedEvents.length" @click="tool = {kind: 'lottery'}"><Icon name="gift" :size="19" />活动抽奖</button>
              <button class="button organizer-utility" :disabled="busy || !publishedEvents.length" @click="tool = {kind: 'announcement'}"><Icon name="bell" :size="19" />发活动通知</button>
              <button class="button hero-button" :disabled="busy" @click="editActivity()"><Icon name="plus" :size="20" />创建活动</button>
            </div>
          </div>
          <div class="stats four">
            <div class="stat"><span class="stat-icon"><Icon name="calendar" /></span><div>已发布活动<strong>{{ totals.published }}</strong></div></div>
            <div class="stat"><span class="stat-icon violet-icon"><Icon name="users" /></span><div>报名人次<strong>{{ totals.confirmed }}</strong></div></div>
            <div class="stat"><span class="stat-icon amber-icon"><Icon name="clock" /></span><div>候补人次<strong>{{ totals.waiting }}</strong></div></div>
            <div class="stat"><span class="stat-icon mint-icon"><Icon name="check" /></span><div>签到人次<strong>{{ totals.signed }}</strong></div>
              <span v-if="totals.confirmed" class="rate" :title="'签到率 ' + signedRate + '%'">{{ signedRate }}%</span>
            </div>
          </div>
          <div class="section-heading"><h2>我创建的活动</h2><span class="count">{{ visibleItems.length }} 项</span></div>
          <div class="toolbar">
            <div class="filter-group" aria-label="发布状态">
              <button v-for="[key, label] in filters" :key="key" :aria-pressed="filter === key" @click="filter = key">{{ label }}</button>
            </div>
            <label class="search"><Icon name="search" :size="18" /><input v-model="query" type="search" aria-label="搜索活动" placeholder="搜索活动或地点"></label>
          </div>
          <div v-if="!visibleItems.length" class="panel empty">
            <span class="stat-icon"><Icon name="list" :size="24" /></span><h3>{{ items.length ? '暂无符合条件的活动' : '你还没有创建活动' }}</h3>
          </div>
          <div v-else class="panel manage-list">
            <div class="manage-grid manage-head" aria-hidden="true">
              <span>活动</span><span>报名进度</span><span>状态</span><span>操作</span>
            </div>
            <article v-for="item in visibleItems" :key="item.activity.id" class="manage-grid manage-row">
              <div class="manage-event">
                <img v-if="activityCover(item.activity.title).image" :src="activityCover(item.activity.title).image" alt="" width="96" height="72" loading="lazy">
                <div v-else class="date-tile"><strong>{{ dateParts(item.activity.startsAt).day }}</strong><span>{{ dateParts(item.activity.startsAt).month }}</span></div>
                <div class="manage-name"><h3>{{ item.activity.title }}</h3><p>{{ item.activity.location }} · {{ formatDate(item.activity.startsAt) }}</p></div>
              </div>
              <div class="manage-progress">
                <span><strong>{{ item.confirmed }} / {{ item.activity.capacity }}</strong><span>候补 {{ item.waiting }}</span></span>
                <progress :value="item.confirmed" :max="item.activity.capacity" aria-label="已报名人数"></progress>
              </div>
              <span class="badge" :class="item.activity.published ? 'success' : 'muted'">{{ item.activity.published ? '已发布' : '草稿' }}</span>
              <div class="actions">
                <button class="button ghost compact" :disabled="busy" @click="editActivity(item.activity)">编辑</button>
                <button class="button secondary compact" :disabled="busy" @click="openRoster(item.activity)">报名名单<Icon name="diagonal" :size="15" /></button>
              </div>
            </article>
          </div>
        </section>
      </template>
    </template>
  </main>
  <OrganizerTools v-if="tool && isOrganizer" :model="tool" :activities="publishedEvents" :request="api"
                  @close="tool = null" @removed="registrationRemoved" />

  <footer class="site-footer">
    <div class="shell">
      <span><Icon name="campus" :size="17" />校园活动</span>
      <span><Icon name="clock" :size="15" />活动时间均为北京时间</span>
    </div>
  </footer>
</template>
