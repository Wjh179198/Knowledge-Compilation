<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import AccountSettings from './AccountSettings.vue';
import ArticleEditor from './ArticleEditor.vue';
import ArticleDetail from './ArticleDetail.vue';
import FollowingFeed from './FollowingFeed.vue';
import NotificationCenter from './NotificationCenter.vue';
import ChatCenter from './ChatCenter.vue';
import { readChat } from './chat.js';
import { useChatSocket } from './chatSocket.js';
import { useNotifications } from './notifications.js';
import { readArticleId } from './article.js';
import SiteSearch from './SiteSearch.vue';
import UserHome from './UserHome.vue';
import { profileUrl, readProfile } from './profileRoute.js';
import { api } from './api.js';
import { validate, validPhone } from './validation.js';

const dialog = ref(null);
const accountMenu = ref(null);
const settings = ref(null);
const mode = ref('password');
const values = reactive({ phone: '', password: '', code: '', confirmPassword: '' });
const errors = ref({});
const message = ref('');
const notice = ref('');
const accountNotice = ref('');
const busy = ref(false);
const sending = ref(false);
const showPassword = ref(false);
const user = ref(null);
const profilePage = ref(readProfile(window.location.hash));
const articleId = ref(readArticleId(window.location.hash));
const writing = ref(window.location.hash === '#/write');
const following = ref(window.location.hash === '#/following');
const messages = ref(window.location.hash === '#/notifications');
const chat = ref(readChat(window.location.hash));
const homeActive = computed(() => !profilePage.value && !writing.value && !following.value && !articleId.value && !messages.value && !chat.value);
const editorOwner = ref(null);
watch(() => user.value?.id, id => {
  if (id) editorOwner.value = id;
});
const preview = ref(null);
const restoring = ref(true);
function articleDeleted() {
  accountNotice.value = '文章已删除。';
  window.location.replace('#/');
}
function syncProfile() {
  chat.value = readChat(window.location.hash);
  messages.value = window.location.hash === '#/notifications';
  following.value = window.location.hash === '#/following';
  articleId.value = readArticleId(window.location.hash);
  writing.value = window.location.hash === '#/write';
  profilePage.value = readProfile(window.location.hash);
  if (accountMenu.value) accountMenu.value.open = false;
  window.scrollTo(0, 0);
}
const token = ref('');
const { unread, revision, lastRead, refreshCount, updateCount } = useNotifications(token, clearSession);
const chatSocket = useChatSocket(token, user, clearSession);
const chatUnread = chatSocket.unread;
const sessionKey = 'knowledge-compilation:access-token';
let sessionVersion = 0;
const loggingOut = ref(false);
const openingSettings = ref(false);
const now = ref(Date.now());
const cooldowns = ref({});
let interval;
try { cooldowns.value = JSON.parse(sessionStorage.getItem('sms-cooldowns') || '{}') || {}; } catch { /* 存储不可用时使用内存倒计时 */ }
const seconds = computed(() => Math.max(0, Math.ceil(((cooldowns.value[values.phone] || 0) - now.value) / 1000)));
const isRegister = computed(() => mode.value === 'register');
const title = computed(() => isRegister.value ? '从这里，开始分享。' : '欢迎回到知集。');

function setSession(nextToken, nextUser = null) {
  sessionVersion++;
  if (token.value !== nextToken) preview.value = null;
  token.value = nextToken;
  user.value = nextUser;
  try {
    if (nextToken) sessionStorage.setItem(sessionKey, nextToken);
    else sessionStorage.removeItem(sessionKey);
  } catch {
    // 浏览器禁用存储时，会话保留到当前页面关闭或刷新。
  }
}

async function loadCurrentUser(accessToken) {
  const version = sessionVersion;
  try {
    const profile = await api.me(accessToken);
    if (sessionVersion === version) setSession(accessToken, profile);
  } catch (error) {
    if (sessionVersion !== version) return;
    if (error.status === 401) setSession('');
    accountNotice.value = error.message;
  }
}

