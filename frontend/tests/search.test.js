import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';

test('用户搜索通过网关发送编码后的昵称和页码，保留字符串 ID', async () => {
  const data = {
    items: [{ id: '9007199254740993', nickname: '知集 & Vue' }],
    hasMore: true,
  };
  const api = createApi(async (url, options) => {
    const request = new URL(url, 'http://localhost');
    assert.equal(request.pathname, '/knowledge/compilation/search/users');
    assert.deepEqual(Object.fromEntries(request.searchParams), {
      keyword: '知集 & Vue',
      page: '2',
      size: '20',
    });
    assert.equal(options.method, 'GET');
    assert.equal(options.headers.Authorization, undefined);
    return new Response(JSON.stringify({ code: 200, data }));
  });
  assert.deepEqual(await api.searchUsers('知集 & Vue', 2, 20), data);
});

test('缺少分页数据的响应作为接口错误处理', async () => {
  const api = createApi(async () => new Response(JSON.stringify({ code: 200, data: { items: [] } })));
  await assert.rejects(api.searchUsers('知集', 1, 20), /未返回有效的搜索结果/);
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
