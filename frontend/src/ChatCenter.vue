<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import { api } from './api.js';
import { chatUrl, compareIds, messageText } from './chat.js';
import ChatAvatar from './ChatAvatar.vue';
import ChatThread from './ChatThread.vue';

const props = defineProps({ viewer: Object, token: String, peerId: String, socket: Object });
const emit = defineEmits(['unauthorized']);
const { connected } = props.socket;
const friends = ref(false);
const self = computed(() => String(props.viewer.id));
const drafts = reactive(new Map());
watch(() => props.peerId, id => {
  if (id && !drafts.has(id)) drafts.set(id, { text: '', pending: false, retry: null, error: '' });
}, { immediate: true });
const page = () => reactive({ items: [], cursor: null, busy: false, error: '', loaded: false, retryMore: false });
const recent = page();
const mutual = page();
const current = computed(() => friends.value ? mutual : recent);
const clock = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false });
const date = new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric' });
function stamp(value) {
  const time = new Date(value);
  return (time.toDateString() === new Date().toDateString() ? clock : date).format(time);
}

let stopped = false;
let refreshPending = false;
const pendingCounts = new Set();
const countRequests = new Map();

async function refreshRow(conversationId) {
  if (recent.busy) {
    pendingCounts.add(conversationId);
    return;
  }
  const row = recent.items.find(item => item.conversationId === conversationId);
  if (!row) return;
  const request = api.conversationUnread(props.token, conversationId);
  countRequests.set(conversationId, request);
  try {
    const count = await request;
    if (!stopped && countRequests.get(conversationId) === request) row.unreadCount = count;
  } catch (error) {
    if (!stopped && error.status === 401) emit('unauthorized', error.message);
  } finally {
    if (countRequests.get(conversationId) === request) countRequests.delete(conversationId);
  }
}
function sortRecent() {
  recent.items.sort((a, b) => Number(b.isTop) - Number(a.isTop) || compareIds(b.lastMessage.id, a.lastMessage.id));
}
async function load(list, more = false) {
  if (list.busy || stopped) {
    if (!more && list === recent) refreshPending = true;
    return;
  }
  list.busy = true;
  list.error = '';
  const token = props.token;
  const cursor = more ? list.cursor : null;
  try {
    const isRecent = list === recent;
    const data = isRecent ? await api.conversations(token, cursor) : await api.mutualFollows(token, cursor);
    if (stopped || token !== props.token) return;
    const rows = isRecent ? data.items : data.items.map(peer => ({ peer }));
    const byPeer = new Map();
    // 新消息会把旧会话移到首页，刷新时保留已翻到的历史会话。
    if (more || (isRecent && data.hasMore)) {
      for (const row of list.items) byPeer.set(row.peer.id, row);
    }
    const overlaps = rows.some(row => byPeer.has(row.peer.id));
    for (const row of rows) if (row.peer.id !== self.value) byPeer.set(row.peer.id, row);
    list.items = [...byPeer.values()];
    if (isRecent) sortRecent();
    if (more || !overlaps || !data.hasMore || !list.cursor) list.cursor = data.hasMore ? data.nextCursor : null;
    list.loaded = true;
  } catch (error) {
    if (stopped || token !== props.token) return;
    list.retryMore = more;
    if (error.status === 401) emit('unauthorized', error.message);
    else list.error = error.message;
  } finally {
    list.busy = false;
    if (list === recent && refreshPending && !stopped) {
      refreshPending = false;
      void load(recent);
    } else if (list === recent && !stopped) {
      for (const id of pendingCounts) void refreshRow(id);
      pendingCounts.clear();
    }
  }
}

function showFriends(value) {
  friends.value = value;
  if (!current.value.loaded) void load(current.value);
}

const revision = ref(0);
function sync() {
  revision.value++;
  void load(recent);
}
watch(props.socket.revision, sync);
const unsubscribe = props.socket.subscribe(frame => {
  if (frame.type === 'CHAT_UNREAD_CHANGED') {
    void refreshRow(frame.conversationId);
    return;
  }
  const row = recent.items.find(row => row.peer.id === frame.peerId);
  // 新会话还没有昵称和头像。查询在途时也要补一次，避免旧快照覆盖推送。
  if (!row || recent.busy) void load(recent);
  if (!row) return;
  if (frame.message && compareIds(frame.message.id, row.lastMessage.id) > 0) {
    row.lastMessage = frame.message;
    sortRecent();
  }
});
onMounted(() => load(recent));
onUnmounted(() => { stopped = true; unsubscribe(); });
</script>

