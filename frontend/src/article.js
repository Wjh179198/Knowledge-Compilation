import { validAvatarUrl } from './validation.js';

export function articleUrl(id) {
  return '#/article/' + encodeURIComponent(id);
}

export function readArticleId(hash) {
  return /^#\/article\/([1-9]\d{0,18})$/.exec(hash)?.[1] ?? null;
}

export function articleBlocks(body, images) {
  const lines = body.replace(/\r\n?/g, '\n').split('\n');
  const blocks = [];
  let start = 0;
  const sorted = [...images].sort((a, b) => a.afterLine - b.afterLine || a.sortOrder - b.sortOrder);
  for (const { afterLine, imagePath } of sorted) {
    if (!Number.isInteger(afterLine) || afterLine < 0 || afterLine > lines.length) continue;
    if (afterLine > start) blocks.push({ text: lines.slice(start, afterLine).join('\n') });
    blocks.push({ imagePath });
    start = afterLine;
  }
  if (start < lines.length) blocks.push({ text: lines.slice(start).join('\n') });
  return blocks;
}

export function orderedImages(images, lineCount) {
  const counts = new Map();
  return images.map(image => {
    const { afterLine } = image;
    if (!Number.isInteger(afterLine) || afterLine < 0 || afterLine > lineCount) {
      throw new Error(`图片位置请填写 0 到 ${lineCount} 之间的整数。`);
    }
    const sortOrder = counts.get(afterLine) || 0;
    counts.set(afterLine, sortOrder + 1);
    return { image, afterLine, sortOrder };
  }).sort((a, b) => a.afterLine - b.afterLine);
}

export function articleDraft(article) {
  if (!article) return { title: '', summary: '', body: '', cover: null, images: [] };
  function existing(path) {
    if (!validAvatarUrl(path)) throw new Error('原文图片地址无效，请刷新文章后重试。');
    return { path, url: path };
  }
  return {
    title: article.title, summary: article.summary ?? '', body: article.body.replace(/\r\n?/g, '\n'),
    cover: article.coverImagePath ? existing(article.coverImagePath) : null,
    images: [...article.bodyImages]
      .sort((a, b) => a.afterLine - b.afterLine || a.sortOrder - b.sortOrder)
      .map(({ imagePath, afterLine }) => ({ ...existing(imagePath), afterLine })),
  };
}

export async function submitArticle(api, token, draft, isCurrent = () => true, articleId = null) {
  const title = draft.title.trim();
  const summary = draft.summary.trim() || null;
  const body = draft.body.replace(/\r\n?/g, '\n');
  if (!title || title.length > 200) throw new Error('请填写标题，最多 200 字。');
  if (summary?.length > 500) throw new Error('摘要最多 500 字。');
  if (!body.trim()) throw new Error('请填写文章正文。');
  const images = orderedImages(draft.images, body.split('\n').length);
  async function upload(image) {
    if (!isCurrent()) throw new Error('登录状态已变化，请重新提交。');
    if (!image.path) image.path = await api.uploadImage(token, image.file);
    return image.path;
  }
  const coverImagePath = draft.cover ? await upload(draft.cover) : null;
  const bodyImages = [];
  for (const { image, afterLine, sortOrder } of images) {
    bodyImages.push({ afterLine, sortOrder, imagePath: await upload(image) });
  }
  if (!isCurrent()) throw new Error('登录状态已变化，请重新提交。');
  const payload = { title, summary, body, coverImagePath, bodyImages };
  if (articleId === null) return api.publishArticle(token, payload);
  await api.updateArticle(token, articleId, payload);
  return payload;
}
