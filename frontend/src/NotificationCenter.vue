<script setup>
import { computed, onUnmounted, ref, watch } from 'vue';
import { api } from './api.js';
import { articleUrl } from './article.js';
import { profileUrl } from './profileRoute.js';
import { validAvatarUrl } from './validation.js';

const props = defineProps({ token: String, restoring: Boolean, unread: Number, revision: Number, lastRead: Object });
const emit = defineEmits(['request-login', 'unauthorized', 'refresh-count', 'update-count']);
const actions = ['', '关注了你', '回复了你的评论', '赞了你的评论', '赞了你的文章', '收藏了你的文章', '评论了你的文章', '在评论中提到了你'];
const dates = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' });
const items = ref([]);
const loading = ref(false);
const saving = ref(false);
const more = ref(false);
const changed = ref(false);
const error = ref('');
const saveError = ref('');
const retryFirst = ref(false);
const hasUnread = computed(() => props.unread > 0 || items.value.some(item => !item.readAt));
let cursor = null;
let version = 0;

function destination(item) {
  if (item.notificationType === 1) return item.actorUserId ? profileUrl(item.actorUserId) : null;
  return item.articleId ? articleUrl(item.articleId) : null;
}

function displayName(item) {
  return item.notificationType === 5 ? '有人' : item.actorNickname || '知集用户';
}

async function load(first = true) {
  if (!props.token || loading.value || saving.value) return;
  const request = version;
  const revision = props.revision;
  const lastRead = props.lastRead;
  loading.value = true;
  retryFirst.value = first;
  error.value = '';
  if (first) emit('refresh-count');
  try {
    const page = await api.notifications(props.token, first ? null : cursor);
    if (request !== version) return;
    const rows = first ? [] : items.value;
    const seen = new Set(rows.map(item => item.id));
    for (const item of page.items) {
      if (seen.has(item.id)) continue;
      rows.push(item);
      seen.add(item.id);
    }
    items.value = rows;
    cursor = page.nextCursor;
    more.value = page.hasMore;
    if (first && revision === props.revision && lastRead === props.lastRead) changed.value = false;
  } catch (failure) {
    if (request !== version) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else error.value = failure.message;
  } finally {
    if (request === version) loading.value = false;
  }
}

async function markRead(item = null) {
  if (saving.value || loading.value || !props.token || item?.readAt) return false;
  const request = version;
  const revision = props.revision;
  const lastRead = props.lastRead;
  saving.value = true;
  saveError.value = '';
  try {
    const result = item ? await api.readNotification(props.token, item.id) : await api.readAllNotifications(props.token);
    if (request !== version) return false;
    const now = new Date().toISOString();
    for (const row of item ? [item] : items.value) row.readAt ||= now;
    if (revision === props.revision && lastRead === props.lastRead) emit('update-count', result.unreadCount);
    else emit('refresh-count');
    return true;
  } catch (failure) {
    if (request !== version) return false;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else saveError.value = failure.message;
    return false;
  } finally {
    if (request === version) saving.value = false;
  }
}

