import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi, usesHomeCursor } from '../src/api.js';
import { profileUrl, readProfile } from '../src/profileRoute.js';

const id = '9007199254740993';
const token = 'test-token';
const result = data => Response.json({ code: 200, data });

test('主页和栏目可直接打开，长 ID 不丢失精度', () => {
  for (const section of ['articles', 'collections', 'history', 'activities', 'liked-articles', 'following', 'followers']) {
    assert.deepEqual(readProfile(profileUrl(id, section)), { id, section });
  }
  for (const hash of ['#', '#/user/0', '#/user/3/other', '#/user/../']) assert.equal(readProfile(hash), null);
});

test('主页使用登录态，允许关注数为零', async () => {
  const data = { id, nickname: '知集', followingCount: 0, followerCount: 4, articleCount: 2 };
  const api = createApi(async (url, options) => {
    assert.equal(url, '/knowledge/compilation/user/' + id + '/home');
    assert.equal(options.method, 'GET');
    assert.equal(options.headers.Authorization, 'Bearer ' + token);
    return result(data);
  });
  assert.deepEqual(await api.userHome(id, token), data);
});

test('关注、粉丝和动态首屏省略游标，重试原样携带游标，不传页码', async () => {
  for (const section of ['following', 'followers', 'activities']) {
    const urls = [];
    const api = createApi(async (url, options) => {
      urls.push(url);
      assert.equal(options.headers.Authorization, 'Bearer ' + token);
      if (urls.length === 1) return result({ items: [{ id: '8' }], nextCursor: id, hasMore: true });
      if (urls.length === 2) return Response.json({ code: 500, msg: '暂时不可用' });
      return result({ items: [{ id: '9' }], nextCursor: null, hasMore: false });
    });
    const first = await api.homeList(id, section, null, token);
    await assert.rejects(api.homeList(id, section, first.nextCursor, token), /暂时不可用/);
    const last = await api.homeList(id, section, first.nextCursor, token);
    assert.equal(last.hasMore, false);
    const path = '/knowledge/compilation/user/' + id + '/' + section;
    const next = path + '?cursor=' + id + '&size=20';
    assert.deepEqual(urls, [path + '?size=20', next, next]);
  }
});

test('还有数据时拒绝缺失、非字符串和未向前推进的游标', async () => {
  for (const nextCursor of [undefined, null, 1, '', 'bad', id, '9007199254740994']) {
    const api = createApi(async () => result({ items: [{ id: '8' }], hasMore: true, nextCursor }));
    await assert.rejects(api.homeList(id, 'followers', id, token), /游标无效/);
  }
});

const card = { id, title: '文章', authorId: '2', publishedAt: '2026-12-19T10:30:00Z',
  likeCount: 1, favoriteCount: 0, commentCount: 3 };

test('浏览历史只用登录凭证确定用户，保留文章 ID 和游标精度', async () => {
  const requests = [];
  const item = { ...card, viewedAt: '2026-12-21T12:00:00Z' };
  const cursor = '1797854400000:' + id;
  const api = createApi(async (url, options) => {
    assert.equal(options.headers.Authorization, 'Bearer ' + token);
    assert.equal(options.body, undefined);
    requests.push([options.method, url]);
    return result(options.method === 'GET' ? { items: [item], hasMore: false, nextCursor: null } : { articleId: id });
  });
  assert.deepEqual((await api.homeList('7', 'history', cursor, token)).items, [item]);
  await api.removeHistory(token, id);
  await api.clearHistory(token);
  const path = '/knowledge/compilation/article/history';
  assert.deepEqual(requests, [
    ['GET', path + '?cursor=' + encodeURIComponent(cursor) + '&size=20'],
    ['DELETE', path + '/' + id], ['DELETE', path],
  ]);
});

test('浏览历史拒绝游客、错误文章 ID、缺失浏览时间及重复游标', async () => {
  const data = { items: [card], hasMore: true, nextCursor: '123:4' };
  const api = createApi(async () => result(data));
  await assert.rejects(api.removeHistory('', id), { status: 401 });
  await assert.rejects(api.clearHistory(''), { status: 401 });
  await assert.rejects(api.removeHistory(token, ''), { status: 400 });
  await assert.rejects(api.removeHistory(token, id), /确认浏览记录/);
  await assert.rejects(api.homeList(id, 'history', null, token), /浏览时间/);
  data.items = [{ ...card, viewedAt: card.publishedAt }];
  await assert.rejects(api.homeList(id, 'history', '123:4', token), /游标/);
});

