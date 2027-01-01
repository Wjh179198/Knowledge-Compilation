<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { api } from './api.js';
import { CHAT_LIMIT, mergeMessages, messageText, newMessageId } from './chat.js';
import { profileUrl } from './profileRoute.js';
import ChatAvatar from './ChatAvatar.vue';

// 父组件按对方 ID 重建窗口，只在当前账号的私聊页内保存各会话草稿。
const props = defineProps({ token: String, viewer: Object, peerId: String, revision: Number, draft: Object, socket: Object });
const emit = defineEmits(['unauthorized']);
const { connected } = props.socket;
const self = String(props.viewer.id);
const peer = ref(null);
const canSend = ref(false);
const rows = ref([]);
const history = ref(null);
const editor = ref(null);
const more = ref(false);
const loading = ref(false);
const older = ref(false);
const error = ref('');
const clearFailed = ref(false);
const away = ref(false);
const length = computed(() => Array.from(props.draft.text.trim()).length);
const allowed = computed(() => connected.value && canSend.value && !props.draft.pending && length.value > 0 && length.value <= CHAT_LIMIT);
const clock = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false });
const day = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric' });
let stopped = false, queued = false;
let synced = null;
let clearing = false, pendingClear = null;

function failed(failure) {
  if (failure.status === 401) emit('unauthorized', failure.message);
  return failure.message;
}

function bottom() {
  if (!history.value) return;
  history.value.scrollTop = history.value.scrollHeight;
  scrolled();
}

function scrolled() {
  const box = history.value;
  away.value = box.scrollHeight - box.clientHeight - box.scrollTop > 36;
  if (!away.value && !clearFailed.value) void clearUnread();
}

async function clearUnread() {
  if (!pendingClear || stopped || !peer.value || clearing || loading.value || away.value || document.hidden || error.value) return;
  const conversationId = pendingClear;
  pendingClear = null;
  clearing = true;
  clearFailed.value = false;
  try {
    await api.clearChatUnread(props.token, conversationId);
    if (!stopped) props.socket.refreshUnread(conversationId);
  } catch (failure) {
    if (!stopped) {
      pendingClear = conversationId;
      clearFailed.value = true;
      if (failure.status === 401) emit('unauthorized', failure.message);
    }
  } finally {
    clearing = false;
    // 请求在途期间可能又收到了消息。
    if (pendingClear && !clearFailed.value) void clearUnread();
  }
}

async function load(back = false) {
  if (loading.value || stopped) {
    if (!back) queued = true;
    return;
  }
  loading.value = true;
  older.value = back;
  error.value = '';
  try {
    const first = synced === null;
    const params = back ? { beforeId: rows.value[0].id } : first ? {} : { afterId: synced };
    const page = await api.chatMessages(props.token, props.peerId, params);
    if (stopped) return;
    if (page.items.some(item => item.senderId !== self && item.receiverId !== self)) {
      throw new Error('消息与当前会话不匹配。');
    }
    const box = history.value;
    const oldHeight = box?.scrollHeight ?? 0;
    const follow = !back && !away.value;
    peer.value = page.peer;
    canSend.value = page.canSend;
    if (page.items.length) rows.value = mergeMessages(rows.value, page.items);
    if (first || back) more.value = page.hasMore;
    // 发送回执可能比更早的入站消息先到，增量游标仅由有序查询结果推进。
    if (!back) {
      if (page.conversationId && (first || page.items.some(item => item.receiverId === self))) {
        pendingClear = page.conversationId;
      }
      synced = page.items.at(-1)?.id ?? synced ?? '0';
      if (!first && page.hasMore) queued = true;
    }
    const { retry } = props.draft;
    if (retry && page.items.some(m => m.senderId === self && m.clientMsgId === retry.id)) {
      clearSent(retry);
    }
    await nextTick();
    if (stopped) return;
    if (back) box.scrollTop += box.scrollHeight - oldHeight;
    else if (follow) bottom();
  } catch (failure) {
    if (!stopped) error.value = failed(failure);
  } finally {
    loading.value = false;
    if (queued && !stopped) {
      queued = false;
      void load();
    } else if (!back && !stopped) void clearUnread();
  }
}

