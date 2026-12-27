<script setup>
import { ref, watch } from 'vue';
import { api } from './api.js';

const props = defineProps({
  article: { type: Object, required: true }, token: String, restoring: Boolean,
});
const emit = defineEmits(['request-login', 'unauthorized']);
const actions = [
  { key: 'liked', count: 'likeCount', label: '点赞', set: api.setArticleLike,
    icon: 'M20.8 5.5a5.5 5.5 0 0 0-7.8 0l-1 1-1-1a5.5 5.5 0 0 0-7.8 7.8L12 22l8.8-8.7a5.5 5.5 0 0 0 0-7.8Z' },
  { key: 'favorited', count: 'favoriteCount', label: '收藏', set: api.setArticleFavorite,
    icon: 'M5 4a1 1 0 0 1 1-1h12a1 1 0 0 1 1 1v17l-7-4.5L5 21Z' },
];
const state = ref(null);
const counts = ref(props.article);
const busy = ref('');
const error = ref('');
let version = 0;

async function update(action) {
  if (busy.value || props.restoring) return;
  if (!props.token) return emit('request-login');
  const current = version;
  busy.value = action?.key || 'load';
  error.value = '';
  try {
    const data = action
      ? await action.set(props.token, props.article.id, !state.value[action.key])
      : await api.articleReactions(props.token, props.article.id);
    if (current !== version) return;
    if (action) {
      state.value[action.key] = data[action.key];
      counts.value[action.count] = data[action.count];
    } else {
      state.value = { liked: data.liked, favorited: data.favorited };
      counts.value = { likeCount: data.likeCount, favoriteCount: data.favoriteCount };
    }
  } catch (failure) {
    if (current !== version) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else error.value = failure.message;
  } finally {
    if (current === version) busy.value = '';
  }
}

watch([() => props.token, () => props.restoring], (_, __, cleanup) => {
  cleanup(() => { version++; });
  // 同一篇文章退出登录后保留最新总数，只清除个人状态。
  state.value = null;
  error.value = busy.value = '';
  if (props.token && !props.restoring) void update();
}, { immediate: true });
</script>

<template>
  <div class="reactions" role="group" aria-label="文章互动" :aria-busy="!!busy">
    <button v-for="action in actions" :key="action.key" type="button"
            :disabled="restoring || !!busy || (!!token && !state)"
            :aria-pressed="state?.[action.key] ?? false"
            :title="(state?.[action.key] ? '取消' : '') + action.label"
            @click="update(action)">
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor"
           stroke-width="1.8" stroke-linejoin="round" aria-hidden="true"><path :d="action.icon" /></svg>
      {{ busy === action.key ? '处理中…' : (state?.[action.key] ? '已' : '') + action.label }}
      <span>{{ counts[action.count] ?? 0 }}</span>
    </button>
    <p v-if="error" role="alert">{{ error }} <button type="button" @click="update()">重新获取状态</button></p>
  </div>
</template>

<style scoped>
.reactions { margin-top: 40px; padding: 20px 0; border-top: 1px solid var(--line);
  display: flex; flex-wrap: wrap; gap: 12px; font-size: 14px; }
.reactions > button { display: inline-flex; align-items: center; gap: 8px; padding: 9px 16px;
  border: 1px solid var(--line); border-radius: 24px; background: white; color: #585c51; font-weight: 600; }
.reactions > button:hover:enabled, .reactions > button[aria-pressed="true"] {
  color: var(--accent); border-color: #e5b19f; background: #fbeee8; }
[aria-pressed="true"] svg { fill: currentColor; }
span { font-variant-numeric: tabular-nums; font-weight: 400; }
p { flex-basis: 100%; margin: 0; color: var(--accent); }
p button { text-decoration: underline; }
</style>