<template>
  <section class="chat" :class="{ opened: peerId }" aria-label="私聊">
    <aside>
      <header>
        <h1>私聊</h1>
        <small v-if="!connected" role="status">正在连接…</small>
        <button type="button" aria-label="刷新列表" :disabled="current.busy"
                @click="friends ? load(mutual) : sync()">
          <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
            <path d="M20 4v6h-6M4 20v-6h6M4 9a8.5 8.5 0 0 1 15.5-1M20 15a8.5 8.5 0 0 1-15.5 1"/>
          </svg>
        </button>
      </header>
      <div class="tabs">
        <button :aria-pressed="!friends" @click="showFriends(false)">最近会话</button>
        <button :aria-pressed="friends" @click="showFriends(true)">互关好友</button>
      </div>
      <div :key="friends" class="directory" :aria-busy="current.busy">
        <a v-for="row in current.items" :key="row.peer.id" :href="chatUrl(row.peer.id)"
           :aria-current="peerId === row.peer.id ? 'page' : undefined" @click="showFriends(false)">
          <ChatAvatar :user="row.peer" />
          <div class="label">
            <div><strong>{{ row.peer.nickname }}</strong><small v-if="row.peer.isVerified">认证</small><small v-if="row.isTop">置顶</small></div>
            <span v-if="friends">ID {{ row.peer.id }}</span>
            <span v-else-if="drafts.get(row.peer.id)?.text && row.peer.id !== peerId"><b>草稿</b> {{ drafts.get(row.peer.id).text }}</span>
            <span v-else>{{ row.lastMessage.senderId === self ? '我：' : '' }}{{ messageText(row.lastMessage) }}</span>
          </div>
          <div v-if="!friends" class="meta">
            <time :datetime="row.lastMessage.createTime">{{ stamp(row.lastMessage.createTime) }}</time>
            <span v-if="row.unreadCount" class="unread-badge" :aria-label="row.unreadCount + ' 条未读'">
              {{ row.unreadCount > 99 ? '99+' : row.unreadCount }}
            </span>
          </div>
        </a>
        <div v-if="current.error" class="feedback" role="alert">
          {{ current.error }} <button @click="load(current, current.retryMore)">重试</button>
        </div>
        <div v-else-if="current.busy && !current.items.length" class="feedback" role="status">正在加载…</div>
        <div v-else-if="current.cursor" class="feedback">
          <button :disabled="current.busy" @click="load(current, true)">{{ current.busy ? '加载中…' : '加载更多' }}</button>
        </div>
        <div v-else-if="!current.items.length" class="feedback">
          <p>{{ friends ? '还没有互关好友，互相关注后就能私聊。' : '还没有会话' }}</p>
          <button v-if="!friends" @click="showFriends(true)">选择互关好友</button>
        </div>
      </div>
    </aside>
    <ChatThread v-if="peerId && peerId !== self" :key="peerId" :peer-id="peerId" :viewer="viewer"
                :token="token" :revision="revision" :draft="drafts.get(peerId)"
                :socket="socket"
                @unauthorized="emit('unauthorized', $event)" />
    <div v-else class="welcome">
      <svg width="118" height="92" viewBox="0 0 118 92" aria-hidden="true">
        <path fill="#e4e9dc" d="M56 29h43q13 0 13 13v20q0 13-13 13v13L81 75H56q-13 0-13-13V42q0-13 13-13Z"/>
        <path fill="#f8e1d6" stroke="#c77053" stroke-width="1.6" stroke-linejoin="round" d="M22 6h48Q85 6 85 21v23q0 15-15 15H42L22 74V59Q7 59 7 44V21Q7 6 22 6Z"/>
        <path stroke="#b9472e" stroke-width="4" stroke-linecap="round" d="M30 32h.1M46 32h.1M62 32h.1"/>
      </svg>
      <h2>{{ peerId ? '不能给自己发私信' : '与互关好友聊聊' }}</h2>
      <a v-if="peerId" href="#/chat">返回会话列表</a>
      <p v-else>选择一位好友，开始对话。</p>
    </div>
  </section>
</template>

<style scoped>
.chat { display: grid; grid-template-columns: minmax(265px, 30%) minmax(0, 1fr); grid-template-rows: 100%; height: clamp(470px, calc(100dvh - 200px), 820px); border: 1px solid var(--line); border-radius: 16px; overflow: hidden; background: white; }
aside { min-width: 0; display: flex; flex-direction: column; border-right: 1px solid var(--line); }
header, .tabs, .directory a, .label div { display: flex; align-items: center; }
header { justify-content: space-between; padding: 20px 20px 14px; }
h1 { font-size: 22px; }
header button { padding: 6px; display: grid; color: var(--muted); }
.tabs { background: #f5f4ef; border-radius: 9px; padding: 4px; margin: 0 16px 12px; }
.tabs button { font-size: 14px; color: var(--muted); flex: 1; border-radius: 6px; padding: 6px 0; }
.tabs [aria-pressed="true"] { background: white; color: var(--accent); font-weight: 600; box-shadow: 0 1px 4px #44352310; }
.directory { overflow-y: auto; padding: 0 8px 12px; }
.directory a { padding: 13px 12px; gap: 12px; border-radius: 10px; }
.directory a:hover { background: #f8f7f4; }
.directory [aria-current] { background: #fcf0ea; }
.label { flex: 1; min-width: 0; font-size: 15px; }
.label span, .label strong { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.label span, .feedback, .welcome p { color: var(--muted); font-size: 13px; }
small, b, .feedback button, .welcome a, header button:hover { color: var(--accent); }
small { font-size: 11px; margin-left: 6px; flex: none; }
.meta { align-self: stretch; display: flex; flex-direction: column; align-items: flex-end; justify-content: space-between; font-size: 11px; color: var(--muted); }
.feedback { padding: 20px 10px; text-align: center; }
.welcome { display: grid; justify-items: center; align-content: center; background: #fcfbf9; }
h2 { font-size: 19px; margin: 18px 0 4px; }
.welcome p { margin: 0; }
@media(max-width: 740px) {
  .chat { grid-template-columns: 100%; height: max(370px, calc(100dvh - 143px)); }
  aside { border: none; }
  .opened aside, .chat:not(.opened) .welcome { display: none; }
}
</style>
