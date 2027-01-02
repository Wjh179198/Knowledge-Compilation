import { validAvatarUrl } from './validation.js';
import { validMentions } from './mentions.js';
import { chatApi } from './chat.js';

const BASE = '/knowledge/compilation/user';
const ARTICLE_BASE = '/knowledge/compilation/article';
const COMMON_BASE = '/knowledge/compilation/common';

export const FollowRelationship = Object.freeze({
  NOT_FOLLOWING: 'NOT_FOLLOWING',
  FOLLOWING: 'FOLLOWING',
  FOLLOWER: 'FOLLOWER',
  MUTUAL: 'MUTUAL',
  SELF: 'SELF',
});

function readUser(result) {
  const user = result.data?.user;
  if (!user?.id) throw new ApiError('服务未返回有效的用户资料。');
  return user;
}

export class ApiError extends Error {
  constructor(message, status = 0) { super(message); this.status = status; }
}

export const COMMENT_LIMIT = 1000;
const isId = value => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value);
const isCount = value => Number.isSafeInteger(value) && value >= 0;

function validComment(item, articleId, rootId) {
  return isId(item?.id) && item.articleId === articleId && isId(item.authorId) &&
    typeof item.authorNickname === 'string' && typeof item.content === 'string' && item.content.trim() &&
    Number.isFinite(Date.parse(item.createdAt)) && item.rootCommentId === rootId &&
    (rootId === null ? item.parentCommentId === null && isCount(item.replyCount)
      : isId(item.parentCommentId) && isId(item.replyToUserId) && typeof item.replyToNickname === 'string');
}

export function usesHomeCursor(section) {
  return ['articles', 'following', 'followers', 'activities', 'collections', 'history', 'liked-articles'].includes(section);
}

