const BASE = '/knowledge/compilation/user';

export class ApiError extends Error {
  constructor(message, status = 0) { super(message); this.status = status; }
}

export function createApi(fetcher = globalThis.fetch) {
  async function request(path, { method = 'GET', body, form = false, token } = {}) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 15000);
    const headers = {};
    if (body) {
      headers['Content-Type'] = form ? 'application/x-www-form-urlencoded;charset=UTF-8' : 'application/json';
    }
    if (token) headers.Authorization = `Bearer ${token}`;
    try {
      const response = await fetcher(`${BASE}${path}`, {
        method,
        credentials: 'omit',
        signal: controller.signal,
        headers,
        body: body ? (form ? new URLSearchParams(body).toString() : JSON.stringify(body)) : undefined,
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
  return {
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
      const result = await request('/me', { token });
      const user = result.data?.user;
      if (!user?.id) throw new ApiError('服务未返回有效的用户资料。');
      return user;
    },
    logout: token => request('/logout', { method: 'POST', token }),
  };
}

export const api = createApi();
