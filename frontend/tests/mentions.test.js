import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { commentParts, editDraft, insertMention, validMentions } from '../src/mentions.js';

const empty = { text: '', mentions: [] };
const user = { id: '9007199254740993', nickname: '小明', avatarUrl: null, isVerified: true };
const ok = data => Response.json({ code: 200, data });

test('从光标插入提及，按 ID 区分同名用户，手打文本不生成链接', () => {
  const first = insertMention({ text: '开头@小明', mentions: [] }, 2, 2, user);
  const draft = insertMention(first, 6, 6, { ...user, id: '8' });
  assert.deepEqual(commentParts(draft.text, draft.mentions), [
    { text: '开头' }, { text: '@小明', userId: user.id }, { text: ' ' },
    { text: '@小明', userId: '8' }, { text: ' @小明' },
  ]);
  const edited = editDraft(draft, '开头@小明 @小明', 2, 6);
  assert.deepEqual(edited.mentions, [{ userId: '8', nickname: '小明', start: 2, end: 5 }]);
});

test('在提及前插入表情和换行平移位置，覆盖提及即解绑', () => {
  const first = insertMention({ text: '@小', mentions: [] }, 0, 2, user);
  const next = editDraft(first, '😀\n' + first.text, 0, 0);
  assert.deepEqual(next.mentions, [{ userId: user.id, nickname: '小明', start: 3, end: 6 }]);
  assert.deepEqual(editDraft(next, '😀\n@小 ', 5, 6).mentions, []);
  assert.deepEqual(editDraft(next, next.text, 3, 6).mentions, []);
  assert.deepEqual(editDraft(next, next.text + '你好', 7, 7).mentions, next.mentions);
});

test('最多选择五个不同用户，同一用户可在多处提及，删除后释放名额', () => {
  let draft = empty;
  for (let id = 1; id <= 5; id++) {
    draft = insertMention(draft, draft.text.length, draft.text.length, { ...user, id: String(id) });
  }
  assert.equal(insertMention(draft, 0, 0, user), null);
  assert.equal(insertMention(draft, 0, 0, { ...user, id: '1' }).mentions.length, 6);
  const edited = editDraft(draft, draft.text.slice(4), 0, 4);
  assert.equal(insertMention(edited, 0, 0, user).mentions.length, 5);
});

test('旧评论、非法 ID、错位、重叠和昵称不匹配的提及回退为纯文本', () => {
  const text = '@小明<script>';
  const item = { userId: '7', nickname: '小明', start: 0, end: 3 };
  for (const mentions of [null, undefined, [], [item, item], [{ ...item, end: -8 }],
    [{ ...item, userId: '../8' }], [{ ...item, start: 1 }], [{ ...item, nickname: '小王' }]]) {
    assert.deepEqual(commentParts(text, mentions), [{ text }]);
  }
  assert.equal(validMentions(text, [item]), true);
});

test('互关列表仅传页大小与可选游标，携带登录凭证', async () => {
  const requests = [];
  const client = createApi((url, options) => {
    requests.push([url, options.method, options.headers.Authorization]);
    return ok({ items: [user], hasMore: false, nextCursor: null });
  });
  await assert.rejects(client.mutualFollows(''), { status: 401 });
  await client.mutualFollows('session');
  assert.deepEqual((await client.mutualFollows('session', '123')).items, [user]);
  const path = '/knowledge/compilation/user/mutual-follows?size=10';
  assert.deepEqual(requests, [
    [path, 'GET', 'Bearer session'],
    [path + '&cursor=123', 'GET', 'Bearer session'],
  ]);
});

test('互关好友的安全整数 ID 转为字符串，拒绝精度丢失和原地翻页', async () => {
  const client = createApi(() => ok({ items: [{ ...user, id: 7 }], hasMore: false }));
  assert.equal((await client.mutualFollows('session')).items[0].id, '7');
  for (const page of [
    { items: [user], hasMore: true, nextCursor: '1' },
    { items: [{ ...user, id: Number.MAX_SAFE_INTEGER + 1 }], hasMore: false },
  ]) {
    await assert.rejects(createApi(() => ok(page)).mutualFollows('session', '1'), /互关列表/);
  }
});

test('评论和回复按去空白后的 UTF-16 位置提交，不携带昵称，保留响应快照', async () => {
  const draft = insertMention({ text: '  😀@小', mentions: [] }, 4, 6, user);
  const payload = { userId: user.id, start: 2, end: 5 };
  for (const parent of [null, { id: '3', articleId: '42' }]) {
    let sent;
    const client = createApi((url, options) => {
      sent = JSON.parse(options.body);
      return ok({ commentCount: 2, comment: {
        ...sent, articleId: '42', id: '5', authorId: '7', authorNickname: '林舟',
        createdAt: '2026-12-30T10:00:00Z', replyCount: 0, rootCommentId: sent.parentCommentId,
        replyToUserId: '8', replyToNickname: '小王', mentions: [{ ...payload, nickname: '小明' }],
      } });
    });
    const result = await client.postComment('session', '42', draft.text, parent, draft.mentions);
    assert.deepEqual(sent, { content: '😀@小明', parentCommentId: parent?.id ?? null, mentions: [payload] });
    assert.equal(result.comment.mentions[0].nickname, '小明');
  }
});

test('位置失效时阻止提交，互关校验失败时保留服务端提示', async () => {
  let calls = 0;
  const client = createApi(() => {
    calls++;
    return Response.json({ code: 400, msg: '已不再互关' }, { status: 400 });
  });
  const draft = insertMention(empty, 0, 0, user);
  await assert.rejects(client.postComment('session', '42', '错位', null, draft.mentions), /提及信息/);
  await assert.rejects(client.postComment('session', '42', draft.text, null, draft.mentions), /已不再互关/);
  assert.equal(calls, 1);
});
