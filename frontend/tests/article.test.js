import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { submitArticle } from '../src/article.js';

const draft = () => ({ title: ' 标题 ', summary: ' ', body: '第一行\r\n  第二行', images: [] });
const image = (name, afterLine) => ({ file: new File(['test'], name, { type: 'image/png' }), afterLine });
const response = data => new Response(JSON.stringify(data));

test('图片按行排列，同一行保持选择顺序，重试复用已上传地址', async () => {
  const article = draft();
  article.cover = image('cover.png');
  article.images = [image('a.png', 2), image('b.png', 0), image('c.png', 2)];
  const uploads = [];
  const api = createApi(async (url, options) => {
    assert.equal(options.headers.Authorization, 'Bearer token');
    assert.equal(options.method, 'POST');
    if (url === '/knowledge/compilation/common/upload') {
      const file = options.body.get('file');
      uploads.push(file.name);
      if (uploads.length === 3) return response({ code: 500, msg: '失败' });
      return response({ code: 200, msg: 'https://cdn.test/' + file.name });
    }
    assert.equal(url, '/knowledge/compilation/article/publish');
    assert.deepEqual(JSON.parse(options.body), {
      title: '标题', summary: null, body: '第一行\n  第二行', coverImagePath: 'https://cdn.test/cover.png',
      bodyImages: [
        { afterLine: 0, sortOrder: 0, imagePath: 'https://cdn.test/b.png' },
        { afterLine: 2, sortOrder: 0, imagePath: 'https://cdn.test/a.png' },
        { afterLine: 2, sortOrder: 1, imagePath: 'https://cdn.test/c.png' },
      ],
    });
    return response({ code: 200, data: { id: '9007199254740993' } });
  });
  await assert.rejects(submitArticle(api, 'token', article), /失败/);
  assert.equal((await submitArticle(api, 'token', article)).id, '9007199254740993');
  assert.deepEqual(uploads, ['cover.png', 'b.png', 'a.png', 'a.png', 'c.png']);
});

test('字段及位置在上传前校验', async () => {
  for (const [patch, message] of [[{ title: ' ' }, /标题/], [{ body: '\n' }, /正文/],
    [{ summary: 'a'.repeat(501) }, /摘要/], [{ images: [image('a.png', 3)] }, /位置/]]) {
    await assert.rejects(submitArticle({}, 'token', { ...draft(), cover: image('c.png'), ...patch }), message);
  }
});

test('纯文本无需上传，登录失效及缺失 ID 不视为成功', async () => {
  for (const result of [{ code: 401 }, { code: 200, data: {} }]) {
    const api = createApi(async (_, { body }) => {
      assert.equal(JSON.parse(body).coverImagePath, null);
      assert.deepEqual(JSON.parse(body).bodyImages, []);
      return response(result);
    });
    await assert.rejects(submitArticle(api, 'token', draft()), result.code === 401 ? { status: 401 } : /文章 ID/);
  }
});
