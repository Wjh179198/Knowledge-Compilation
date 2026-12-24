import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';

const article = {
  id: '9007199254740993', authorId: '42', title: '关注文章',
  publishedAt: '2026-12-20T08:30:00Z', coverImagePath: null,
};

test('关注文章首屏省略游标，下一页保留完整游标和长 ID', async () => {
  const cursor = '1797755400000:9007199254740993+/=';
  const pages = [
    { items: [article], hasMore: true, nextCursor: cursor },
    { items: [], hasMore: false, nextCursor: null },
  ];
  let index = 0;
  const api = createApi(async (url, options) => {
    const request = new URL(url, 'http://localhost');
    assert.equal(request.pathname, '/knowledge/compilation/article/feed');
    assert.deepEqual(Object.fromEntries(request.searchParams), index ? { size: '20', cursor } : { size: '20' });
    assert.equal(options.method, 'POST');
    assert.equal(options.headers.Authorization, 'Bearer session');
    assert.equal(options.body, undefined);
    return Response.json({ code: 200, data: pages[index++] });
  });
  const first = await api.followingFeed('session');
  assert.deepEqual(first, pages[0]);
  assert.deepEqual(await api.followingFeed('session', first.nextCursor), pages[1]);
});

test('关注文章拦截游客和失效会话', async () => {
  const guest = createApi(() => assert.fail('游客不应发请求'));
  await assert.rejects(guest.followingFeed(''), { status: 401 });
  const expired = createApi(async () => Response.json({ code: 401, msg: '凭证失效' }));
  await assert.rejects(expired.followingFeed('expired'), { status: 401 });
});

test('关注文章允许候选文章全部缺失时继续翻页', async () => {
  const data = { items: [], hasMore: true, nextCursor: '1000:103' };
  const api = createApi(async () => Response.json({ code: 200, data }));
  assert.deepEqual(await api.followingFeed('session', '1000:104'), data);
});

test('关注文章拒绝无效或重复游标', async () => {
  for (const nextCursor of [null, '', 123, 'old']) {
    const items = [article];
    const api = createApi(async () => Response.json({ code: 200, data: { items, hasMore: true, nextCursor } }));
    await assert.rejects(api.followingFeed('session', 'old'), /游标无效/);
  }
});
