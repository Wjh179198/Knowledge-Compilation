import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';

const articleId = '9007199254740993';
const path = '/knowledge/compilation/article/' + articleId + '/comments';
const root = {
  id: '9007199254741000', articleId, authorId: '7', authorNickname: '林舟',
  authorAvatarUrl: null, content: '测试', createdAt: '2026-12-20T08:30:00Z',
  parentCommentId: null, rootCommentId: null, replyCount: 1,
};
const reply = { ...root, id: '22', parentCommentId: root.id, rootCommentId: root.id,
  replyToUserId: '7', replyToNickname: '林舟', replyCount: 0 };
const ok = data => Response.json({ code: 200, data });

test('登录后分页读取评论与回复，长 ID 和游标原样传递', async () => {
  const urls = [];
  const api = createApi(async (url, options) => {
    urls.push(url);
    assert.equal(options.method, 'GET');
    assert.equal(options.headers.Authorization, 'Bearer session');
    return ok({ items: [urls.length === 1 ? root : reply], hasMore: false, nextCursor: null });
  });
  assert.deepEqual((await api.comments(articleId, null, null, 'session')).items, [root]);
  assert.deepEqual((await api.comments(articleId, root.id, '1:22', 'session')).items, [reply]);
  assert.deepEqual(urls, [path + '?size=20', path + '?size=20&rootCommentId=' + root.id + '&cursor=1%3A22']);
});

test('登录后评论首屏、翻页、展开回复及回复翻页均携带 Bearer Token', async () => {
  const headers = [];
  const api = createApi(async (url, options) => {
    headers.push(options.headers.Authorization);
    return ok({ items: [], hasMore: false, nextCursor: null });
  });
  for (const rootId of [null, root.id]) {
    await api.comments(articleId, rootId, null, 'session');
    await api.comments(articleId, rootId, '1000:9', 'session');
  }
  assert.deepEqual(headers, Array(4).fill('Bearer session'));
});

test('发布评论及回复时只发送正文和直接父评论 ID', async () => {
  const api = createApi(async (url, options) => {
    assert.equal(url, path);
    assert.equal(options.method, 'POST');
    assert.equal(options.headers.Authorization, 'Bearer token');
    const body = JSON.parse(options.body);
    const parent = body.parentCommentId;
    assert.deepEqual(body, { content: '测试', parentCommentId: parent });
    return ok({ comment: parent ? { ...reply, id: '25', parentCommentId: parent } : root, commentCount: 3 });
  });
  for (const parent of [null, root, reply]) {
    const data = await api.postComment('token', articleId, ' 测试\n', parent);
    assert.equal(data.comment.parentCommentId, parent?.id ?? null);
    assert.equal(data.commentCount, 3);
  }
});

test('未登录、空内容、超长和跨文章回复均不发请求', async () => {
  let calls = 0;
  const api = createApi(() => { calls++; });
  await assert.rejects(api.comments(articleId), { status: 401 });
  await assert.rejects(api.comments(articleId, root.id, null, ''), { status: 401 });
  await assert.rejects(api.postComment('', articleId, '测试'), { status: 401 });
  for (const text of [' \n ', '😀'.repeat(1001)]) {
    await assert.rejects(api.postComment('token', articleId, text), { status: 400 });
  }
  await assert.rejects(api.postComment('token', '2', '测试', root), { status: 400 });
  assert.equal(calls, 0);
});

test('拒绝重复游标、串文章、串楼及发布响应不完整', async () => {
  const api = createApi(() => ok({ items: [root], hasMore: true, nextCursor: 'same' }));
  await assert.rejects(api.comments(articleId, null, 'same', 'token'), /评论列表/);
  await assert.rejects(api.comments('1', null, null, 'token'), /评论列表/);
  await assert.rejects(api.comments(articleId, '10', null, 'token'), /评论列表/);
  await assert.rejects(api.postComment('token', articleId, '测试'), /发布结果/);
});

test('发布时的业务 401 触发登录失效处理', async () => {
  const api = createApi(() => Response.json({ code: 401, msg: '请重新登录' }));
  await assert.rejects(api.postComment('token', articleId, '测试'), { status: 401 });
});
