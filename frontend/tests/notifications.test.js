import test from 'node:test';
import assert from 'node:assert/strict';
import { effectScope, nextTick, ref } from 'vue';
import { api, createApi } from '../src/api.js';
import { consumeNotifications, useNotifications } from '../src/notifications.js';

const base = '/knowledge/compilation/user/notifications';
const id = '9007199254740993';
const item = {
  id, actorUserId: '42', articleId: '32', notificationType: 6, readAt: null,
  createdAt: '2026-12-20T08:30:00Z', contentExcerptSnapshot: '评论',
};
const ok = data => Response.json({ code: 200, data });

test('通知列表保留长 ID 与完整游标，已读操作只传通知主键', async () => {
  const requests = [];
  const client = createApi(async (url, options) => {
    assert.equal(options.headers.Authorization, 'Bearer session');
    assert.equal(options.body, undefined);
    requests.push([options.method, url]);
    if (url.includes('?')) return ok({ items: [item], hasMore: true, nextCursor: '1000:' + id });
    return ok({ unreadCount: 2 });
  });
  const first = await client.notifications('session');
  assert.equal(first.items[0].id, id);
  await client.notifications('session', '2000:' + id);
  assert.equal((await client.unreadNotifications('session')).unreadCount, 2);
  await client.readNotification('session', id);
  await client.readAllNotifications('session');
  assert.deepEqual(requests, [
    ['GET', base + '?size=20'], ['GET', base + '?size=20&cursor=2000%3A' + id],
    ['GET', base + '/unread-count'], ['PUT', base + '/' + id + '/read'], ['PUT', base + '/read-all'],
  ]);
});

test('游客不会发起任何消息请求，拒绝非法通知 ID', async () => {
  let calls = 0;
  const client = createApi(() => { calls++; });
  for (const request of [client.notifications(''), client.unreadNotifications(''), client.readNotification('', id),
    client.readAllNotifications(''), client.notificationStream('')]) {
    await assert.rejects(request, { status: 401 });
  }
  await assert.rejects(client.readNotification('session', '../read-all'), { status: 400 });
  assert.equal(calls, 0);
});

test('拒绝原地翻页、非法类型、负未读数和过期会话', async () => {
  const client = createApi(() => ok({ items: [item], hasMore: true, nextCursor: 'same', unreadCount: -1 }));
  await assert.rejects(client.notifications('token', 'same'), /列表/);
  await assert.rejects(client.unreadNotifications('token'), /未读/);
  const invalid = createApi(() => ok({ items: [{ ...item, notificationType: 8 }], hasMore: false }));
  await assert.rejects(invalid.notifications('token'), /列表/);
  const expired = createApi(() => Response.json({ code: 401 }, { status: 401 }));
  await assert.rejects(expired.notificationStream('token'), { status: 401 });
  await assert.rejects(expired.notifications('token'), { status: 401 });
});

test('评论提及通知保留文章跳转目标和摘要', async () => {
  const mention = { ...item, notificationType: 7, contentExcerptSnapshot: '看看 @小明' };
  const client = createApi(() => ok({ items: [mention], hasMore: false, nextCursor: null }));
  assert.deepEqual((await client.notifications('token')).items, [mention]);
});

test('SSE 通过请求头认证，支持 UTF-8 跨块、心跳、多行与连续事件', async () => {
  const controller = new AbortController();
  const bytes = new TextEncoder().encode(': ping\r\n\r\nevent: notification\r\ndata: {"type":"NOTIFICATION",\r\n' +
    'data: "message":"评论","unreadCount":3}\r\n\r\ndata: bad\n\ndata: {"type":"NOTIFICATION","unreadCount":0}\n\n');
  const client = createApi((url, options) => {
    assert.equal(url, base + '/stream');
    assert.equal(options.headers.Authorization, 'Bearer token');
    assert.equal(options.headers.Accept, 'text/event-stream');
    assert.equal(options.signal, controller.signal);
    return new Response(new ReadableStream({ start(stream) {
      for (const byte of bytes) stream.enqueue(Uint8Array.of(byte));
      stream.close();
    } }), { headers: { 'Content-Type': 'text/event-stream;charset=utf-8' } });
  });
  const events = [];
  await consumeNotifications(await client.notificationStream('token', controller.signal), event => events.push(event));
  assert.equal(events[0].message, '评论');
  assert.deepEqual(events.map(event => event.unreadCount), [3, 0]);
});

test('新通知优先于较早发出的未读查询，退出时关闭连接并清空数量', async t => {
  globalThis.window = new EventTarget();
  const scope = effectScope();
  t.after(() => { scope.stop(); delete globalThis.window; });
  let stream, signal, resolveCount;
  const token = ref('session');
  t.mock.method(api, 'notificationStream', async (_, s) => {
    signal = s;
    return new ReadableStream({ start(c) { stream = c; } });
  });
  t.mock.method(api, 'unreadNotifications', () => new Promise(resolve => { resolveCount = resolve; }));
  const state = scope.run(() => useNotifications(token, assert.fail));
  await nextTick();
  stream.enqueue(new TextEncoder().encode('data: {"type":"NOTIFICATION","unreadCount":5}\n\n'));
  await nextTick();
  resolveCount({ unreadCount: 1 });
  await nextTick();
  assert.equal(state.unread.value, 5);
  const before = state.revision.value;
  for (const [action, notificationId, unreadCount] of [['READ', id, 4], ['READ_ALL', null, 0]]) {
    const data = { type: 'NOTIFICATION', action, notificationId, unreadCount };
    stream.enqueue(new TextEncoder().encode('data: ' + JSON.stringify(data) + '\n\n'));
    await nextTick();
    assert.equal(state.unread.value, unreadCount);
    assert.equal(state.revision.value, before);
    assert.deepEqual(state.lastRead.value, data);
  }
  token.value = '';
  await nextTick();
  assert.equal(state.unread.value, 0);
  assert.equal(state.lastRead.value, null);
  assert.equal(signal.aborted, true);
  stream.close();
});
