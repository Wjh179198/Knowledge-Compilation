import { ref, watch } from 'vue';
import { api, ApiError } from './api.js';
import { CHAT_LIMIT, id, message, newMessageId, validClientId } from './chat.js';

const offline = () => new ApiError('私聊连接已断开，重新连接后可重试。');

export function useChatSocket(token, user, unauthorized) {
  const connected = ref(false);
  const unread = ref(0);
  const changed = new Set();
  let refreshTimer, version = 0;
  const revision = ref(0);
  const listeners = new Set();
  let submit = null;

  function subscribe(listener) {
    listeners.add(listener);
    return () => listeners.delete(listener);
  }

  // 同一波消息、清空响应和其他标签页推送共用一次刷新，以服务端计数为准。
  function refreshUnread(conversationId) {
    if (!token.value || !user.value) return;
    if (conversationId) changed.add(conversationId);
    version++;
    if (refreshTimer != null) return;
    refreshTimer = setTimeout(async () => {
      refreshTimer = null;
      const current = version;
      const session = token.value;
      for (const conversationId of changed) {
        for (const listener of listeners) listener({ type: 'CHAT_UNREAD_CHANGED', conversationId });
      }
      changed.clear();
      try {
        const total = await api.chatUnread(session);
        if (current === version && session === token.value) unread.value = total;
      } catch (error) {
        if (session === token.value && error.status === 401) unauthorized(error.message);
      }
    }, 80);
  }

  watch([token, () => user.value?.id], ([session, userId], _, cleanup) => {
    unread.value = 0;
    if (!session || !userId) return;
    const self = String(userId);
    const pending = new Map();
    let socket, retry, deadline, heartbeat;
    let delay = 1000;
    let stopped = false;

    function disconnect() {
      clearTimeout(deadline);
      clearInterval(heartbeat);
      clearTimeout(retry);
      connected.value = false;
      submit = null;
      const previous = socket;
      socket = null;
      previous?.close();
      for (const task of pending.values()) {
        clearTimeout(task.timer);
        task.reject(offline());
      }
      pending.clear();
    }

    function reconnect() {
      disconnect();
      if (!stopped) {
        retry = setTimeout(connect, delay);
        delay = Math.min(delay * 2, 30000);
      }
    }

    function expired() {
      stopped = true;
      disconnect();
      unauthorized('登录已失效，请重新登录。');
    }

    function write(frame) {
      try {
        if (socket?.readyState !== WebSocket.OPEN) throw offline();
        socket.send(JSON.stringify(frame));
      } catch {
        reconnect();
      }
    }

    // requestId 只对应一次请求。重试重新生成 requestId，保持 clientMsgId 不变。
    function request(frame, accepts) {
      const requestId = newMessageId();
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pending.delete(requestId);
          reject(new ApiError('等待私聊回执超时，请重试。'));
        }, 12000);
        pending.set(requestId, { resolve, reject, accepts, timer });
        write({ ...frame, requestId });
      });
    }

    function receive(raw) {
      let frame;
      try { frame = JSON.parse(raw); } catch { return; }
      if (!frame || typeof frame.type !== 'string') return;
      if (frame.type === 'ERROR' && frame.code === 401) return expired();
      if (!connected.value) {
        if (frame.type !== 'AUTH_OK' || frame.userId !== self) return reconnect();
        clearTimeout(deadline);
        delay = 1000;
        submit = request;
        connected.value = true;
        refreshUnread();
        revision.value++;
        heartbeat = setInterval(() => {
          deadline = setTimeout(reconnect, 10000);
          write({ type: 'PING' });
        }, 20000);
        return;
      }
      if (frame.type === 'PONG') return clearTimeout(deadline);
      if (frame.type === 'CHAT_UNREAD_CHANGED' && id(frame.conversationId)) {
        return refreshUnread(frame.conversationId);
      }
      const task = pending.get(frame.requestId);
      if (frame.type === 'ERROR') {
        if (!task) return;
        clearTimeout(task.timer);
        pending.delete(frame.requestId);
        task.reject(new ApiError(frame.msg || '私聊操作失败，请重试。', frame.code));
        return;
      }

      if (frame.type !== 'CHAT_MESSAGE' && frame.type !== 'CHAT_ACK') return;
      const item = frame.message;
      if (!message(item) || ![item.senderId, item.receiverId].includes(self)) return;
      frame.peerId = item.senderId === self ? item.receiverId : item.senderId;
      if (frame.type === 'CHAT_MESSAGE' && item.receiverId === self) refreshUnread(item.conversationId);
      if (frame.type === 'CHAT_ACK') {
        if (!task || !task.accepts(frame)) return;
        clearTimeout(task.timer);
        pending.delete(frame.requestId);
        task.resolve(frame);
      }
      for (const listener of listeners) listener(frame);
    }

    function connect() {
      if (stopped) return;
      const { protocol, host } = window.location;
      try {
        const ws = new WebSocket((protocol === 'https:' ? 'wss://' : 'ws://') + host + '/knowledge/compilation/user/chat/ws');
        socket = ws;
        deadline = setTimeout(reconnect, 10000);
        ws.onopen = () => { if (socket === ws) write({ type: 'AUTH', token: session }); };
        ws.onmessage = event => { if (socket === ws) receive(event.data); };
        ws.onclose = event => {
          if (socket !== ws) return;
          if (event.code === 4401) expired();
          else reconnect();
        };
      } catch { reconnect(); }
    }

    function focused() {
      refreshUnread();
      revision.value++;
    }
    window.addEventListener('focus', focused);
    refreshUnread();
    connect();
    cleanup(() => {
      stopped = true;
      version++;
      clearTimeout(refreshTimer);
      refreshTimer = null;
      changed.clear();
      window.removeEventListener('focus', focused);
      disconnect();
    });
  }, { immediate: true });

  async function sendMessage(receiverId, text, clientMsgId) {
    const content = text.trim();
    const self = String(user.value?.id);
    if (!id(receiverId) || receiverId === self || !validClientId(clientMsgId) ||
        !content || Array.from(content).length > CHAT_LIMIT) throw new ApiError('消息内容或消息标识无效', 400);
    if (!submit) throw offline();
    const result = await submit({ type: 'CHAT_SEND', message: { receiverId, clientMsgId, type: 1, content } },
      frame => frame.type === 'CHAT_ACK' && frame.message.senderId === self &&
        frame.message.receiverId === receiverId && frame.message.clientMsgId === clientMsgId);
    return result.message;
  }

  return { connected, revision, subscribe, sendMessage, unread, refreshUnread };
}
