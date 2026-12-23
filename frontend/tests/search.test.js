import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { highlightText } from '../src/searchHighlight.js';

test('用户搜索通过网关发送编码后的昵称和页码，保留字符串 ID', async () => {
  const data = {
    items: [{ id: '9007199254740993', nickname: '知集 & Vue' }],
    hasMore: true,
  };
  const api = createApi(async (url, options) => {
    const request = new URL(url, 'http://localhost');
    assert.equal(request.pathname, '/knowledge/compilation/user/search');
    assert.deepEqual(Object.fromEntries(request.searchParams), {
      keyword: '知集 & Vue',
      page: '2',
      size: '20',
    });
    assert.equal(options.method, 'POST');
    assert.equal(options.headers.Authorization, 'Bearer session-token');
    return new Response(JSON.stringify({ code: 200, data }));
  });
  assert.deepEqual(await api.searchUsers('知集 & Vue', 2, 20, 'session-token'), data);
});

test('昵称高亮匹配多个词，保留原来的大小写和文本', () => {
  assert.deepEqual(highlightText('知集 Vue vUE', ' vue  知集 '), [
    { text: '知集', highlighted: true },
    { text: ' ', highlighted: false },
    { text: 'Vue', highlighted: true },
    { text: ' ', highlighted: false },
    { text: 'vUE', highlighted: true },
  ]);
});

test('昵称高亮按原样匹配标点并保留完整昵称', () => {
  assert.deepEqual(highlightText('<b>C++</b>', 'C++'), [
    { text: '<b>', highlighted: false },
    { text: 'C++', highlighted: true },
    { text: '</b>', highlighted: false },
  ]);
  assert.deepEqual(highlightText('知集用户', '未命中'), [
    { text: '知集用户', highlighted: false },
  ]);
});

test('缺少分页数据的响应作为接口错误处理', async () => {
  const api = createApi(async () => new Response(JSON.stringify({ code: 200, data: { items: [] } })));
  await assert.rejects(api.searchUsers('知集', 1, 20, 'session-token'), /未返回有效的搜索结果/);
});

test('登录后搜索发送 Bearer token 并读取相对于当前用户的关系', async () => {
  const api = createApi(async (_, options) => {
    assert.equal(options.headers.Authorization, 'Bearer session-token');
    return Response.json({
      code: 200,
      data: { items: [{ id: '2', relationship: 'FOLLOWING' }], hasMore: false },
    });
  });
  const { items } = await api.searchUsers('知集', 1, 20, 'session-token');
  assert.equal(items[0].relationship, 'FOLLOWING');
});

test('关注与取关使用目标用户 ID 并读取服务端确认的关系和粉丝数', async () => {
  const targetId = '9007199254740993';
  const methods = [];
  const api = createApi(async (url, options) => {
    assert.equal(url, `/knowledge/compilation/user/${targetId}/follow`);
    assert.equal(options.headers.Authorization, 'Bearer session-token');
    assert.equal(options.body, undefined);
    methods.push(options.method);
    const data = options.method === 'PUT'
      ? { relationship: 'MUTUAL', followerCount: 11 }
      : { relationship: 'NOT_FOLLOWING', followerCount: 10 };
    return Response.json({ code: 200, data });
  });

  assert.deepEqual(await api.setUserFollow('session-token', targetId, true),
    { relationship: 'MUTUAL', followerCount: 11 });
  assert.deepEqual(await api.setUserFollow('session-token', targetId, false),
    { relationship: 'NOT_FOLLOWING', followerCount: 10 });
  assert.deepEqual(methods, ['PUT', 'DELETE']);
});

test('关注接口缺少确认状态时拒绝更新结果', async () => {
  const api = createApi(async () => Response.json({ code: 200, data: null }));
  await assert.rejects(api.setUserFollow('session-token', '2', true), /未返回有效的关注状态/);
});

test('从互关状态取关后保留对方单向关注的关系', async () => {
  const data = { relationship: 'FOLLOWER', followerCount: 10 };
  const api = createApi(async (_, options) => {
    assert.equal(options.method, 'DELETE');
    return Response.json({ code: 200, data });
  });
  assert.deepEqual(await api.setUserFollow('session-token', '2', false), data);
});

test('首页文章按页请求，不传关键词，游客也能访问', async () => {
  const data = { items: [{ id: '42', authorId: '7', title: '缓存', publishedAt: '2026-12-20T08:00:00Z' }], hasMore: true };
  for (const token of ['', 'session-token']) {
    const api = createApi(async (url, options) => {
      assert.equal(url, '/knowledge/compilation/article/list?page=2&size=20');
      assert.equal(options.method, 'POST');
      assert.equal(options.body, undefined);
      assert.equal(options.headers.Authorization, token ? 'Bearer session-token' : undefined);
      return Response.json({ code: 200, data });
    });
    assert.deepEqual(await api.listArticles(2, 20, token), data);
  }
});

test('游客搜索用户或文章时提示登录且不发送请求', async () => {
  const api = createApi(() => assert.fail('不应发送搜索请求'));
  await assert.rejects(api.searchUsers('知集', 1, 20), { status: 401 });
  await assert.rejects(api.searchArticles('缓存', 1, 20), { status: 401 });
});

test('文章搜索携带登录凭证并保留文章与作者的长 ID', async () => {
  const data = {
    items: [{ id: '9007199254740993', authorId: '9007199254740995', title: 'C++ & Vue',
      summary: null, articlePrefix: '正文', publishedAt: '2026-12-20T08:00:00Z' }],
    hasMore: true,
  };
  const api = createApi(async (url, options) => {
    const request = new URL(url, 'http://localhost');
    assert.equal(request.pathname, '/knowledge/compilation/article/search');
    assert.deepEqual(Object.fromEntries(request.searchParams), { keyword: 'C++ & Vue', page: '2', size: '20' });
    assert.equal(options.method, 'POST');
    assert.equal(options.body, undefined);
    assert.equal(options.headers.Authorization, 'Bearer session-token');
    return Response.json({ code: 200, data });
  });
  assert.deepEqual(await api.searchArticles('C++ & Vue', 2, 20, 'session-token'), data);
});

test('文章搜索区分空结果、错误数据和服务异常', async () => {
  const search = payload => createApi(async () => Response.json(payload)).searchArticles('缓存', 1, 20, 'session-token');
  const empty = { items: [], hasMore: false };
  assert.deepEqual(await search({ code: 200, data: empty }), empty);
  await assert.rejects(search({ code: 200, data: { items: [] } }), /文章搜索结果/);
  await assert.rejects(search({ code: 200, data: { ...empty, items: [{ id: 42 }] } }), /文章搜索结果/);
  await assert.rejects(search({ code: 503, msg: '搜索暂不可用' }), /搜索暂不可用/);
});
