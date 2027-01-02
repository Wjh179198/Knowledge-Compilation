import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { articleBlocks, articleUrl, readArticleId } from '../src/article.js';

test('详情保留长 ID，游客通过网关获取全文', async () => {
  const id = '9007199254740993';
  assert.equal(readArticleId(articleUrl(id)), id);
  assert.equal(readArticleId('#/article/0'), null);
  assert.equal(readArticleId('#/article/42/extra'), null);
  const data = { id, authorId: '7', title: '标题', body: '全文', bodyImages: [], publishedAt: '2026-12-20T08:30:00Z' };
  const api = createApi(async (url, options) => {
    assert.equal(url, '/knowledge/compilation/article/' + id);
    assert.equal(options.method, 'GET');
    assert.equal(options.headers.Authorization, undefined);
    return Response.json({ code: 200, data });
  });
  assert.deepEqual(await api.articleDetail(id), data);
});

test('登录用户通过带凭证的详情请求记录历史，无独立写入请求', async () => {
  const requests = [];
  const api = createApi(async (url, options) => {
    requests.push([url, options.method, options.headers.Authorization]);
    return Response.json({ code: 200, data: {
      id: '42', authorId: '7', title: '标题', body: '全文', bodyImages: [], publishedAt: '2026-12-20T08:30:00Z',
    } });
  });
  await api.articleDetail('42', 'token');
  assert.deepEqual(requests, [['/knowledge/compilation/article/42', 'GET', 'Bearer token']]);
});

test('文首和文末插图、同一位置多图、空行和纯文本都按原顺序显示', () => {
  const image = (afterLine, sortOrder, imagePath) => ({ afterLine, sortOrder, imagePath });
  const blocks = articleBlocks('<b>正文</b>\r\n\n结尾', [
    image(3, 0, 'end'), image(0, 0, 'first'), image(2, 1, 'b'), image(2, 0, 'a'),
  ]);
  assert.deepEqual(blocks, [{ imagePath: 'first' }, { text: '<b>正文</b>\n' },
    { imagePath: 'a' }, { imagePath: 'b' }, { text: '结尾' }, { imagePath: 'end' }]);
});

test('详情区分文章不存在与响应不完整', async () => {
  const missing = createApi(async () => Response.json({ code: 404, msg: '文章不存在' }, { status: 404 }));
  await assert.rejects(missing.articleDetail('1'), { status: 404, message: '文章不存在' });
  const broken = createApi(async () => Response.json({ code: 200, data: {} }));
  await assert.rejects(broken.articleDetail('1'), /文章详情不完整/);
});
