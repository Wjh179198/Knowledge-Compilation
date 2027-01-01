import test from 'node:test';
import assert from 'node:assert/strict';
import { effectScope, nextTick, ref } from 'vue';
import { api, createApi } from '../src/api.js';
import { chatUrl, readChat, mergeMessages, newMessageId } from '../src/chat.js';
import { useChatSocket } from '../src/chatSocket.js';

const root = '/knowledge/compilation/user/chat';
const peer = { id: '9007199254740993', nickname: '林舟', avatarUrl: null, isVerified: false };
const path = root + '/peers/' + peer.id;
const item = { id: '9007199254740995', conversationId: '21', senderId: peer.id, receiverId: '7',
  clientMsgId: 'first', type: 1, content: '你好', createTime: '2026-12-30T09:02:00Z' };
const history = { peer, conversationId: '21', items: [item], canSend: true, hasMore: false };
const ok = data => Response.json({ code: 200, data });

test('私聊路由区分列表、好友主页和无效 ID', () => {
  assert.deepEqual(readChat('#/chat'), { peerId: null });
  assert.deepEqual(readChat(chatUrl(peer.id)), { peerId: peer.id });
  for (const hash of ['#/chat/0', '#/chat/1/messages', '#/notifications', '#/user/8']) assert.equal(readChat(hash), null);
});

test('游客、非法 ID、矛盾游标不发起请求', async () => {
  let calls = 0;
  const client = createApi(() => calls++);
  for (const request of [client.conversations(''), client.chatMessages('', peer.id)]) {
    await assert.rejects(request, { status: 401 });
  }
  for (const request of [client.chatMessages('t', '../2'), client.chatMessages('t', peer.id, { beforeId: '5', afterId: '6' })]) await assert.rejects(request, { status: 400 });
  assert.equal(calls, 0);
});

test('会话及双向消息游标保留长 ID，所有请求携带 Bearer', async () => {
  const urls = [];
  const client = createApi((url, options) => {
    urls.push(url);
    assert.equal(options.headers.Authorization, 'Bearer token');
    assert.equal(options.method, 'GET');
    if (url.includes('/conversations')) return ok({
      items: [{ peer, isTop: false, conversationId: '21', unreadCount: 3, lastMessage: item }], hasMore: true, nextCursor: item.id,
    });
    return ok(history);
  });
  await client.conversations('token', '9007199254740996');
  await client.chatMessages('token', peer.id);
  await client.chatMessages('token', peer.id, { beforeId: '9007199254740996' });
  await client.chatMessages('token', peer.id, { afterId: '9007199254740994' });
  assert.deepEqual(urls, [
    root + '/conversations?size=20&cursor=9007199254740996',
    path + '/messages?size=30', path + '/messages?size=30&beforeId=9007199254740996',
    path + '/messages?size=30&afterId=9007199254740994',
  ]);
});

test('历史页、提交回执和增量消息按主键去重并升序合并', () => {
  const older = { ...item, id: '9' };
  const later = { ...item, id: '9007199254740996' };
  assert.deepEqual(mergeMessages([item, later], [older, item]), [older, item, later]);
});

test('允许空会话和只读历史，拒绝串号、重复消息和未前进游标', async () => {
  const client = data => createApi(() => ok(data));
  const locked = { ...history, canSend: false, conversationId: null, items: [] };
  assert.deepEqual(await client(locked).chatMessages('t', peer.id), locked);
  for (const changed of [{ peer: { ...peer, id: '7' } }, { items: [item, item] },
    { items: [], hasMore: true }, { conversationId: '22' }]) {
    await assert.rejects(client({ ...history, ...changed }).chatMessages('t', peer.id), /聊天记录/);
  }
  await assert.rejects(client(history).chatMessages('t', peer.id, { afterId: item.id }), /聊天记录/);
  await assert.rejects(client(history).chatMessages('t', peer.id, { beforeId: item.id }), /聊天记录/);
  await assert.rejects(client({ items: [{ peer, isTop: false, conversationId: '21', unreadCount: 0, lastMessage: item }], hasMore: true,
    nextCursor: item.id }).conversations('t', item.id), /会话列表/);
});