export function createApi(fetcher = globalThis.fetch) {
  async function notificationRequest(token, suffix, method = 'GET') {
    if (!token) throw new ApiError('请先登录', 401);
    const { data } = await request('/notifications' + suffix, { token, method });
    if (!isCount(data?.unreadCount)) throw new ApiError('未读消息数量无效。');
    return data;
  }
  async function request(path, { base = BASE, method = 'GET', body, form = false, token } = {}) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 15000);
    const headers = {};
    const multipart = body instanceof FormData;
    if (body && !multipart) {
      headers['Content-Type'] = form ? 'application/x-www-form-urlencoded;charset=UTF-8' : 'application/json';
    }
    if (token) headers.Authorization = `Bearer ${token}`;
    try {
      const response = await fetcher(`${base}${path}`, {
        method,
        credentials: 'omit',
        signal: controller.signal,
        headers,
        body: multipart ? body : body && (form ? new URLSearchParams(body).toString() : JSON.stringify(body)),
      });
      const payload = await response.json().catch(() => null);
      if (response.status === 401 || payload?.code === 401) {
        throw new ApiError(payload?.msg || '登录状态已失效，请重新登录。', 401);
      }
      if (!response.ok) {
        const fallback = response.status === 404 ? '该功能暂未开放，请稍后再试。' : '服务暂时不可用，请稍后重试。';
        throw new ApiError(payload?.msg || fallback, response.status);
      }
      if (!payload || typeof payload.code !== 'number') {
        throw new ApiError('该功能暂未就绪，请稍后再试。');
      }
      if (payload.code !== 200) throw new ApiError(payload.msg || '操作未完成，请重试。', response.status);
      return payload;
    } catch (error) {
      if (error instanceof ApiError) throw error;
      if (error.name === 'AbortError') throw new ApiError('请求超时，请检查网络后重试。');
      throw new ApiError('暂时无法连接服务，请稍后重试。');
    } finally { clearTimeout(timeout); }
  }
  async function uploadImage(token, file, label = '图片') {
    const body = new FormData();
    body.append('file', file);
    const result = await request('/upload', { base: COMMON_BASE, method: 'POST', body, token });
    const url = [result.data, result.msg].find(validAvatarUrl);
    if (!url) throw new ApiError(`上传接口未返回有效的${label}地址。`);
    return url;
  }
  async function articleReaction(token, id, action, enabled) {
    if (!token) throw new ApiError('请先登录', 401);
    if (!isId(id)) throw new ApiError('文章 ID 无效', 400);
    const reading = action === 'reactions';
    if (!reading && (!['like', 'favorite'].includes(action) || typeof enabled !== 'boolean')) {
      throw new ApiError('文章操作无效', 400);
    }
    const { data } = await request(`/${id}/${action}`, {
      base: ARTICLE_BASE, token, method: reading ? 'GET' : enabled ? 'PUT' : 'DELETE',
    });
    const validLike = typeof data?.liked === 'boolean' && isCount(data.likeCount);
    const validFavorite = typeof data?.favorited === 'boolean' && isCount(data.favoriteCount);
    if (data?.articleId !== id || (reading && (!validLike || !validFavorite)) ||
        (action === 'like' && (!validLike || data.liked !== enabled)) ||
        (action === 'favorite' && (!validFavorite || data.favorited !== enabled))) {
      throw new ApiError('文章点赞或收藏状态异常，请重试。');
    }
    return data;
  }
  async function articlePage(path, params, token, method = 'POST', base = ARTICLE_BASE) {
    const query = new URLSearchParams(params);
    const { data } = await request(`${path}?${query}`, { base, method, token });
    const validId = id => typeof id === 'string' && /^[1-9]\d*$/.test(id);
    if (!Array.isArray(data?.items) || typeof data.hasMore !== 'boolean' ||
        data.items.some(item => !validId(item?.id) || !validId(item.authorId) ||
          typeof item.title !== 'string' || !item.title.trim() ||
          typeof item.publishedAt !== 'string' || !Number.isFinite(Date.parse(item.publishedAt)) ||
          [item.summary, item.articlePrefix, item.authorNickname].some(v => v != null && typeof v !== 'string'))) {
      throw new ApiError(method === 'GET' ? '文章列表数据不完整。' : '服务未返回有效的文章搜索结果。');
    }
    return data;
  }
  return {
    ...chatApi(request, ApiError),
    async removeHistory(token, id) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!isId(id)) throw new ApiError('文章 ID 无效', 400);
      const { data } = await request('/history/' + id, { base: ARTICLE_BASE, method: 'DELETE', token });
      if (data?.articleId !== id) throw new ApiError('无法确认浏览记录，请刷新后重试。');
    },
    async clearHistory(token) {
      if (!token) throw new ApiError('请先登录', 401);
      await request('/history', { base: ARTICLE_BASE, method: 'DELETE', token });
    },
    uploadImage,
    articleReactions: (token, id) => articleReaction(token, id, 'reactions'),
    setArticleLike: (token, id, enabled) => articleReaction(token, id, 'like', enabled),
    setArticleFavorite: (token, id, enabled) => articleReaction(token, id, 'favorite', enabled),
    async notifications(token, cursor = null) {
      if (!token) throw new ApiError('请先登录', 401);
      const query = new URLSearchParams({ size: 20 });
      if (cursor !== null) query.set('cursor', cursor);
      const { data } = await request('/notifications?' + query, { token });
      if (!Array.isArray(data?.items) || typeof data.hasMore !== 'boolean' ||
          data.items.some(item => !isId(item?.id) || ![1, 2, 3, 4, 5, 6, 7].includes(item.notificationType) ||
            !Number.isFinite(Date.parse(item.createdAt)) ||
            (item.readAt !== null && !Number.isFinite(Date.parse(item.readAt))) ||
            (item.actorUserId != null && !isId(item.actorUserId)) ||
            (item.articleId != null && !isId(item.articleId))) ||
          (data.hasMore && (!data.items.length || typeof data.nextCursor !== 'string' ||
            !data.nextCursor.trim() || data.nextCursor === cursor))) {
        throw new ApiError('消息列表数据不完整，请重试。');
      }
      return data;
    },
    unreadNotifications: token => notificationRequest(token, '/unread-count'),
    async readNotification(token, id) {
      if (!isId(id)) throw new ApiError('通知 ID 无效', 400);
      return notificationRequest(token, '/' + id + '/read', 'PUT');
    },
    readAllNotifications: token => notificationRequest(token, '/read-all', 'PUT'),
    async notificationStream(token, signal) {
      if (!token) throw new ApiError('请先登录', 401);
      const response = await fetcher(BASE + '/notifications/stream', {
        headers: { Authorization: 'Bearer ' + token, Accept: 'text/event-stream' },
        credentials: 'omit', cache: 'no-store', signal,
      });
      if (response.status === 401) throw new ApiError('登录状态已失效，请重新登录。', 401);
      if (!response.ok || !response.headers.get('content-type')?.startsWith('text/event-stream') || !response.body) {
        throw new ApiError('实时消息暂时不可用。', response.status);
      }
      return response.body;
    },
    async mutualFollows(token, cursor = null) {
      if (!token) throw new ApiError('请先登录', 401);
      const query = new URLSearchParams({ size: 10 });
      if (cursor !== null) query.set('cursor', cursor);
      const { data } = await request('/mutual-follows?' + query, { token });
      // User 服务的 Long ID 可能以数字返回，仅转换未丢失精度的值。
      const items = Array.isArray(data?.items) && data.items.map(user =>
        Number.isSafeInteger(user?.id) ? { ...user, id: String(user.id) } : user);
      if (!items || typeof data.hasMore !== 'boolean' ||
          items.some(user => !isId(user?.id) || typeof user.nickname !== 'string' ||
            !user.nickname.trim() || typeof user.isVerified !== 'boolean') ||
          (data.hasMore && (!data.items.length || typeof data.nextCursor !== 'string' ||
            !data.nextCursor.trim() || data.nextCursor === cursor))) {
        throw new ApiError('互关列表数据不完整，请重试。');
      }
      return { ...data, items };
    },
    async comments(articleId, rootId = null, cursor = null, token) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!isId(articleId) || (rootId !== null && !isId(rootId))) throw new ApiError('文章或评论 ID 无效', 400);
      const query = new URLSearchParams({ size: 20 });
      if (rootId !== null) query.set('rootCommentId', rootId);
      if (cursor !== null) query.set('cursor', cursor);
      const { data } = await request(`/${articleId}/comments?${query}`, { base: ARTICLE_BASE, token });
      if (!Array.isArray(data?.items) || typeof data.hasMore !== 'boolean' ||
          data.items.some(item => !validComment(item, articleId, rootId)) ||
          (data.hasMore && (!data.items.length || typeof data.nextCursor !== 'string' ||
            !data.nextCursor.trim() || data.nextCursor === cursor))) {
        throw new ApiError('评论列表数据不完整，请重试。');
      }
      return data;
    },
    async postComment(token, articleId, text, parent = null, mentions = []) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!isId(articleId) || (parent && (!isId(parent.id) || parent.articleId !== articleId))) {
        throw new ApiError('文章或回复目标无效', 400);
      }
      const content = text.trim();
      if (!content || Array.from(content).length > COMMENT_LIMIT) {
        throw new ApiError(`请输入 1 到 ${COMMENT_LIMIT} 字的评论。`, 400);
      }
      const parentCommentId = parent?.id ?? null;
      const body = { content, parentCommentId };
      const leading = text.length - text.trimStart().length;
      const trimmed = mentions.map(item => ({ ...item, start: item.start - leading, end: item.end - leading }));
      if (!validMentions(content, trimmed)) throw new ApiError('提及信息已失效，请重新选择好友。', 400);
      if (trimmed.length) body.mentions = trimmed.map(({ userId, start, end }) => ({ userId, start, end }));
      const { data } = await request(`/${articleId}/comments`, {
        base: ARTICLE_BASE, method: 'POST', token, body,
      });
      if (!validComment(data?.comment, articleId, parent?.rootCommentId ?? parentCommentId) ||
          data.comment.parentCommentId !== parentCommentId || !isCount(data.commentCount)) {
        throw new ApiError('未收到完整的发布结果，请刷新确认后再试。');
      }
      return data;
    },
    async updateArticle(token, id, body) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!isId(id)) throw new ApiError('文章 ID 无效', 400);
      const { data } = await request('/' + id, { base: ARTICLE_BASE, method: 'PUT', body, token });
      if (data?.id !== id) throw new ApiError('无法确认修改结果，请刷新文章核对。');
      return data;
    },
    async deleteArticle(token, articleId) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!isId(articleId)) throw new ApiError('文章 ID 无效', 400);
      const { data } = await request('/' + articleId, { base: ARTICLE_BASE, method: 'DELETE', token });
      if (data?.articleId !== articleId) throw new ApiError('无法确认文章删除结果，请刷新页面。');
      return data;
    },
    async deleteComment(token, articleId, commentId) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!isId(articleId) || !isId(commentId)) throw new ApiError('文章或评论 ID 无效', 400);
      const { data } = await request(`/${articleId}/comments/${commentId}`, {
        base: ARTICLE_BASE, method: 'DELETE', token,
      });
      if (data?.articleId !== articleId || data.commentId !== commentId || !isCount(data.commentCount)) {
        throw new ApiError('无法确认评论删除结果，请刷新页面。');
      }
      return data;
    },
    async articleDetail(id, token) {
      if (!/^[1-9]\d{0,18}$/.test(id)) throw new ApiError('文章 ID 无效', 400);
      const { data } = await request('/' + id, { base: ARTICLE_BASE, token });
      if (data?.id !== id || typeof data.authorId !== 'string' || !/^[1-9]\d*$/.test(data.authorId) ||
          typeof data.title !== 'string' || typeof data.body !== 'string' ||
          !Array.isArray(data.bodyImages) || !Number.isFinite(Date.parse(data.publishedAt))) {
        throw new ApiError('文章详情不完整，请稍后重试。');
      }
      return data;
    },
    uploadAvatar: (token, file) => uploadImage(token, file, '头像'),
    async publishArticle(token, body) {
      const { data } = await request('/publish', {
        base: ARTICLE_BASE, method: 'POST', body, token,
      });
      if (typeof data?.id !== 'string' || !/^[1-9]\d*$/.test(data.id)) {
        throw new ApiError('未收到有效文章 ID，请确认发布结果后再重试。');
      }
      return data;
    },
    async userHome(id, token) {
      const { data } = await request(`/${encodeURIComponent(id)}/home`, { token });
      if (String(data?.id) !== String(id) || typeof data.nickname !== 'string' ||
          ![data.followingCount, data.followerCount, data.articleCount].every(n => Number.isSafeInteger(n) && n >= 0)) {
        throw new ApiError('用户主页资料不完整。');
      }
      return data;
    },
    async homeList(id, section, position, token) {
      if (!token) throw new ApiError('请先登录', 401);
      if (!usesHomeCursor(section)) throw new ApiError('不支持的列表类型。');
      const query = new URLSearchParams();
      if (position != null) query.set('cursor', position);
      query.set('size', '20');
      if (['articles', 'collections', 'liked-articles', 'history'].includes(section)) {
        const author = section === 'articles';
        const path = section === 'history' ? '/history' :
          author ? `/author/${encodeURIComponent(id)}` : `/${encodeURIComponent(id)}/${section}`;
        const data = await articlePage(path, query, token, 'GET');
        if (section === 'history' && data.items.some(item =>
            typeof item.viewedAt !== 'string' || !Number.isFinite(Date.parse(item.viewedAt)))) {
          throw new ApiError('浏览时间无效，请重试。');
        }
        if (author && data.items.some(item => item.authorId !== String(id))) {
          throw new ApiError('文章作者与当前主页不一致。');
        }
        if (!author && data.items.some(item =>
            ![item.likeCount, item.favoriteCount, item.commentCount].every(isCount))) {
          throw new ApiError('文章列表数据不完整。');
        }
        if (data.hasMore && ((!author && !data.items.length) || typeof data.nextCursor !== 'string' || !data.nextCursor.trim() ||
            data.nextCursor === position)) {
          throw new ApiError('文章列表游标无效，请重试。');
        }
        return data;
      }
      const { data } = await request(`/${encodeURIComponent(id)}/${section}?${query}`, { token });
      if (!Array.isArray(data?.items) || typeof data.hasMore !== 'boolean' ||
          data.items.some(item => !item?.id)) throw new ApiError('列表数据不完整。');
      if (data.hasMore) {
        const next = data.nextCursor;
        if (!data.items.length || typeof next !== 'string' || !/^[1-9]\d*$/.test(next) ||
            (position != null && BigInt(next) >= BigInt(position))) {
          throw new ApiError('列表游标无效，请重试。');
        }
      }
      return data;
    },
    listArticles: (page, size, token) => articlePage('/list', { page, size }, token),
    async followingFeed(token, cursor = null) {
      if (!token) throw new ApiError('请先登录', 401);
      const params = { size: 20 };
      if (cursor != null) params.cursor = cursor;
      const data = await articlePage('/feed', params, token);
      if (data.hasMore && (typeof data.nextCursor !== 'string' ||
          !data.nextCursor.trim() || data.nextCursor === cursor)) {
        throw new ApiError('关注列表游标无效，请重试。');
      }
      return data;
    },
    async searchArticles(keyword, page, size, token) {
      if (!token) throw new ApiError('请先登录', 401);
      return articlePage('/search', { keyword, page, size }, token);
    },
    async searchUsers(keyword, page, size, token) {
      if (!token) throw new ApiError('请先登录', 401);
      const query = new URLSearchParams({ keyword, page, size });
      const { data } = await request(`/search?${query}`, { method: 'POST', token });
      if (!Array.isArray(data?.items) || typeof data.hasMore !== 'boolean') {
        throw new ApiError('服务未返回有效的搜索结果。');
      }
      return data;
    },
    async setUserFollow(token, userId, following) {
      const { data } = await request(`/${encodeURIComponent(userId)}/follow`, {
        method: following ? 'PUT' : 'DELETE',
        token,
      });
      const expectedRelationships = following
        ? [FollowRelationship.FOLLOWING, FollowRelationship.MUTUAL]
        : [FollowRelationship.NOT_FOLLOWING, FollowRelationship.FOLLOWER];
      if (!expectedRelationships.includes(data?.relationship) ||
          !Number.isInteger(data.followerCount) || data.followerCount < 0) {
        throw new ApiError('服务未返回有效的关注状态，请重试。');
      }
      return data;
    },
    sendCode: phone => request('/sendCode', { method: 'POST', body: { phone }, form: true }),
    async login(body) {
      const result = await request('/login', { method: 'POST', body });
      const token = result.data?.token;
      if (typeof token !== 'string' || !/^[A-Za-z0-9._~+/-]+=*$/.test(token)) {
        throw new ApiError('服务未返回有效的登录凭证，请稍后重试。');
      }
      return result.data;
    },
    register: body => request('/register', { method: 'POST', body }),
    async me(token) {
      return readUser(await request('/me', { token }));
    },
    async updateProfile(token, userId, profile) {
      const body = { ...profile, userId: String(userId) };
      return readUser(await request('/me/profile', { method: 'PUT', token, body }));
    },
    changePassword: (token, body) => request('/me/password', { method: 'PUT', token, body }),
    logout: token => request('/logout', { method: 'POST', token }),
  };
}

export const api = createApi();
