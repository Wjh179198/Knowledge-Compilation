import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';

const articleId = '9007199254740993';
const commentId = '9007199254740995';
const path = '/knowledge/compilation/article/' + articleId;
const result = { articleId, commentId, commentCount: 0 };

test('删除文章和评论使用独立路径，保留长 ID，只携带登录凭证', async () => {
  const calls = [];
  const api = createApi(async (url, { method, headers, body }) => {
    calls.push([url, method, headers, body]);
    return Response.json({ code: 200, data: url === path ? { articleId } : result });
  });
  assert.deepEqual(await api.deleteArticle('session', articleId), { articleId });
  assert.deepEqual(await api.deleteComment('session', articleId, commentId), result);
  assert.deepEqual(calls, [path, path + '/comments/' + commentId].map(url =>
    [url, 'DELETE', { Authorization: 'Bearer session' }, undefined]));
});

test('未登录或 ID 不合法时不发送删除请求', async () => {
  let calls = 0;
  const api = createApi(() => calls++);
  await assert.rejects(api.deleteArticle('', articleId), { status: 401 });
  await assert.rejects(api.deleteComment('', articleId, commentId), { status: 401 });
  await assert.rejects(api.deleteArticle('token', '0'), { status: 400 });
  await assert.rejects(api.deleteComment('token', articleId, '../1'), { status: 400 });
  assert.equal(calls, 0);
});

test('拒绝删除目标不匹配或计数异常的响应', async () => {
  const mock = data => createApi(() => Response.json({ code: 200, data }));
  await assert.rejects(mock({ articleId: '2' }).deleteArticle('token', articleId), /无法确认/);
  for (const changes of [{ articleId: '2' }, { commentId: '1' }, { commentCount: -1 }, { commentCount: null }]) {
    await assert.rejects(mock({ ...result, ...changes }).deleteComment('token', articleId, commentId), /无法确认/);
  }
});

test('删除失败保留服务端状态和提示', async () => {
  for (const status of [401, 403, 404]) {
    const api = createApi(() => Response.json({ code: status, msg: '删除失败' }, { status }));
    const error = { status, message: '删除失败' };
    await assert.rejects(api.deleteArticle('token', articleId), error);
    await assert.rejects(api.deleteComment('token', articleId, commentId), error);
  }
});