test('私聊总数、单会话查询和仅凭会话 ID 清空使用独立的登录接口', async () => {
  const calls = [];
  const client = createApi((url, options) => {
    assert.equal(options.headers.Authorization, 'Bearer token');
    calls.push([options.method, url]);
    return ok({ unreadCount: [5, 2, 0][calls.length - 1] });
  });
  assert.equal(await client.chatUnread('token'), 5);
  assert.equal(await client.conversationUnread('token', '21'), 2);
  assert.equal(await client.clearChatUnread('token', '21'), 0);
  await assert.rejects(client.chatUnread(''), { status: 401 });
  await assert.rejects(client.conversationUnread('token', '../2'), { status: 400 });
  await assert.rejects(client.clearChatUnread('token', '0'), { status: 400 });
  await assert.rejects(createApi(() => ok({ unreadCount: -1 })).chatUnread('t'), /未读数/);
  assert.deepEqual(calls, [
    ['GET', root + '/unread-count'],
    ['GET', root + '/conversations/21/unread-count'],
    ['PUT', root + '/conversations/21/read'],
  ]);
});

function fixture(t, fetchCount = async () => 0) {
  t.mock.method(api, 'chatUnread', fetchCount);
  const scope = effectScope();
  const token = ref('secret');
  const sockets = [];
  const errors = [];
  class MockSocket {
    static OPEN = 1;
    sent = [];
    constructor(url) { this.url = url; sockets.push(this); }
    open() { this.readyState = 1; this.onopen(); }
    send(text) { this.sent.push(JSON.parse(text)); }
    receive(frame) { this.onmessage({ data: JSON.stringify(frame) }); }
    close(code = 1000) { this.readyState = 3; this.onclose({ code }); }
    login() { this.open(); this.receive({ type: 'AUTH_OK', userId: '7' }); }
  }
  globalThis.window = Object.assign(new EventTarget(), { location: { protocol: 'https:', host: 'demo.local' } });
  const original = globalThis.WebSocket;
  globalThis.WebSocket = MockSocket;
  t.after(() => {
    scope.stop();
    delete globalThis.window;
    globalThis.WebSocket = original;
  });
  const chat = scope.run(() => useChatSocket(token, ref({ id: '7' }), message => errors.push(message)));
  const events = [];
  chat.subscribe(event => events.push(event));
  return { chat, token, sockets, ws: sockets[0], events, errors };
}

const incoming = { type: 'CHAT_MESSAGE', message: item };

test('首帧登录后接收消息，忽略其他账号的消息，退出即关闭', async t => {
  const { chat, token, ws, events } = fixture(t);
  assert.equal(ws.url, 'wss://demo.local' + root + '/ws');
  await assert.rejects(chat.sendMessage(peer.id, 'hi', 'abc'), /断开/);
  ws.login();
  assert.deepEqual(ws.sent, [{ type: 'AUTH', token: 'secret' }]);
  ws.receive(incoming);
  ws.receive({ ...incoming, message: { ...item, receiverId: '12' } });
  await nextTick();
  assert.equal(chat.connected.value, true);
  assert.equal(events.length, 1);
  assert.equal(events[0].peerId, peer.id);
  token.value = '';
  await nextTick();
  ws.receive(incoming);
  assert.equal(ws.readyState, 3);
  assert.equal(chat.connected.value, false);
  assert.equal(events.length, 1);
});