for (const section of ['liked-articles', 'collections']) {
  test(section + ' 仅需文章发布时间，允许不同作者，重试保留游标', async () => {
    const urls = [];
    const cursor = '1797755400000:9007199254740995';
    const api = createApi(async (url, options) => {
      urls.push(url);
      assert.equal(options.method, 'GET');
      assert.equal(options.headers.Authorization, 'Bearer ' + token);
      if (urls.length === 1) return result({ items: [card], hasMore: true, nextCursor: cursor });
      if (urls.length === 2) return Response.json({ code: 503, msg: '重试' });
      return result({ items: [], hasMore: false, nextCursor: null });
    });
    await assert.rejects(api.homeList(id, section, null, ''), { status: 401 });
    const first = await api.homeList(id, section, null, token);
    assert.deepEqual(first.items, [card]);
    await assert.rejects(api.homeList(id, section, first.nextCursor, token), /重试/);
    assert.equal((await api.homeList(id, section, first.nextCursor, token)).hasMore, false);
    const path = '/knowledge/compilation/article/' + id + '/' + section;
    const next = path + '?cursor=' + encodeURIComponent(cursor) + '&size=20';
    assert.deepEqual(urls, [path + '?size=20', next, next]);
  });

  test(section + ' 拒绝缺少发布时间的文章和重复游标', async () => {
    const data = { items: [{ ...card, publishedAt: undefined }], hasMore: true, nextCursor: '123:4' };
    const api = createApi(async () => result(data));
    await assert.rejects(api.homeList(id, section, null, token), /列表数据不完整/);
    data.items = [card];
    await assert.rejects(api.homeList(id, section, data.nextCursor, token), /游标无效/);
  });
}

test('主页文章按作者查询，保留长 ID 和时间游标，重试不跳页', async () => {
  assert.equal(usesHomeCursor('articles'), true);
  const cursor = '1797755400000:9007199254740995';
  const article = { id: '9007199254740995', authorId: id, title: '文章', publishedAt: '2026-12-20T08:30:00Z' };
  const urls = [];
  const api = createApi(async (url, options) => {
    urls.push(url);
    assert.equal(options.method, 'GET');
    assert.equal(options.headers.Authorization, 'Bearer ' + token);
    if (urls.length === 1) return result({ items: [article], hasMore: true, nextCursor: cursor });
    if (urls.length === 2) return Response.json({ code: 503, msg: '稍后重试' });
    return result({ items: [], hasMore: false, nextCursor: null });
  });
  const first = await api.homeList(id, 'articles', null, token);
  assert.deepEqual(first.items, [article]);
  await assert.rejects(api.homeList(id, 'articles', first.nextCursor, token), /稍后重试/);
  const last = await api.homeList(id, 'articles', first.nextCursor, token);
  assert.equal(last.hasMore, false);
  const path = '/knowledge/compilation/article/author/' + id;
  const next = path + '?cursor=' + encodeURIComponent(cursor) + '&size=20';
  assert.deepEqual(urls, [path + '?size=20', next, next]);
});

test('主页文章拒绝游客、错误的作者和重复游标', async () => {
  const guest = createApi(() => assert.fail('不应发送请求'));
  await assert.rejects(guest.homeList(id, 'articles', null, ''), { status: 401 });
  const data = { items: [{ id: '4', authorId: '5', title: '标题', publishedAt: '2026-12-20T08:30:00Z' }],
    hasMore: true, nextCursor: '1000:4' };
  const api = createApi(async () => result(data));
  await assert.rejects(api.homeList(id, 'articles', null, token), /作者/);
  await assert.rejects(api.homeList('5', 'articles', data.nextCursor, token), /游标无效/);
});

test('不支持的栏目、错误数据和过期凭证不能显示成空列表', async () => {
  const api = createApi(async () => result({ items: [] }));
  await assert.rejects(api.homeList(id, 'unknown', null, token), /不支持/);
  await assert.rejects(api.homeList(id, 'followers', null, token), /列表数据不完整/);
  await assert.rejects(api.userHome(id, token), /资料不完整/);
  const expired = createApi(async () => Response.json({ code: 401 }));
  await assert.rejects(expired.homeList(id, 'activities', null, token), { status: 401 });
});
