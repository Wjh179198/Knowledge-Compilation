export const validPhone = phone => /^1[3-9]\d{9}$/.test(phone);
export const validNewPassword = password => /^(?=.*[A-Za-z])(?=.*\d).{8,64}$/.test(password);

export function validAvatarUrl(value) {
  if (typeof value !== 'string' || value.length > 512) return false;
  try {
    const url = new URL(value);
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password;
  } catch {
    return false;
  }
}

export function validate(values, mode) {
  const errors = {};
  if (!validPhone(values.phone)) errors.phone = '请输入正确的 11 位中国大陆手机号';
  if (mode !== 'password' && !/^\d{6}$/.test(values.code)) errors.code = '请输入 6 位短信验证码';
  if (mode === 'password' && (!values.password || values.password.length > 64)) errors.password = '请输入密码（最多 64 位）';
  if (mode === 'register') {
    if (!validNewPassword(values.password)) errors.password = '密码需为 8–64 位，包含字母和数字';
    if (values.confirmPassword !== values.password || !values.confirmPassword) errors.confirmPassword = '两次输入的密码不一致';
  }
  return errors;
}
