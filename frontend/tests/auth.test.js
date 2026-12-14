import test from 'node:test';
import assert from 'node:assert/strict';
import { createApi } from '../src/api.js';
import { validate } from '../src/validation.js';

test('短信使用后端 RequestParam 对应的表单参数，并解析 Result', async () => {
  const api = createApi(async (url, options) => {
    assert.equal(url, '/knowledge/compilation/user/sendCode');
    assert.equal(options.method, 'POST');
    assert.match(options.headers['Content-Type'], /application\/x-www-form-urlencoded/);
    assert.equal(options.body, 'phone=13800000000');
    return new Response(JSON.stringify({ code: 200, msg: '验证码已发送' }));
  });
  assert.equal((await api.sendCode('13800000000')).code, 200);
});
test('HTTP 200 的业务错误也必须提示失败', async () => {
  const api = createApi(async () => new Response(JSON.stringify({ code: 0, msg: '发送短信验证码频率过高' })));
  await assert.rejects(api.sendCode('13800000000'), /频率过高/);
});
test('登录占位字符串不得被当成登录成功', async () => {
  const api = createApi(async () => new Response('login'));
  await assert.rejects(api.login({}), /暂未就绪/);
});
test('登录发送 JSON 并携带 Cookie', async () => {
  const body = { phone: '13800000000', code: '012345', loginType: 'SMS' };
  const api = createApi(async (_, options) => {
    assert.deepEqual(JSON.parse(options.body), body);
    assert.equal(options.credentials, 'include');
    return new Response(JSON.stringify({ code: 200, data: { user: { id: '1' } } }));
  });
  assert.equal((await api.login(body)).data.user.id, '1');
});
test('网络错误与接口缺失可以得到可读反馈', async () => {
  await assert.rejects(createApi(async () => { throw new TypeError('fetch failed'); }).me(), /无法连接/);
  await assert.rejects(createApi(async () => new Response('', { status: 404 })).register({}), /暂未开放/);
});
test('注册验证手机号、六位验证码、密码强度及确认密码', () => {
  const valid = { phone: '13800000000', code: '012345', password: 'Hello1234', confirmPassword: 'Hello1234' };
  assert.deepEqual(validate(valid, 'register'), {});
  assert.deepEqual(Object.keys(validate({ phone: '1', code: '2', password: 'abc', confirmPassword: '' }, 'register')), ['phone', 'code', 'password', 'confirmPassword']);
  assert.deepEqual(validate({ phone: valid.phone, password: 'legacy' }, 'password'), {});
});
