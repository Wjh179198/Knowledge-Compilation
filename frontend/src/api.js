const BASE = '/knowledge/compilation/user';

export class ApiError extends Error {
  constructor(message, status = 0) { super(message); this.status = status; }
}

export function createApi(fetcher = globalThis.fetch) {
  async function request(path, { method = 'GET', body, form = false } = {}) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 15000);
    try {
      const response = await fetcher(`${BASE}${path}`, {
        method,
        credentials: 'include',
        signal: controller.signal,
        headers: body ? { 'Content-Type': form ? 'application/x-www-form-urlencoded;charset=UTF-8' : 'application/json' } : {},
        body: body ? (form ? new URLSearchParams(body).toString() : JSON.stringify(body)) : undefined,
      });
      const payload = await response.json().catch(() => null);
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
  return {
    sendCode: phone => request('/sendCode', { method: 'POST', body: { phone }, form: true }),
    login: body => request('/login', { method: 'POST', body }),
    register: body => request('/register', { method: 'POST', body }),
    me: () => request('/me'),
    logout: () => request('/logout', { method: 'POST' }),
  };
}

export const api = createApi();
