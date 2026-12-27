import { ref, watch } from 'vue';
import { api } from './api.js';

// SSE 的消息边界是空行，网络分块可能截断换行符或中文字符。
export async function consumeNotifications(stream, receive, heartbeat = () => {}) {
  const reader = stream.getReader();
  const decoder = new TextDecoder();
  let pending = '';
  let data = [];
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) return;
      heartbeat();
      const lines = (pending + decoder.decode(value, { stream: true })).split(/\r?\n/);
      pending = lines.pop();
      for (const line of lines) {
        if (line.startsWith('data:')) data.push(line.slice(5).trimStart());
        if (line || !data.length) continue;
        let event;
        try { event = JSON.parse(data.join('\n')); } catch { /* 忽略非 JSON 心跳 */ }
        data = [];
        if (event?.type === 'NOTIFICATION' && Number.isSafeInteger(event.unreadCount) && event.unreadCount >= 0) {
          receive(event);
        }
      }
    }
  } finally {
    reader.releaseLock();
  }
}

export function useNotifications(token, unauthorized) {
  const unread = ref(0);
  const revision = ref(0);
  const lastRead = ref(null);
  let version = 0;
  let pendingVersion = null;

  function updateCount(count) {
    version++;
    unread.value = count;
  }

  async function refreshCount() {
    const session = token.value;
    if (!session || pendingVersion === version) return;
    const request = ++version;
    pendingVersion = request;
    try {
      const { unreadCount } = await api.unreadNotifications(session);
      if (request !== version || session !== token.value) return;
      updateCount(unreadCount);
    } catch (error) {
      if (session === token.value && error.status === 401) unauthorized(error.message);
    } finally {
      if (pendingVersion === request) pendingVersion = null;
    }
  }

  watch(token, (session, _, onCleanup) => {
    updateCount(0);
    lastRead.value = null;
    if (!session) return;
    let stopped = false;
    let connection, retry, timeout;
    let delay = 2000;
    let connected = false;
    const current = () => !stopped && session === token.value;

    async function connect() {
      connection = new AbortController();
      function heartbeat() {
        clearTimeout(timeout);
        timeout = setTimeout(() => connection.abort(), 60000);
      }
      heartbeat();
      try {
        const stream = await api.notificationStream(session, connection.signal);
        if (!current()) return;
        if (connected) revision.value++;
        connected = true;
        void refreshCount();
        await consumeNotifications(stream, event => {
          if (!current()) return;
          updateCount(event.unreadCount);
          if (event.action === 'READ' || event.action === 'READ_ALL') lastRead.value = event;
          else revision.value++;
        }, () => { delay = 2000; heartbeat(); });
      } catch (error) {
        if (!current()) return;
        if (error.status === 401) return unauthorized(error.message);
        if ([404, 405, 501].includes(error.status)) delay = 30000;
      } finally {
        clearTimeout(timeout);
      }
      if (!current()) return;
      void refreshCount();
      retry = setTimeout(connect, delay);
      delay = Math.min(delay * 2, 30000);
    }

    const initial = setTimeout(() => { if (!connected) void refreshCount(); }, 1500);
    void connect();
    window.addEventListener('focus', refreshCount);
    onCleanup(() => {
      stopped = true;
      clearTimeout(initial);
      clearTimeout(retry);
      clearTimeout(timeout);
      connection.abort();
      window.removeEventListener('focus', refreshCount);
    });
  }, { immediate: true });

  return { unread, revision, lastRead, refreshCount, updateCount };
}
