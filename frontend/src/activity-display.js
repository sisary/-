import books from './assets/books.jpg'
import lecture from './assets/lecture.jpg'
import photography from './assets/photography.jpg'

const examples = {
  '校园人像摄影工作坊': { image: photography, category: '工作坊', tone: 'olive' },
  'AI 与未来学习公开课': { image: lecture, category: '讲座', tone: 'blue' },
  '旧书交换与阅读分享': { image: books, category: '阅读分享', tone: 'rust' },
}

export function activityCover(title) {
  return Object.hasOwn(examples, title) ? examples[title] : { image: null, category: '校园活动', tone: 'olive' }
}

export function activityDate(value) {
  const [year, month, day] = value.slice(0, 10).split('-')
  const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  const weekday = weekdays[new Date(value.slice(0, 10) + 'T00:00:00Z').getUTCDay()]
  return { year, month: Number(month) + '月', day, time: value.slice(11, 16), weekday }
}

function fold(line) {
  const encoder = new TextEncoder()
  let size = 0
  let output = ''
  for (const char of line) {
    const bytes = encoder.encode(char).length
    if (size + bytes > 75) {
      output += '\r\n '
      size = 1
    }
    output += char
    size += bytes
  }
  return output
}

export function saveToCalendar(activity) {
  const utc = date => date.toISOString().replace(/[-:]|\.\d{3}/g, '')
  const text = value => value.replace(/\\/g, '\\\\').replace(/\r\n|\r|\n/g, '\\n').replace(/[;,]/g, '\\$&')
  const content = [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Campus Events//Calendar//ZH-CN', 'BEGIN:VEVENT',
    'UID:campus-event-' + activity.id + '@' + location.hostname,
    'DTSTAMP:' + utc(new Date()),
    'DTSTART:' + utc(new Date(activity.startsAt + '+08:00')),
    'SUMMARY:' + text(activity.title), 'LOCATION:' + text(activity.location),
    'DESCRIPTION:' + text(activity.description), 'END:VEVENT', 'END:VCALENDAR', '',
  ].map(fold).join('\r\n')
  download(content, 'text/calendar;charset=utf-8', activity.title + '.ics')
}

export function download(content, type, filename) {
  const href = URL.createObjectURL(new Blob([content], { type }))
  const link = document.createElement('a')
  link.href = href
  link.download = filename.replace(/[\\/:*?"<>|]/g, '_')
  link.click()
  setTimeout(() => URL.revokeObjectURL(href), 1000)
}
