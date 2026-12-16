<script setup>
import { computed } from 'vue'
import Icon from './Icon.vue'
import { activityCover, activityDate } from './activity-display'

const props = defineProps({
  item: { type: Object, required: true },
  status: { type: Array, required: true },
  busy: Boolean,
})
defineEmits(['open'])
const activity = computed(() => props.item.activity)
const cover = computed(() => activityCover(activity.value.title))
const date = computed(() => activityDate(activity.value.startsAt))
</script>

<template>
  <article class="event-card">
    <div class="event-art" :class="cover.tone">
      <img v-if="cover.image" :src="cover.image" alt="" width="1280" height="720" loading="lazy">
      <div v-else class="event-art-mark"><Icon name="campus" :size="68" /></div>
      <time class="cover-date" :datetime="activity.startsAt"><strong>{{ date.day }}</strong>{{ date.month }}</time>
      <span class="badge cover-status" :class="status[1]">{{ status[0] }}</span>
    </div>
    <div class="event-body">
      <span class="event-category" :class="cover.tone">{{ cover.category }}</span>
      <h3>{{ activity.title }}</h3>
      <ul class="event-meta">
        <li><Icon name="clock" :size="16" />{{ date.weekday }} {{ date.time }}</li>
        <li><Icon name="pin" :size="16" />{{ activity.location }}</li>
      </ul>
      <div class="card-footer">
        <span v-if="item.queuePosition" class="queue"><Icon name="clock" :size="15" />候补第 {{ item.queuePosition }} 位</span>
        <span v-else><Icon name="users" :size="16" />{{ item.open ? '剩余 ' + item.remaining + ' 个名额' : '报名已结束' }}</span>
        <button class="button card-link" :disabled="busy" @click="$emit('open', activity.id)">
          查看详情<Icon name="diagonal" :size="16" />
        </button>
      </div>
    </div>
  </article>
</template>