test('发送失败重试沿用 clientMsgId，回执校验请求、双方和消息标识', async t => {
  const { chat, ws, events } = fixture(t);
  ws.login();
  const key = newMessageId();
  for (const body of ['  ', '😀'.repeat(2001)]) {
    await assert.rejects(chat.sendMessage(peer.id, body, key), { status: 400 });
  }
  assert.equal(ws.sent.length, 1);
  const send = () => chat.sendMessage(peer.id, ' 你好 ', key);
  const first = send();
  const request = ws.sent.at(-1);
  assert.equal(request.type, 'CHAT_SEND');
  assert.deepEqual(request.message, { receiverId: peer.id, content: '你好', type: 1, clientMsgId: key });
  ws.receive({ type: 'ERROR', requestId: request.requestId, code: 503, msg: '稍后重试' });
  await assert.rejects(first, { status: 503 });
  const second = send();
  const { requestId, message } = ws.sent.at(-1);
  assert.notEqual(requestId, request.requestId);
  assert.deepEqual(message, request.message);
  const ack = { type: 'CHAT_ACK', requestId, message: { ...item, ...message, senderId: '7' } };
  ws.receive({ ...ack, requestId: request.requestId });
  ws.receive({ ...ack, message: { ...ack.message, clientMsgId: 'wrong' } });
  ws.receive({ ...ack, message: { ...ack.message, receiverId: '11' } });
  ws.receive(ack);
  ws.receive(ack);
  assert.deepEqual(await second, ack.message);
  assert.equal(events.length, 1);
});

test('合并重复消息的未读查询，忽略过期结果，同账号清空和退出均刷新角标', async t => {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
  const pending = [];
  const { chat, token, ws, events } = fixture(t, () => new Promise(resolve => pending.push(resolve)));
  ws.login();
  t.mock.timers.tick(80);
  ws.receive(incoming);
  ws.receive(incoming);
  t.mock.timers.tick(80);
  assert.equal(pending.length, 2);
  pending[1](6);
  await nextTick();
  pending[0](1);
  await nextTick();
  assert.equal(chat.unread.value, 6);
  ws.receive({ type: 'CHAT_UNREAD_CHANGED', conversationId: '21' });
  t.mock.timers.tick(80);
  pending[2](3);
  await nextTick();
  assert.equal(chat.unread.value, 3);
  assert.equal(events.at(-1).conversationId, '21');
  token.value = '';
  await nextTick();
  assert.equal(chat.unread.value, 0);
});

test('收取消息和窗口恢复焦点不向服务端发额外 WebSocket 帧', t => {
  const { chat, ws, events } = fixture(t);
  ws.login();
  ws.receive(incoming);
  window.dispatchEvent(new Event('focus'));
  assert.equal(chat.revision.value, 2);
  assert.deepEqual(events.map(event => event.message), [item]);
  assert.deepEqual(ws.sent.map(frame => frame.type), ['AUTH']);
});

test('回执超时不自动重发，正常 PONG 保持连接', async t => {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
  const { chat, ws, sockets } = fixture(t);
  ws.login();
  const pending = chat.sendMessage(peer.id, 'hello', 'test');
  t.mock.timers.tick(12000);
  await assert.rejects(pending, /超时/);
  t.mock.timers.tick(8000);
  ws.receive({ type: 'PONG' });
  t.mock.timers.tick(10000);
  assert.equal(chat.connected.value, true);
  assert.equal(sockets.length, 1);
  assert.deepEqual(ws.sent.map(frame => frame.type), ['AUTH', 'CHAT_SEND', 'PING']);
});

test('断线取消待处理请求，重连触发补拉，心跳超时重建连接，鉴权失败停止重试', async t => {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
  const { chat, ws, sockets, errors } = fixture(t);
  ws.login();
  const pending = chat.sendMessage(peer.id, 'hello', 'test');
  ws.close(1006);
  await assert.rejects(pending, /断开/);
  t.mock.timers.tick(1000);
  sockets[1].login();
  assert.equal(chat.revision.value, 2);
  t.mock.timers.tick(20000);
  assert.deepEqual(sockets[1].sent.at(-1), { type: 'PING' });
  t.mock.timers.tick(10000);
  assert.equal(chat.connected.value, false);
  t.mock.timers.tick(1000);
  sockets[2].close(4401);
  assert.equal(errors.length, 1);
  t.mock.timers.tick(60000);
  assert.equal(sockets.length, 3);
});