function clearSent(attempt) {
  const draft = props.draft;
  if (draft.text.trim() === attempt.content) draft.text = '';
  draft.retry = null;
  draft.error = '';
}

async function send() {
  if (!allowed.value) return;
  const draft = props.draft;
  const content = draft.text.trim();
  const attempt = draft.retry?.content === content ? draft.retry : { content, id: newMessageId() };
  draft.retry = attempt;
  draft.pending = true;
  draft.error = '';
  try {
    await props.socket.sendMessage(props.peerId, content, attempt.id);
    clearSent(attempt);
  } catch (failure) {
    if (draft.retry?.id === attempt.id) {
      draft.error = stopped ? failure.message : failed(failure);
      if (failure.status === 403) canSend.value = false;
    }
  } finally {
    draft.pending = false;
    await nextTick();
    if (!stopped) editor.value?.focus();
  }
}

function keydown(event) {
  if (event.isComposing || event.keyCode === 229 || event.shiftKey) return;
  event.preventDefault();
  void send();
}

const unsubscribe = props.socket.subscribe(frame => {
  if (!frame.message || frame.peerId !== props.peerId) return;
  const item = frame.message;
  if (item.receiverId === self) pendingClear = item.conversationId;
  rows.value = mergeMessages(rows.value, [item]);
  if (frame.type === 'CHAT_MESSAGE' && item.senderId === self && props.draft.retry?.id === item.clientMsgId) {
    clearSent(props.draft.retry);
  }
  if (!away.value || frame.type === 'CHAT_ACK') void nextTick(bottom);
});
watch(() => props.revision, () => load());
onMounted(() => {
  void load();
  document.addEventListener('visibilitychange', clearUnread);
});
onUnmounted(() => {
  stopped = true;
  unsubscribe();
  document.removeEventListener('visibilitychange', clearUnread);
});
</script>

<template>
  <section class="thread" aria-label="聊天窗口">
    <header>
      <a class="back" href="#/chat" aria-label="返回会话列表">‹</a>
      <a v-if="peer" class="identity" :href="profileUrl(peerId)">
        <ChatAvatar :user="peer" /><strong>{{ peer.nickname }}</strong>
        <small v-if="peer.isVerified">认证</small>
      </a>
      <button :disabled="loading" @click="load()">刷新</button>
    </header>
    <div v-if="error" class="issue" role="alert">{{ error }} <button @click="load(older)">重试</button></div>
    <div ref="history" class="history" role="log" aria-label="聊天记录" @scroll="scrolled">
      <div v-if="more" class="center">
        <button :disabled="loading" @click="load(true)">{{ loading && older ? '加载中…' : '查看更早的消息' }}</button>
      </div>
      <p v-if="!peer && loading" class="center" role="status">正在加载聊天记录…</p>
      <p v-else-if="peer && !rows.length" class="center">{{ canSend ? '发条消息，打个招呼吧。' : '暂无聊天记录' }}</p>
      <template v-for="(item, index) in rows" :key="item.id">
        <div v-if="!index || day.format(new Date(item.createTime)) !== day.format(new Date(rows[index - 1].createTime))"
             class="day">{{ day.format(new Date(item.createTime)) }}</div>
        <div class="message" :class="{ mine: item.senderId === self }">
          <ChatAvatar v-if="peer" :user="item.senderId === self ? viewer : peer" />
          <div class="bubble">
            <p>{{ messageText(item) }}</p>
            <div class="details">
              <time :datetime="item.createTime">{{ clock.format(new Date(item.createTime)) }}</time>
              <span v-if="item.senderId === self">已发送</span>
            </div>
          </div>
        </div>
      </template>
    </div>
    <button v-if="away" class="latest" @click="bottom">回到最新消息 ↓</button>
    <div v-if="clearFailed" class="issue" role="alert">未读数更新失败 <button @click="clearUnread">重试</button></div>
    <div v-if="!connected" class="center" role="status">正在连接私聊，连接后可发送消息</div>
    <form v-if="peer && canSend" @submit.prevent="send">
      <textarea ref="editor" v-model="draft.text" :disabled="draft.pending" rows="2" aria-label="私信内容"
                placeholder="写下想说的话…" @keydown.enter="keydown"></textarea>
      <p v-if="draft.error" class="issue" role="alert">{{ draft.error }}</p>
      <div class="tools">
        <span class="hint">Enter 发送 · Shift + Enter 换行</span>
        <span :class="{ over: length > CHAT_LIMIT }">{{ length }} / {{ CHAT_LIMIT }}</span>
        <button class="button primary" :disabled="!allowed">
          {{ draft.pending ? '发送中…' : draft.retry?.content === draft.text.trim() ? '重试发送' : '发送' }}
        </button>
      </div>
    </form>
    <p v-else-if="peer" class="locked">当前无法发送私信，仅可查看历史消息。双方账号正常且互关后可发送。</p>
  </section>
