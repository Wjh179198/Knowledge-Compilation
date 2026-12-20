import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { profileUrl, readProfile } from '../src/profileRoute.js';

const id = '9007199254740993';
const token = 'test-token';
const result = data => Response.json({ code: 200, data });

test('主页和栏目可直接打开，长 ID 不丢失精度', () => {
  for (const section of ['articles', 'collections', 'activities', 'liked-articles', 'following', 'followers']) {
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

test('点赞文章继续使用页码', async () => {
  const data = { items: [{ id }], hasMore: false };
  const api = createApi(async (url, options) => {
    assert.equal(url, '/knowledge/compilation/user/' + id + '/liked-articles?page=2&size=20');
    assert.equal(options.headers.Authorization, 'Bearer ' + token);
    return result(data);
  });
  assert.deepEqual(await api.homeList(id, 'liked-articles', 2, token), data);
});

test('空栏目不发请求，错误数据和过期凭证不能显示成空列表', async () => {
  const api = createApi(async () => result({ items: [] }));
  for (const section of ['articles', 'collections']) {
    await assert.rejects(api.homeList(id, section, 1, token), /不支持/);
  }
  await assert.rejects(api.homeList(id, 'followers', null, token), /列表数据不完整/);
  await assert.rejects(api.userHome(id, token), /资料不完整/);
  const expired = createApi(async () => Response.json({ code: 401 }));
  await assert.rejects(expired.homeList(id, 'activities', null, token), { status: 401 });
});