async function open(event, item) {
  if (item.readAt || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  if (saving.value || loading.value) return;
  event.preventDefault();
  const request = version;
  await markRead(item);
  if (request === version && props.token) window.location.hash = destination(item);
}

watch(() => props.revision, () => { changed.value = true; });
watch(() => props.lastRead, event => {
  if (!event) return;
  if (loading.value || (event.action === 'READ_ALL' && event.unreadCount > 0)) {
    changed.value = true;
    return;
  }
  const now = new Date().toISOString();
  for (const row of items.value) {
    if (event.action === 'READ_ALL' || event.notificationId === row.id) row.readAt ||= now;
  }
});
watch(() => props.token, token => {
  version++;
  items.value = [];
  cursor = null;
  changed.value = more.value = loading.value = saving.value = false;
  saveError.value = error.value = '';
  if (token) void load();
}, { immediate: true });
onUnmounted(() => { version++; });
</script>

<template>
  <section class="inbox" aria-labelledby="inbox-title">
    <div class="heading">
      <h1 id="inbox-title">消息中心</h1>
      <div v-if="token" class="tools">
        <button type="button" :disabled="saving || loading" @click="load()">刷新</button>
        <button type="button" class="button subtle" :disabled="saving || loading || !hasUnread" @click="markRead()">全部已读</button>
      </div>
    </div>
    <p v-if="restoring" role="status">正在读取账号…</p>
    <div v-else-if="!token" class="empty-state">
      <h3>登录后查看收到的消息</h3>
      <button class="button primary" @click="emit('request-login')">登录 / 注册</button>
    </div>
    <template v-else>
      <button v-if="changed && !loading" class="updates" :disabled="saving" @click="load()">消息有更新，点击刷新 ↑</button>
      <p v-if="saveError" role="alert">{{ saveError }}</p>
      <ul v-if="items.length" :aria-busy="saving">
        <li v-for="item in items" :key="item.id" :class="{ unseen: !item.readAt }">
          <div class="face" aria-hidden="true">
            {{ Array.from(displayName(item))[0] }}
            <img v-if="item.notificationType !== 5 && validAvatarUrl(item.actorAvatarUrl)"
                 :src="item.actorAvatarUrl" alt="" referrerpolicy="no-referrer" loading="lazy" @error="$event.target.hidden = true" />
          </div>
          <div class="body">
            <div class="summary">
              <a v-if="item.notificationType !== 5 && item.actorUserId" :href="profileUrl(item.actorUserId)"
                 class="actor" @click="item.notificationType === 1 && open($event, item)">{{ displayName(item) }}</a>
              <strong v-else>{{ displayName(item) }}</strong>
              {{ actions[item.notificationType] }}
            </div>
            <a v-if="destination(item)" class="target" :href="destination(item)" @click="open($event, item)">
              {{ item.notificationType === 1 ? '查看主页' : item.targetTitleSnapshot || '查看文章' }} ↗
            </a>
            <span v-else class="muted">内容已不可用</span>
            <p v-if="[2, 6, 7].includes(item.notificationType) && item.contentExcerptSnapshot">{{ item.contentExcerptSnapshot }}</p>
            <div class="meta">
              <time :datetime="item.createdAt">{{ dates.format(new Date(item.createdAt)) }}</time>
              <button v-if="!item.readAt" :disabled="saving || loading" @click="markRead(item)">标为已读</button>
              <span v-else>已读</span>
            </div>
          </div>
        </li>
      </ul>
      <div v-if="error" class="feedback">
        <p role="alert">{{ error }}</p>
        <button class="button subtle" @click="load(retryFirst)">重试</button>
      </div>
      <p v-else-if="loading" role="status" class="feedback">正在加载消息…</p>
      <div v-else-if="!items.length" class="empty-state">
        <h3>还没有消息</h3>
        <p>收到关注、评论、回复、点赞或收藏时，会显示在这里。</p>
      </div>
      <div v-else-if="more" class="feedback"><button class="button subtle" :disabled="saving" @click="load(false)">加载更多</button></div>
      <p v-else class="feedback">已显示全部消息</p>
    </template>
  </section>
</template>

<style scoped>
.inbox { max-width: 820px; margin: auto; }
.heading, .tools, .meta { display: flex; align-items: center; gap: 14px; }
.heading { justify-content: space-between; margin-bottom: 24px; flex-wrap: wrap; }
.heading h1 { font-size: clamp(22px, 4vw, 30px); margin: 0; }
.tools { font-size: 14px; }
.tools .button { padding: 8px 13px; }
.updates { width: 100%; padding: 10px; margin-bottom: 12px; background: #f6e8e1; border-radius: 10px; color: var(--accent); font-size: 14px; }
ul { margin: 0; padding: 0; border-radius: 14px; background: white; border: 1px solid var(--line); overflow: hidden; }
li { display: flex; position: relative; gap: 16px; padding: 22px 28px; }
li + li { border-top: 1px solid var(--line); }
.unseen { background: #fffcf9; }
.unseen::before { content: ''; width: 7px; height: 7px; position: absolute; top: 39px; left: 11px; background: var(--accent); border-radius: 50%; }
.face { width: 40px; height: 40px; flex: none; position: relative; display: grid; place-items: center; border-radius: 50%; background: #eeeee6; color: #626c50; }
.face img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; border-radius: inherit; }
.body { flex: 1; min-width: 0; overflow-wrap: anywhere; }
.summary { font-size: 15px; }
.actor { font-weight: 600; }
.target, .meta button, .actor:hover, [role="alert"] { color: var(--accent); }
.target, .muted { display: inline-block; margin-top: 5px; font-size: 14px; }
.target:hover { text-decoration: underline; }
.body p { margin: 10px 0; padding: 6px 12px; border-left: 2px solid var(--line); white-space: pre-wrap; color: #52554c; font-size: 14px; }
.meta, .feedback, .muted { color: var(--muted); font-size: 13px; }
.meta { margin-top: 10px; justify-content: space-between; }
.feedback { text-align: center; margin: 20px auto; }
.empty-state button { margin-top: 16px; }
@media (max-width:540px) {
  li { padding: 16px 12px 16px 20px; gap: 10px; }
  .unseen::before { left: 7px; top: 32px; width: 6px; height: 6px; }
  .tools { gap: 6px; }
}
</style>