function switchMode(next) {
  mode.value = next;
  values.password = ''; values.confirmPassword = ''; values.code = '';
  errors.value = {}; message.value = ''; notice.value = ''; showPassword.value = false;
}
async function openAuth() {
  accountNotice.value = '';
  switchMode('password');
  dialog.value.showModal();
  document.body.style.overflow = 'hidden';
  await nextTick();
  document.querySelector('#phone')?.focus();
}
function closeAuth() { if (!busy.value && !sending.value) dialog.value.close(); }
function onClose() {
  document.body.style.overflow = '';
  values.password = ''; values.confirmPassword = ''; values.code = '';
}
function onCancel(event) { if (busy.value || sending.value) event.preventDefault(); }
async function sendCode() {
  errors.value = {}; message.value = ''; notice.value = '';
  values.phone = values.phone.trim();
  if (!validPhone(values.phone)) { errors.value.phone = '请输入正确的 11 位中国大陆手机号'; return; }
  if (seconds.value || sending.value || busy.value) return;
  sending.value = true;
  const phone = values.phone;
  try {
    const result = await api.sendCode(phone);
    cooldowns.value = Object.fromEntries(Object.entries(cooldowns.value).filter(([, until]) => until > Date.now()));
    cooldowns.value[phone] = Date.now() + 60000;
    now.value = Date.now();
    try { sessionStorage.setItem('sms-cooldowns', JSON.stringify(cooldowns.value)); } catch { /* 内存倒计时仍有效 */ }
    notice.value = result.msg || '验证码已发送，5 分钟内有效。';
    await nextTick(); document.querySelector('#code')?.focus();
  } catch (error) { message.value = error.message; }
  finally { sending.value = false; }
}
async function submit() {
  if (busy.value || sending.value) return;
  values.phone = values.phone.trim();
  errors.value = validate(values, mode.value); message.value = ''; notice.value = '';
  if (Object.keys(errors.value).length) {
    await nextTick(); document.getElementById(Object.keys(errors.value)[0])?.focus(); return;
  }
  busy.value = true;
  try {
    if (isRegister.value) {
      await api.register({ phone: values.phone, password: values.password, code: values.code });
      switchMode('password'); notice.value = '注册成功，请登录你的新账号。';
    } else {
      const payload = mode.value === 'password'
        ? { phone: values.phone, password: values.password, loginType: 'PASSWORD' }
        : { phone: values.phone, code: values.code, loginType: 'SMS' };
      const session = await api.login(payload);
      setSession(session.token, session.user ?? {});
      dialog.value.close();
      void loadCurrentUser(session.token);
    }
  } catch (error) { message.value = error.message; }
  finally { busy.value = false; }
}
async function logout() {
  accountMenu.value.open = false;
  loggingOut.value = true;
  try {
    await api.logout(token.value);
    setSession('');
    accountNotice.value = '已退出登录。';
  } catch (error) {
    if (error.status === 401) setSession('');
    accountNotice.value = error.message;
  }
  finally { loggingOut.value = false; }
}

async function openSettings(mode) {
  accountMenu.value.open = false;
  accountNotice.value = '';
  if (mode === 'profile' && !Object.prototype.hasOwnProperty.call(user.value, 'bio')) {
    openingSettings.value = true;
    try {
      await loadCurrentUser(token.value);
      if (!user.value || !Object.prototype.hasOwnProperty.call(user.value, 'bio')) return;
      await nextTick();
    } finally {
      openingSettings.value = false;
    }
  }
  settings.value?.open(mode);
}

function profileSaved(profile) {
  setSession(token.value, profile);
  accountNotice.value = '个人资料已保存。';
}

function clearSession(message) {
  setSession('');
  accountNotice.value = message;
}

onMounted(async () => {
  window.addEventListener('hashchange', syncProfile);
  interval = setInterval(() => { now.value = Date.now(); }, 1000);
  let savedToken;
  try { savedToken = sessionStorage.getItem(sessionKey); } catch { /* 无持久会话 */ }
  if (savedToken) await loadCurrentUser(savedToken);
  restoring.value = false;
});
onUnmounted(() => window.removeEventListener('hashchange', syncProfile));
onUnmounted(() => { clearInterval(interval); document.body.style.overflow = ''; });
</script>

