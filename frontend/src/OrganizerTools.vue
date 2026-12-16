<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import Icon from './Icon.vue'

const props = defineProps({
  model: { type: Object, required: true },
  activities: { type: Array, required: true },
  request: { type: Function, required: true },
})
const emit = defineEmits(['close', 'removed'])
const dialog = ref(null)
const activityId = ref(props.model.activity?.id ?? '')
const title = ref('')
const message = ref('')
const includeWaitlisted = ref(false)
const count = ref(1)
const lottery = ref(null)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const heading = { lottery: '活动抽奖', announcement: '发送活动通知', remove: '移除报名' }[props.model.kind]
const activity = computed(() => props.activities.find(item => item.activity.id === activityId.value))
const recipients = computed(() => {
  const item = activity.value
  return item ? item.confirmed + (includeWaitlisted.value ? item.waiting : 0) : 0
})
const rounds = computed(() => {
  const grouped = new Map()
  for (const winner of lottery.value?.winners ?? []) {
    if (!grouped.has(winner.drawId)) grouped.set(winner.drawId, [])
    grouped.get(winner.drawId).push(winner)
  }
  return [...grouped.entries()]
})
const path = computed(() => '/manage/activities/' + activityId.value)

onMounted(() => dialog.value.showModal())

watch(activityId, async (id, previous, cleanup) => {
  if (props.model.kind !== 'lottery' || !id) return
  let current = true
  cleanup(() => { current = false })
  lottery.value = null
  count.value = 1
  error.value = ''
  notice.value = ''
  loading.value = true
  try {
    const result = await props.request('/manage/activities/' + id + '/lottery')
    if (current) lottery.value = result
  } catch (failure) {
    if (current) error.value = failure.message
  } finally {
    if (current) loading.value = false
  }
}, { immediate: true })

function close() {
  if (!busy.value) emit('close')
}

async function submit() {
  if (busy.value || loading.value || !activityId.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    if (props.model.kind === 'remove') {
      await props.request(path.value + '/roster/' + props.model.entry.id + '/remove', 'POST', { reason: message.value })
      emit('removed')
      return
    }
    if (props.model.kind === 'announcement') {
      const { sent } = await props.request(path.value + '/announcements', 'POST', {
        title: title.value, message: message.value, includeWaitlisted: includeWaitlisted.value,
      })
      notice.value = '通知已发送给 ' + sent + ' 位同学。'
      title.value = ''
      message.value = ''
      return
    }
    lottery.value = await props.request(path.value + '/lottery', 'POST', { count: count.value })
    notice.value = '已随机抽出 ' + count.value + ' 位同学，并发送中奖通知。'
    count.value = 1
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <dialog ref="dialog" class="tool-dialog" aria-labelledby="activity-tool-heading" @cancel.prevent="close">
    <div class="tool-heading">
      <div class="tool-title">
        <span class="stat-icon" :class="{ 'amber-icon': model.kind === 'remove' }">
          <Icon :name="model.kind === 'lottery' ? 'gift' : model.kind === 'announcement' ? 'bell' : 'user'" />
        </span>
        <h2 id="activity-tool-heading">{{ heading }}</h2>
      </div>
      <button type="button" class="button secondary square" aria-label="关闭" :disabled="busy" @click="close">
        <Icon name="close" :size="19" />
      </button>
    </div>
    <form class="form tool-form" @submit.prevent="submit">
      <label v-if="model.kind !== 'remove'">选择活动
        <select v-model="activityId" required :disabled="busy">
          <option value="" disabled>请选择已发布的活动</option>
          <option v-for="item in activities" :key="item.activity.id" :value="item.activity.id">{{ item.activity.title }}</option>
        </select>
      </label>
      <template v-if="model.kind === 'remove'">
        <p class="tool-info"><strong>{{ model.entry.name }}（{{ model.entry.username }}）</strong>将从该活动的有效名单中移除，并收到你填写的理由。</p>
        <label>移除理由<textarea v-model.trim="message" required maxlength="500" rows="4" /></label>
        <p class="muted">移除后，该同学无法重新报名这场活动。报名截止前释放的名额将按顺序递补。</p>
      </template>
      <template v-else-if="model.kind === 'announcement'">
        <label>通知对象
          <select v-model="includeWaitlisted">
            <option :value="false">已报名学生</option>
            <option :value="true">已报名及候补学生</option>
          </select>
        </label>
        <p v-if="activity" class="tool-info">当前名单约有 <strong>{{ recipients }}</strong> 位收件人，发送时按最新状态计算。</p>
        <label>通知标题<input v-model.trim="title" required maxlength="100" /></label>
        <label>通知内容<textarea v-model.trim="message" required maxlength="500" rows="4" /></label>
      </template>
      <template v-else>
        <p v-if="loading" class="muted" role="status">正在读取报名名单…</p>
        <template v-if="lottery">
          <div class="draw-info"><Icon name="users" /><div><strong>{{ lottery.eligible }}</strong> 位可抽取的同学<p class="muted">从已报名且尚未在本活动中奖的同学中随机抽取。</p></div></div>
          <label v-if="lottery.eligible">抽奖人数<input v-model.number="count" type="number" min="1" :max="lottery.eligible" step="1" required /></label>
          <div v-if="rounds.length" class="draw-history">
            <h3>中奖记录</h3>
            <section v-for="[id, winners] in rounds" :key="id" class="draw-round">
              <p>{{ winners[0].drawnAt.replace('T', ' ').slice(0, 19) }}<span>{{ winners.length }} 人中奖</span></p>
              <ul><li v-for="winner in winners" :key="winner.username">
                <Icon name="check" :size="15" />{{ winner.name }} <small>{{ winner.username }}</small>
              </li></ul>
            </section>
          </div>
        </template>
      </template>

      <p v-if="error" class="message error" role="alert">{{ error }}</p>
      <p v-if="notice" class="message success" role="status">{{ notice }}</p>
      <div class="tool-actions">
        <button type="button" class="button secondary" :disabled="busy" @click="close">关闭</button>
        <button v-if="model.kind === 'lottery'" class="button primary" :disabled="busy || loading || !lottery?.eligible">
          <Icon name="gift" :size="18" />随机抽取
        </button>
        <button v-else-if="model.kind === 'announcement'" class="button primary" :disabled="busy || !activityId || !title || !message">
          <Icon name="bell" :size="18" />发送通知
        </button>
        <button v-else class="button danger" :disabled="busy || !message">确认移除并通知</button>
      </div>
    </form>
  </dialog>
</template>
