export const CHAT_LIMIT = 2000;
export const id = value => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value);
const position = value => value === '0' || id(value);
const count = value => Number.isSafeInteger(value) && value >= 0;
const peer = user => id(user?.id) && typeof user.nickname === 'string' && !!user.nickname.trim();
export const validClientId = value => typeof value === 'string' && !!value.trim() && value.length <= 64;
export const message = item => id(item?.id) && id(item.conversationId) && id(item.senderId) &&
  id(item.receiverId) && item.senderId !== item.receiverId && validClientId(item.clientMsgId) &&
  [1, 2, 3].includes(item.type) && typeof item.content === 'string' && !!item.content.trim() &&
  typeof item.createTime === 'string' && Number.isFinite(Date.parse(item.createTime));

export function messageText(item) {
  return item.type === 2 ? '[图片]' : item.type === 3 ? '[语音]' : item.content;
}

export function readChat(hash) {
  const match = /^#\/chat(?:\/([1-9]\d{0,18}))?$/.exec(hash);
  return match ? { peerId: match[1] || null } : null;
}

export function chatUrl(peerId) {
  return '#/chat/' + peerId;
}

// 全程保留十进制字符串，避免较大的消息主键因 Number 转换而重复。
export function compareIds(a, b) {
  return a.length - b.length || (a < b ? -1 : a > b ? 1 : 0);
}

export function mergeMessages(current, incoming) {
  const unique = new Map(current.map(item => [item.id, item]));
  for (const item of incoming) unique.set(item.id, item);
  return [...unique.values()].sort((a, b) => compareIds(a.id, b.id));
}

export function newMessageId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, '0')).join('');
}

export function chatApi(request, ApiError) {
  async function call(token, path, method = 'GET') {
    if (!token) throw new ApiError('请先登录', 401);
    const { data } = await request('/chat' + path, { token, method });
    return data;
  }

  async function unread(token, path, method) {
    const data = await call(token, path, method);
    if (!count(data?.unreadCount)) throw new ApiError('私聊未读数无效。');
    return data.unreadCount;
  }

  function conversationPath(conversationId) {
    if (!id(conversationId)) throw new ApiError('会话 ID 无效', 400);
    return '/conversations/' + conversationId;
  }

  function peerPath(peerId) {
    if (!id(peerId)) throw new ApiError('私聊对象无效', 400);
    return '/peers/' + peerId;
  }

  return {
    chatUnread(token) {
      return unread(token, '/unread-count');
    },
    async conversationUnread(token, conversationId) {
      return unread(token, conversationPath(conversationId) + '/unread-count');
    },
    async clearChatUnread(token, conversationId) {
      return unread(token, conversationPath(conversationId) + '/read', 'PUT');
    },
    async conversations(token, cursor = null) {
      const query = new URLSearchParams({ size: 20 });
      if (cursor !== null) query.set('cursor', cursor);
      const data = await call(token, '/conversations?' + query);
      if (!Array.isArray(data?.items) || typeof data.hasMore !== 'boolean' ||
          data.items.some(row => !peer(row?.peer) || !message(row.lastMessage) || !count(row.unreadCount) ||
            row.conversationId !== row.lastMessage.conversationId || typeof row.isTop !== 'boolean' ||
            ![row.lastMessage.senderId, row.lastMessage.receiverId].includes(row.peer.id)) ||
          (data.hasMore && (!data.items.length || typeof data.nextCursor !== 'string' ||
            !data.nextCursor || data.nextCursor === cursor))) {
        throw new ApiError('会话列表数据不完整，请重试。');
      }
      return data;
    },
    async chatMessages(token, peerId, { beforeId, afterId } = {}) {
      if ((beforeId != null && !id(beforeId)) || (afterId != null && !position(afterId)) ||
          (beforeId != null && afterId != null)) throw new ApiError('消息游标无效', 400);
      const query = new URLSearchParams({ size: 30 });
      if (beforeId != null) query.set('beforeId', beforeId);
      if (afterId != null) query.set('afterId', afterId);
      const data = await call(token, peerPath(peerId) + '/messages?' + query);
      if (!peer(data?.peer) || data.peer.id !== peerId || typeof data.canSend !== 'boolean' ||
          !(data.conversationId === null || id(data.conversationId)) ||
          !Array.isArray(data.items) || typeof data.hasMore !== 'boolean' || (data.hasMore && !data.items.length) ||
          data.items.some((item, i) => !message(item) || item.conversationId !== data.conversationId ||
            ![item.senderId, item.receiverId].includes(peerId) ||
            (beforeId && compareIds(item.id, beforeId) >= 0) ||
            (afterId && compareIds(item.id, afterId) <= 0) ||
            (i && compareIds(item.id, data.items[i - 1].id) <= 0))) {
        throw new ApiError('聊天记录数据不完整，请重试。');
      }
      return data;
    },
  };
}