<template>
  <div class="site-shell">
    <header class="site-header">
      <a href="/" class="brand" aria-label="知集首页"><span class="brand-mark">知</span><span>知集<span class="brand-caption">KNOWLEDGE COMPILATION</span></span></a>
      <nav aria-label="主导航">
        <a href="/" :class="{ 'nav-current': homeActive }" :aria-current="homeActive ? 'page' : undefined">首页</a>
        <a href="#/following" :class="{ 'nav-current': following }" :aria-current="following ? 'page' : undefined">关注</a>
        <a href="#/notifications" class="messages-link" :class="{ 'nav-current': messages }"
           :aria-current="messages ? 'page' : undefined" :aria-label="unread ? '消息，' + unread + ' 条未读' : '消息'">
          <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M18 9a6 6 0 0 0-12 0c0 6-3 6-3 8h18c0-2-3-2-3-8ZM10 20a2.4 2.4 0 0 0 4 0" />
          </svg>
          消息<span v-if="unread" class="unread-badge">{{ unread > 99 ? '99+' : unread }}</span>
        </a>
        <a href="#/chat" class="messages-link" :class="{ 'nav-current': chat }"
           :aria-current="chat ? 'page' : undefined" :aria-label="chatUnread ? '私聊，' + chatUnread + ' 条未读' : '私聊'">
          <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" aria-hidden="true">
            <path d="M5 4h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-8l-6 4v-4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z M7 9h10M7 13h6"/>
          </svg>
          私聊<span v-if="chatUnread" class="unread-badge">{{ chatUnread > 99 ? '99+' : chatUnread }}</span>
        </a>
      </nav>
      <div class="account-actions">
        <a v-if="!writing" class="write-link" href="#/write">写文章</a>
        <details v-if="user" ref="accountMenu" class="account-menu">
          <summary class="button subtle">
            <img v-if="user.avatarUrl" class="user-avatar" :src="user.avatarUrl" alt="" width="32" height="32" referrerpolicy="no-referrer" />
            <span class="user-name">{{ user.nickname || '知集用户' }}</span>
            <span aria-hidden="true">⌄</span>
          </summary>
          <div class="account-menu-actions">
            <a v-if="user.id" :href="profileUrl(user.id)" @click="accountMenu.open = false">我的主页</a>
            <a v-if="user.id" :href="profileUrl(user.id, 'history')" @click="accountMenu.open = false">浏览历史</a>
            <button :disabled="loggingOut || openingSettings" @click="openSettings('profile')">{{ openingSettings ? '正在读取资料…' : '编辑个人资料' }}</button>
            <button :disabled="loggingOut || openingSettings" @click="openSettings('password')">修改密码</button>
            <button :disabled="loggingOut || openingSettings" @click="logout">{{ loggingOut ? '正在退出…' : '退出登录' }}</button>
          </div>
        </details>
        <button v-else class="button primary" @click="openAuth">登录 / 注册 <span aria-hidden="true">↗</span></button>
      </div>
    </header>

    <main class="home-content" :class="{ 'chat-page': chat }">
      <template v-if="writing">
        <section v-if="!user?.id" class="empty-state">
          <h1>{{ restoring ? '正在读取账号…' : '登录后即可写文章' }}</h1>
          <button v-if="!restoring" class="button primary" @click="openAuth">登录 / 注册</button>
        </section>
        <ArticleEditor v-if="editorOwner" v-show="user?.id" :key="editorOwner"
                       :token="token" @unauthorized="clearSession" />
      </template>
      <ArticleDetail v-else-if="articleId" :id="articleId" :key="articleId" :token="token" :restoring="restoring"
                     :current-user-id="String(user?.id ?? '')" @deleted="articleDeleted"
                     @request-login="openAuth" @unauthorized="clearSession" />
      <UserHome v-else-if="profilePage" :key="profilePage.id" :route="profilePage"
                :token="token" :viewer="user" :preview="preview" :restoring="restoring"
                @preview="preview = $event" @request-login="openAuth"
                @edit="openSettings('profile')" @unauthorized="clearSession" />
      <FollowingFeed v-else-if="following" :token="token" :restoring="restoring"
                     @request-login="openAuth" @unauthorized="clearSession" />
      <template v-else-if="chat">
        <section v-if="!user?.id" class="empty-state">
          <h1>{{ restoring ? '正在读取账号…' : '登录后与互关好友私聊' }}</h1>
          <button v-if="!restoring" class="button primary" @click="openAuth">登录 / 注册</button>
        </section>
        <ChatCenter v-else :key="user.id" :token="token" :viewer="user" :peer-id="chat.peerId"
                    :socket="chatSocket" @unauthorized="clearSession" />
      </template>
      <NotificationCenter v-else-if="messages" :token="token" :restoring="restoring" :unread="unread"
                          :revision="revision" :last-read="lastRead" @request-login="openAuth" @unauthorized="clearSession"
                          @refresh-count="refreshCount" @update-count="updateCount" />
      <SiteSearch v-else
        @preview="preview = $event"
        :token="token"
        :current-user-id="user?.id"
        @request-login="openAuth"
        @unauthorized="clearSession"
      >
        <template #intro>
          <div class="page-heading"><div><p class="eyebrow">THE KNOWLEDGE FEED</p><h1>每一次分享，都让知识更近一步。</h1></div><span class="public-tag"><i></i>自由浏览 · 无需登录</span></div>
        </template>
      </SiteSearch>
      <p v-if="accountNotice" class="page-notice" role="status">{{ accountNotice }}</p>
    </main>
    <footer><span>知集 · 记录所知，分享所得。</span><span>一个属于好奇心的地方</span></footer>

    <AccountSettings v-if="user" ref="settings" :user="user" :token="token"
                     @profile-saved="profileSaved"
                     @password-changed="clearSession('密码已修改，请使用新密码重新登录。')"
                     @unauthorized="clearSession" />

    <dialog ref="dialog" class="auth-dialog" aria-labelledby="auth-title" @close="onClose" @cancel="onCancel" @click="event => { if (event.target === dialog) closeAuth(); }">
      <div class="auth-layout">
        <aside class="auth-aside"><span class="aside-label">知集 / JOIN THE CONVERSATION</span><div class="orbital-art" aria-hidden="true"><span class="orbit orbit-one"></span><span class="orbit orbit-two"></span><span class="orbit orbit-three"></span><span class="art-dot"></span><span class="art-word">知</span></div><h2>你的所知，<br>可能是别人的灵感。</h2><p>记录思考，遇见共鸣。<br>让每一个值得分享的想法被看见。</p></aside>
        <div class="auth-main">
          <button class="close-button" aria-label="关闭登录注册窗口" :disabled="busy || sending" @click="closeAuth">×</button>
          <div class="auth-tabs" aria-label="账号操作"><button :class="{ active: !isRegister }" :disabled="busy || sending" @click="switchMode('password')">登录</button><button :class="{ active: isRegister }" :disabled="busy || sending" @click="switchMode('register')">注册</button></div>
          <h2 id="auth-title">{{ title }}</h2><p class="auth-description">{{ isRegister ? '创建账号，收藏灵感，分享你的见解。' : '登录后，继续你的阅读与分享。' }}</p>
          <div v-if="!isRegister" class="login-methods"><button :class="{ selected: mode === 'password' }" :disabled="busy || sending" @click="switchMode('password')">密码登录</button><button :class="{ selected: mode === 'sms' }" :disabled="busy || sending" @click="switchMode('sms')">验证码登录</button></div>
          <form novalidate @submit.prevent="submit">
            <div class="field"><label for="phone">手机号</label><div class="phone-input" :class="{ invalid: errors.phone }"><span>+86</span><input id="phone" v-model="values.phone" type="tel" inputmode="numeric" autocomplete="tel-national" maxlength="11" placeholder="请输入手机号" :disabled="busy || sending" :aria-invalid="!!errors.phone" aria-describedby="phone-error" /></div><small v-if="errors.phone" id="phone-error" class="field-error">{{ errors.phone }}</small></div>
            <div v-if="mode !== 'password'" class="field"><label for="code">短信验证码</label><div class="code-row"><input id="code" v-model="values.code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="6 位验证码" :disabled="busy" :class="{ invalid: errors.code }" :aria-invalid="!!errors.code" aria-describedby="code-error code-help" /><button type="button" class="code-button" :disabled="busy || sending || seconds > 0" @click="sendCode">{{ sending ? '正在发送…' : seconds > 0 ? `${seconds}s 后重发` : '获取验证码' }}</button></div><small v-if="errors.code" id="code-error" class="field-error">{{ errors.code }}</small><small id="code-help" class="field-help">验证码 5 分钟内有效</small></div>
            <div v-if="mode !== 'sms'" class="field"><label for="password">{{ isRegister ? '设置密码' : '密码' }}</label><div class="password-input" :class="{ invalid: errors.password }"><input id="password" v-model="values.password" :type="showPassword ? 'text' : 'password'" :autocomplete="isRegister ? 'new-password' : 'current-password'" maxlength="64" :placeholder="isRegister ? '8–64 位，包含字母和数字' : '请输入密码'" :disabled="busy" :aria-invalid="!!errors.password" aria-describedby="password-error" /><button type="button" :aria-label="showPassword ? '隐藏密码' : '显示密码'" :aria-pressed="showPassword" @click="showPassword = !showPassword">{{ showPassword ? '隐藏' : '显示' }}</button></div><small v-if="errors.password" id="password-error" class="field-error">{{ errors.password }}</small></div>
            <div v-if="isRegister" class="field"><label for="confirmPassword">确认密码</label><input id="confirmPassword" v-model="values.confirmPassword" type="password" autocomplete="new-password" maxlength="64" placeholder="请再次输入密码" :disabled="busy" :class="{ invalid: errors.confirmPassword }" :aria-invalid="!!errors.confirmPassword" aria-describedby="confirm-error" /><small v-if="errors.confirmPassword" id="confirm-error" class="field-error">{{ errors.confirmPassword }}</small></div>
            <p v-if="message" class="form-message error" role="alert">{{ message }}</p><p v-else-if="notice" class="form-message success" role="status">{{ notice }}</p>
            <button class="button primary submit-button" :disabled="busy || sending" type="submit">{{ busy ? '正在提交…' : isRegister ? '创建账号' : '登录知集' }}<span v-if="!busy" aria-hidden="true">→</span></button>
          </form>
          <p class="guest-note">只想看看？<button :disabled="busy || sending" @click="closeAuth">继续浏览首页</button></p>
        </div>
      </div>
    </dialog>
  </div>
</template>