</template>

<style scoped>
.thread { display: flex; flex-direction: column; min-height: 0; background: #fcfbf9; }
header, .identity, .message, .details, .tools { display: flex; align-items: center; gap: 10px; }
header { background: white; border-bottom: 1px solid var(--line); padding: 14px 24px; min-height: 68px; }
header button { margin-left: auto; flex: none; }
.back { display: none; font-size: 28px; line-height: 1; padding: 4px 8px 6px 0; }
.identity, .bubble { min-width: 0; }
strong { white-space: nowrap; text-overflow: ellipsis; overflow: hidden; }
.chat-avatar { width: 35px; }
small, .issue, .over, .latest, .center button, .identity:hover { color: var(--accent); }
small { flex: none; }
.history { overflow-y: auto; overscroll-behavior: contain; overflow-anchor: none; flex: 1; padding: 12px 24px; }
.center, header button, .locked { text-align: center; font-size: 13px; color: var(--muted); }
.center { padding: 8px 0; }
.day { font-size: 12px; color: var(--muted); text-align: center; margin: 14px 0 20px; }
.message { align-items: flex-start; margin: 0 0 16px; }
.bubble { max-width: 74%; }
.bubble p { margin: 0; padding: 10px 15px; border-radius: 4px 14px 14px; white-space: pre-wrap; overflow-wrap: anywhere; font-size: 15px; line-height: 1.65; background: white; border: 1px solid var(--line); }
.mine { flex-direction: row-reverse; }
.mine p { background: #f8e5db; border-color: #f4dfd3; border-radius: 14px 4px 14px 14px; }
.mine .details { justify-content: end; }
.details { margin: 4px 2px 0; font-size: 11px; color: var(--muted); }
.latest { align-self: center; font-size: 13px; padding: 6px 12px; }
.issue { padding: 6px 14px; font-size: 13px; margin: 0; }
.issue button { text-decoration: underline; }
form, .locked { margin: 0; border-top: 1px solid var(--line); background: white; padding: 16px 22px; }
form:focus-within { border-color: #d99f74; }
textarea { background: transparent; width: 100%; resize: none; border: 0; outline: 0; font: inherit; font-size: 15px; color: inherit; padding: 0; }
.tools { color: var(--muted); font-size: 12px; justify-content: flex-end; margin-top: 6px; }
.hint { margin-right: auto; }
.primary { padding: 8px 22px; }
@media(max-width: 740px) {
  .back { display: block; }
  .hint { display: none; }
  header, .history, form { padding: 10px 12px; }
  .chat-avatar { width: 30px; }
  .message { gap: 7px; }
  .bubble p { padding: 8px 12px; }
  textarea { font-size: 16px; }
}
</style>
