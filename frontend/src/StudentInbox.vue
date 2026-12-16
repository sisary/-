<script setup>
import Icon from './Icon.vue'

defineProps({
  inbox: { type: Object, required: true },
  busy: Boolean,
})
defineEmits(['read', 'read-all', 'more'])
const kinds = {
  ANNOUNCEMENT: '活动通知',
  REMOVAL: '报名移除',
  PROMOTION: '候补递补',
  LOTTERY: '抽奖中奖',
}
</script>

<template>
  <section>
    <div class="page-title page-banner">
      <div><h1>我的通知</h1><p>{{ inbox.unread ? inbox.unread + ' 条未读通知' : '暂无未读通知' }}</p></div>
      <button class="button secondary" :disabled="busy || !inbox.unread" @click="$emit('read-all')">
        <Icon name="check" :size="17" />全部标为已读
      </button>
    </div>
    <div v-if="!inbox.messages.length" class="panel empty">
      <span class="stat-icon"><Icon name="bell" :size="23" /></span><h3>暂无通知</h3>
    </div>
    <div v-else class="message-list">
      <article v-for="item in inbox.messages" :key="item.id" class="panel inbox-item" :class="{ unread: !item.readAt }">
        <span class="stat-icon" :class="{ 'amber-icon': item.kind === 'REMOVAL' }">
          <Icon :name="item.kind === 'LOTTERY' ? 'gift' : 'bell'" />
        </span>
        <div class="inbox-content">
          <div class="inbox-meta"><span>{{ kinds[item.kind] }}</span><span>{{ item.activityTitle }}</span>
            <time :datetime="item.createdAt">{{ item.createdAt.replace('T', ' ').slice(0, 16) }}</time>
          </div>
          <h2>{{ item.title }}</h2><p>{{ item.message }}</p>
        </div>
        <button v-if="!item.readAt" class="button ghost compact inbox-read" :disabled="busy" @click="$emit('read', item.id)">标为已读</button>
      </article>
      <button v-if="inbox.nextBefore" class="button secondary" :disabled="busy" @click="$emit('more')">加载更早的通知</button>
    </div>
  </section>
</template>
