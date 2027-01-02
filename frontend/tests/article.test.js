import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { articleDraft, submitArticle } from '../src/article.js';

const draft = () => ({ title: ' 标题 ', summary: ' ', body: '第一行\r\n  第二行', images: [] });
const image = (name, afterLine) => ({ file: new File(['test'], name, { type: 'image/png' }), afterLine });
const response = data => new Response(JSON.stringify(data));

test('编辑复用旧图、按原顺序回填，仅上传新增图片，失败重试不重复上传', async () => {
  const id = '9007199254740993';
  const original = { id, title: '标题', summary: null, body: '第一行\r\n第二行',
    coverImagePath: 'https://cdn.test/cover.png',
    bodyImages: [1, 0].map(sortOrder => ({ afterLine: 1, sortOrder, imagePath: 'https://cdn.test/' + sortOrder })) };
  const edit = articleDraft(original);
  edit.title = ' 新标题 ';
  edit.images[0].afterLine = 0;
  edit.images.push(image('new.png', 1));
  let uploads = 0, puts = 0;
  const api = createApi(async (url, options) => {
    assert.equal(options.headers.Authorization, 'Bearer token');
    if (url.endsWith('/upload')) {
      uploads++;
      assert.equal(options.body.get('file').name, 'new.png');
      return response({ code: 200, data: 'https://cdn.test/new.png' });
    }
    assert.equal(url, '/knowledge/compilation/article/' + id);
    assert.equal(options.method, 'PUT');
    assert.deepEqual(JSON.parse(options.body), {
      title: '新标题', summary: null, body: '第一行\n第二行', coverImagePath: original.coverImagePath,
      bodyImages: [
        { afterLine: 0, sortOrder: 0, imagePath: 'https://cdn.test/0' },
        { afterLine: 1, sortOrder: 0, imagePath: 'https://cdn.test/1' },
        { afterLine: 1, sortOrder: 1, imagePath: 'https://cdn.test/new.png' },
      ],
    });
    return response({ code: 200, data: { id: ++puts === 1 ? '2' : id } });
  });
  const save = () => submitArticle(api, 'token', edit, undefined, id);
  await assert.rejects(save(), /修改结果/);
  assert.equal((await save()).title, '新标题');
  assert.equal(uploads, 1);
  assert.equal(original.bodyImages[1].afterLine, 1);
});

test('修改文章校验身份和 ID，支持清空图片和摘要，保留服务端错误', async () => {
  const api = createApi(async (_, options) => {
    const data = JSON.parse(options.body);
    assert.equal(data.coverImagePath, null);
    assert.equal(data.summary, null);
    assert.deepEqual(data.bodyImages, []);
    return new Response(JSON.stringify({ code: 403, msg: '仅作者可修改' }), { status: 403 });
  });
  await assert.rejects(api.updateArticle('', '1', {}), { status: 401 });
  await assert.rejects(api.updateArticle('token', '0', {}), { status: 400 });
  await assert.rejects(submitArticle(api, 'token', draft(), undefined, '1'), { status: 403, message: '仅作者可修改' });
});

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
