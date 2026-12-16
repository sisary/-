<script setup>
defineProps({ name: String, size: { type: Number, default: 20 } })

const paths = {
  campus: 'M3 10 12 4l9 6M4 10h16M6 10v8m4-8v8m4-8v8m4-8v8M3 19h18',
  calendar: 'M7 3v4m10-4v4M4 10h16M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1Z',
  pin: 'M20 10c0 5-8 11-8 11S4 15 4 10a8 8 0 1 1 16 0Zm-5 0a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z',
  search: 'm20 20-4-4m2-5a7 7 0 1 1-14 0 7 7 0 0 1 14 0Z',
  arrow: 'M4 12h15m-6-6 6 6-6 6',
  back: 'M20 12H5m6 6-6-6 6-6',
  plus: 'M12 5v14M5 12h14',
  users: 'M16 21v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2m19 0v-2a4 4 0 0 0-3-4M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM17 3a4 4 0 0 1 0 8',
  check: 'm5 12 4 4L19 6',
  clock: 'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0ZM12 6v6l4 2',
  download: 'M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4',
  refresh: 'M20 8a8 8 0 0 0-14-2L3 9m0-5v5h5m-4 7a8 8 0 0 0 14 2l3-3m0 5v-5h-5',
  list: 'M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01',
  diagonal: 'M6 18 18 6M8 6h10v10',
  down: 'M12 4v15m-6-6 6 6 6-6',
  logout: 'M11 20H5V4h6m3 4 4 4-4 4m-5-4h9',
  ticket: 'M3 8h18v3a2 2 0 1 0 0 4v3H3v-3a2 2 0 1 0 0-4Zm13 1v2m0 2v2m0 2v1',
  compass: 'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0ZM16 8l-2 6-6 2 2-6 6-2Z',
  lock: 'M5 10h14v10H5Zm3 0V7a4 4 0 0 1 8 0v3m-4 4v2',
  user: 'M20 21v-2a5 5 0 0 0-5-5H9a5 5 0 0 0-5 5v2m12-14a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z',
  eye: 'M2 12s3-6 10-6 10 6 10 6-3 6-10 6S2 12 2 12Zm13 0a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z',
  eyeOff: 'm3 3 18 18M10 6h2c7 0 10 6 10 6a12 12 0 0 1-3 3M6 6c-3 2-4 6-4 6s3 6 10 6l3-.4',
  gift: 'M3 8h18v4H3zm2 4v9h14v-9m-7-4v13m0-13c-4 0-6-1-6-3a2 2 0 0 1 4 0zm0 0c4 0 6-1 6-3a2 2 0 0 0-4 0z',
  bell: 'M5 16h14l-2-3V9A5 5 0 0 0 7 9v4zm5 3a2 2 0 0 0 4 0',
  close: 'm6 6 12 12M6 18 18 6',
}
</script>

<template>
  <svg aria-hidden="true" :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
    <path :d="paths[name]" />
  </svg>
</template>
