import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';

const id = '9007199254740993';
const state = { articleId: id, liked: false, favorited: true, likeCount: 0, favoriteCount: 10 };

test('查询、点赞、收藏及取消均带凭证，使用响应中的最新状态和计数', async () => {
  const requests = [];
  const api = createApi(async (url, { method, headers, body }) => {
    assert.equal(headers.Authorization, 'Bearer session');
    assert.equal(body, undefined);
    requests.push(method + ' ' + url);
    const enabled = method === 'PUT';
    const data = url.endsWith('/like') ? { articleId: id, liked: enabled, likeCount: enabled ? 8 : 0 }
      : url.endsWith('/favorite') ? { articleId: id, favorited: enabled, favoriteCount: enabled ? 10 : 9 } : state;
    return Response.json({ code: 200, data });
  });
  assert.deepEqual(await api.articleReactions('session', id), state);
  assert.equal((await api.setArticleLike('session', id, true)).likeCount, 8);
  assert.equal((await api.setArticleLike('session', id, false)).liked, false);
  assert.equal((await api.setArticleFavorite('session', id, false)).favoriteCount, 9);
  assert.equal((await api.setArticleFavorite('session', id, true)).favorited, true);
  const path = '/knowledge/compilation/article/' + id;
  assert.deepEqual(requests, ['GET ' + path + '/reactions', 'PUT ' + path + '/like',
    'DELETE ' + path + '/like', 'DELETE ' + path + '/favorite', 'PUT ' + path + '/favorite']);
});

test('游客、无效文章 ID 和非布尔操作不会发出请求，过期会话返回 401', async () => {
  let calls = 0;
  const api = createApi(async () => { calls++; return Response.json({ code: 401 }); });
  await assert.rejects(api.articleReactions('', id), { status: 401 });
  await assert.rejects(api.setArticleFavorite('', id, false), { status: 401 });
  await assert.rejects(api.setArticleLike('token', '0', true), { status: 400 });
  await assert.rejects(api.setArticleLike('token', id, 'false'), { status: 400 });
  assert.equal(calls, 0);
  await assert.rejects(api.setArticleLike('token', id, true), { status: 401 });
  assert.equal(calls, 1);
});

test('拒绝其他文章、无效计数、缺失字段或与请求不符的操作结果', async () => {
  for (const change of [{ articleId: '1' }, { likeCount: -1 }, { favoriteCount: '0' },
    { liked: undefined }, { favorited: false }]) {
    const api = createApi(async () => Response.json({ code: 200, data: { ...state, ...change } }));
    if ('liked' in change || 'likeCount' in change) {
      await assert.rejects(api.setArticleLike('session', id, false), /状态异常/);
    } else {
      await assert.rejects(api.setArticleFavorite('session', id, true), /状态异常/);
    }
  }
});

test('首次查询仍要求同时返回点赞和收藏状态及计数', async () => {
  for (const field of ['liked', 'likeCount', 'favorited', 'favoriteCount']) {
    const api = createApi(async () => Response.json({ code: 200, data: { ...state, [field]: undefined } }));
    await assert.rejects(api.articleReactions('session', id), /状态异常/);
  }
});
