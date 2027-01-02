<script setup>
import { computed, onUnmounted, reactive, ref, watch } from 'vue';
import { api, FollowRelationship } from './api.js';
import { profileUrl } from './profileRoute.js';
import { articleUrl } from './article.js';
import { chatUrl } from './chat.js';
import ArticleList from './ArticleList.vue';
import { validAvatarUrl } from './validation.js';

const props = defineProps({
  route: { type: Object, required: true },
  token: String, viewer: Object, preview: Object, restoring: Boolean,
});
const emit = defineEmits(['request-login', 'unauthorized', 'edit', 'preview']);
const actions = ['', '发表了文章', '点赞了文章', '收藏了文章', '评论了文章', '回复了评论', '点赞了评论', '关注了用户'];
const stats = [
  ['following', '关注', 'followingCount'], ['followers', '粉丝', 'followerCount'], ['articles', '文章', 'articleCount'],
];
const empty = {
  articles: '还没有发表文章', collections: '还没有收藏', activities: '暂无动态', history: '还没有浏览记录',
  'liked-articles': '还没有点赞的文章', following: '还没有关注其他用户', followers: '还没有粉丝',
};
const id = props.route.id; // App 在主页用户变化时重建组件
const section = computed(() => props.route.section);
const people = computed(() => ['following', 'followers'].includes(section.value));
const self = computed(() => String(props.viewer?.id) === id);
const tabs = computed(() => ({
  articles: '文章', activities: '动态', ...(self.value ? { collections: '收藏' } : {}), 'liked-articles': '点赞的文章',
  ...(self.value ? { history: '浏览历史' } : {}),
}));
const historyPage = computed(() => section.value === 'history');
const privateList = computed(() => (section.value === 'collections' || historyPage.value) && !self.value);
const clearing = ref(false);
const clearError = ref('');
const reaction = computed(() => {
  if (section.value === 'collections') return { label: '收藏', remove: api.setArticleFavorite };
  if (section.value === 'liked-articles') return { label: '点赞', remove: api.setArticleLike };
  return null;
});
const home = ref(null);
const profile = computed(() => {
  if (self.value) return { ...home.value, ...props.viewer };
  return home.value || (String(props.preview?.id) === id ? props.preview : {});
});
const name = computed(() => profile.value.nickname || '知集用户');
const following = computed(() => ['FOLLOWING', 'MUTUAL'].includes(home.value?.relationship));
const canFollow = computed(() => !self.value && home.value?.relationship !== 'SELF' &&
  Object.hasOwn(FollowRelationship, home.value?.relationship));
const returning = new URLSearchParams(location.search).has('q');
const infoError = ref('');
const changing = ref(false);
const followError = ref('');
const items = ref([]);
const more = ref(false);
const busy = ref(false);
const listError = ref('');
const removing = reactive(new Set());
const removeErrors = reactive(new Map());
let cursor = null;
const seenIds = new Set();
// 同一用户可能出现在多条关注动态中，共享关系和请求状态。
const targets = new Map();
let generation = 0;
let active = true;

function fail(error, target) {
  if (error.status === 401) emit('unauthorized', error.message);
  else target.value = error.message;
}

async function loadProfile() {
  const token = props.token;
  infoError.value = '';
  if (!token) return;
  try {
    const data = await api.userHome(id, token);
    if (active && token === props.token) home.value = data;
  } catch (error) {
    if (active && token === props.token) fail(error, infoError);
  }
}

async function changeFollow() {
  if (changing.value || !canFollow.value) return;
  const token = props.token;
  changing.value = true;
  followError.value = '';
  try {
    const result = await api.setUserFollow(token, id, !following.value);
    if (!active || token !== props.token) return;
    Object.assign(home.value, result);
    if (section.value === 'followers') resetList();
  } catch (error) {
    if (active && token === props.token) fail(error, followError);
  } finally {
    if (token === props.token) changing.value = false;
  }
}

function prepareActivity(item) {
  const user = item.targetUser;
  if (item.actionType !== 7 || item.targetType !== 3 || !user?.id ||
      String(user.id) !== String(item.targetId)) return { ...item, card: null };
  const key = String(user.id);
  if (!targets.has(key)) targets.set(key, reactive({ user, pending: false, error: '' }));
  return { ...item, card: targets.get(key) };
}

function targetAction(user) {
  if (String(user.id) === String(props.viewer?.id)) return '';
  switch (user.relationship) {
    case 'NOT_FOLLOWING': return '关注';
    case 'FOLLOWER': return '回关';
    case 'FOLLOWING':
    case 'MUTUAL': return '取消关注';
    default: return '';
  }
}

async function toggleTarget(card) {
  const { user } = card;
  if (card.pending || !targetAction(user)) return;
  const token = props.token;
  const follow = !['FOLLOWING', 'MUTUAL'].includes(user.relationship);
  card.pending = true;
  card.error = '';
  try {
    const result = await api.setUserFollow(token, user.id, follow);
    if (!active || token !== props.token) return;
    Object.assign(user, result);
    if (self.value && home.value) {
      home.value.followingCount = Math.max(0, home.value.followingCount + (follow ? 1 : -1));
      if (section.value === 'following') resetList();
    }
  } catch (error) {
    if (!active || token !== props.token) return;
    if (error.status === 401) emit('unauthorized', error.message);
    else card.error = error.message;
  } finally {
    card.pending = false;
  }
}

async function loadMore() {
  if (busy.value || clearing.value || !props.token || privateList.value) return;
  const version = generation;
  busy.value = true;
  listError.value = '';
  try {
    const data = await api.homeList(id, section.value, cursor, props.token);
    if (version !== generation) return;
    for (const item of data.items) {
      if (seenIds.has(String(item.id))) continue;
      seenIds.add(String(item.id));
      items.value.push(section.value === 'activities' ? prepareActivity(item) : item);
    }
    cursor = data.hasMore ? data.nextCursor : null;
    more.value = data.hasMore;
  } catch (error) {
    if (version === generation) fail(error, listError);
  } finally {
    if (version === generation) busy.value = false;
  }
}

async function clearHistory() {
  if (!self.value || !historyPage.value || clearing.value || busy.value || removing.size) return;
  if (!window.confirm('确定清空所有浏览历史吗？清空后无法恢复。')) return;
  const version = generation;
  clearing.value = true;
  clearError.value = '';
  try {
    await api.clearHistory(props.token);
    if (version !== generation) return;
    items.value = [];
    seenIds.clear();
    cursor = null;
    more.value = false;
    listError.value = '';
    removeErrors.clear();
  } catch (error) {
    if (version === generation) fail(error, clearError);
  } finally {
    if (version === generation) clearing.value = false;
  }
}

async function removeItem(articleId) {
  if (!self.value || clearing.value || removing.has(articleId)) return;
  const version = generation;
  removing.add(articleId);
  removeErrors.delete(articleId);
  try {
    if (historyPage.value) await api.removeHistory(props.token, articleId);
    else await reaction.value.remove(props.token, articleId, false);
    if (version !== generation) return;
    items.value = items.value.filter(item => item.id !== articleId);
    if (!items.value.length && more.value) void loadMore();
  } catch (error) {
    if (version !== generation) return;
    if (error.status === 401) emit('unauthorized', error.message);
    else removeErrors.set(articleId, error.message);
  } finally {
    if (version === generation) removing.delete(articleId);
  }
}

function resetList() {
  generation++;
  clearing.value = false;
  clearError.value = '';
  for (const [key, card] of targets) {
    if (!card.pending) targets.delete(key);
  }
  items.value = [];
  seenIds.clear();
  cursor = null;
  removing.clear();
  removeErrors.clear();
  busy.value = more.value = false;
  listError.value = '';
  void loadMore();
}

function formatTime(time) {
  const date = new Date(time);
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleString('zh-CN', {
    year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit',
  });
}

watch(() => props.token, () => {
  targets.clear();
  home.value = null;
  changing.value = false;
  followError.value = '';
  void loadProfile();
}, { immediate: true });
watch([section, () => props.token, privateList], resetList, { immediate: true });
onUnmounted(() => { active = false; generation++; });
</script>

<template>
  <div class="profile-page">
    <a class="back" href="#">← {{ returning ? '返回搜索结果' : '返回首页' }}</a>
    <div v-if="restoring" class="empty-state" role="status">正在读取资料…</div>
    <div v-else-if="!token" class="empty-state">
      <h3>登录后查看用户主页</h3>
      <button class="button primary" @click="emit('request-login')">登录 / 注册</button>
    </div>
    <template v-else>
      <section class="identity" aria-label="个人资料">
        <svg class="cover" viewBox="0 0 960 104" preserveAspectRatio="xMaxYMid slice" aria-hidden="true">
          <rect width="960" height="104" fill="#e9ede2"/>
          <circle cx="766" cy="60" r="36" fill="#d87a55"/>
          <path d="M0 76 Q120 16 280 69 T570 67 Q660 22 760 81 L960 35 V104H0" fill="#cbd5bd"/>
          <path d="M0 44 Q140 120 354 76 T648 81 Q755 116 890 46 L960 14 V104H0" fill="#a9b89d"/>
          <path d="M280 104 Q413 46 557 84 T855 74 Q920 43 960 51 V104" fill="#82967b"/>
          <path d="M622 32q8 0 12 6q4-7 12-8m-66 18q6 0 9 4q4-6 10-6" fill="none" stroke="#53694f" stroke-width="2"/>
        </svg>
        <div class="profile-body">
          <span class="portrait">{{ Array.from(name)[0] }}
            <img v-if="validAvatarUrl(profile.avatarUrl)" :key="profile.avatarUrl" :src="profile.avatarUrl"
                 alt="" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
          </span>
          <div class="intro">
            <h1>{{ name }} <small v-if="profile.verified ?? profile.isVerified">大V</small></h1>
            <p>{{ profile.bio || '还没有填写个人简介' }}</p>
          </div>
          <button v-if="self" class="button subtle" @click="emit('edit')">编辑资料</button>
          <div v-else-if="canFollow" class="profile-actions">
            <a v-if="home.relationship === 'MUTUAL'" class="button primary" :href="chatUrl(id)">发私信</a>
            <button class="button" :class="following ? 'subtle' : 'primary'"
                    :disabled="changing" @click="changeFollow">
              {{ changing ? '处理中…' : following ? '取消关注' : home.relationship === 'FOLLOWER' ? '回关' : '关注' }}
            </button>
          </div>
        </div>
        <p v-if="infoError || followError" class="warning" role="alert">{{ infoError || followError }}
          <button v-if="infoError" @click="loadProfile">重试</button>
        </p>
        <nav class="stats" aria-label="用户统计">
          <a v-for="[key, label, field] in stats" :key="key" :href="profileUrl(id, key)"
             :aria-current="section === key ? 'page' : undefined">
            <strong>{{ profile[field]?.toLocaleString('zh-CN') ?? '—' }}</strong>{{ label }}
          </a>
        </nav>
      </section>
      <section class="panel" :aria-busy="busy">
        <nav v-if="people" class="tabs" aria-label="关注与粉丝">
          <a v-for="key in ['following', 'followers']" :key="key" :href="profileUrl(id, key)"
             :aria-current="section === key ? 'page' : undefined">{{ key === 'following' ? '关注' : '粉丝' }}</a>
          <a class="return" :href="profileUrl(id)">返回主页</a>
        </nav>
        <nav v-else class="tabs" aria-label="主页内容">
          <a v-for="(label, key) in tabs" :key="key" :href="profileUrl(id, key)"
             :aria-current="section === key ? 'page' : undefined">{{ label }}</a>
        </nav>
        <div v-if="historyPage && self && items.length" class="reaction-meta history-tools">
          <span>按最近浏览时间排序 · 仅自己可见</span>
          <button :disabled="clearing || busy || removing.size > 0" @click="clearHistory">
            {{ clearing ? '清空中…' : '清空历史' }}
          </button>
          <span v-if="clearError" role="alert">{{ clearError }}</span>
        </div>
        <div v-if="privateList" class="blank">{{ historyPage ? '浏览历史' : '收藏' }}仅本人可见</div>
        <ArticleList v-else-if="(section === 'articles' || reaction || historyPage) && items.length" class="profile-articles" :articles="items">
          <template #footer="{ article }">
            <div v-if="(reaction || historyPage) && self" class="reaction-meta">
              <time v-if="historyPage" :datetime="article.viewedAt">浏览于 {{ formatTime(article.viewedAt) }}</time>
              <button type="button" :disabled="clearing || removing.has(article.id)"
                      :aria-label="(historyPage ? '删除浏览记录' : '取消' + reaction.label) + '《' + article.title + '》'" @click="removeItem(article.id)">
                {{ removing.has(article.id) ? '处理中…' : historyPage ? '删除记录' : '取消' + reaction.label }}
              </button>
              <span v-if="removeErrors.has(article.id)" role="alert">{{ removeErrors.get(article.id) }}</span>
            </div>
          </template>
        </ArticleList>
        <ul v-else-if="items.length">
          <li v-for="item in items" :key="item.id">
            <a v-if="people" class="person" :href="profileUrl(item.id)" @click="emit('preview', item)">
              <span class="portrait">{{ Array.from(item.nickname || '知')[0] }}
                <img v-if="validAvatarUrl(item.avatarUrl)" :src="item.avatarUrl" alt="" loading="lazy"
                     referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
              </span>
              <div><strong>{{ item.nickname }} <small v-if="item.isVerified">大V</small></strong>
                <p>{{ item.bio || '还没有填写个人简介' }}</p></div>
              <span aria-hidden="true">→</span>
            </a>
            <article v-else-if="section === 'activities'" class="activity">
              <p>{{ actions[item.actionType] || '更新了动态' }} · <time>{{ formatTime(item.createdAt) }}</time></p>
              <div v-if="item.card" class="target-card">
                <a class="person" :href="profileUrl(item.card.user.id)" @click="emit('preview', item.card.user)">
                  <span class="portrait">{{ Array.from(item.card.user.nickname || '知')[0] }}
                    <img v-if="validAvatarUrl(item.card.user.avatarUrl)" :src="item.card.user.avatarUrl"
                         alt="" loading="lazy" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
                  </span>
                  <div>
                    <strong>{{ item.card.user.nickname || '知集用户' }}
                      <small v-if="item.card.user.isVerified">大V</small>
                    </strong>
                    <p v-if="item.card.user.bio">{{ item.card.user.bio }}</p>
                  </div>
                </a>
                <button v-if="targetAction(item.card.user)" class="button"
                        :class="['FOLLOWING', 'MUTUAL'].includes(item.card.user.relationship) ? 'subtle' : 'primary'"
                        :disabled="item.card.pending" @click="toggleTarget(item.card)">
                  {{ item.card.pending ? '处理中…' : targetAction(item.card.user) }}
                </button>
                <p v-if="item.card.error" role="alert">{{ item.card.error }}</p>
              </div>
              <a v-else-if="item.targetType === 3 && item.targetId" :href="profileUrl(item.targetId)">
                {{ item.targetTitleSnapshot || '查看用户主页' }} ↗
              </a>
              <a v-else-if="item.articleId || (item.targetType === 1 && item.targetId)"
                 :href="articleUrl(item.articleId || item.targetId)">{{ item.targetTitleSnapshot || '查看文章' }} ↗</a>
              <strong v-else>{{ item.targetTitleSnapshot }}</strong>
              <p v-if="item.contentExcerptSnapshot">{{ item.contentExcerptSnapshot }}</p>
            </article>
          </li>
        </ul>
        <div v-if="listError" class="feedback" role="alert">{{ listError }} <button @click="loadMore">重试</button></div>
        <div v-else-if="busy" class="feedback" role="status">正在加载…</div>
        <div v-else-if="!privateList && !items.length && !more" class="blank">
          <svg width="56" height="56" viewBox="0 0 56 56" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true">
            <circle cx="28" cy="28" r="28" fill="#f5f3ec" stroke="none"/>
            <path v-if="section === 'collections'" d="M19 15h18v26l-9-6-9 6z"/>
            <path v-else d="M17 15h15l7 7v19H17z M32 15v8h7 M22 28h12 M22 33h8"/>
          </svg>
          {{ empty[section] }}
        </div>
        <div v-else-if="more" class="feedback"><button class="button subtle" @click="loadMore">加载更多</button></div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.profile-page { max-width: 960px; margin: -20px auto 0; overflow-wrap: anywhere; }
.back, .return { font-size: 13px; color: #666b60; }
.back { display: inline-block; margin-bottom: 18px; }
.identity, .panel { background: white; border: 1px solid var(--line); border-radius: 16px; overflow: hidden; }
.cover { display: block; width: 100%; height: 104px; }
.profile-body, .person { display: flex; gap: 20px; align-items: center; }
.profile-body { padding: 18px 32px 22px; }
.profile-actions { display: flex; gap: 8px; }
.portrait { position: relative; display: grid; place-items: center; overflow: hidden; flex: none;
  width: 48px; height: 48px; color: var(--accent); border-radius: 50%; background: #faede5; font-weight: 600; }
.portrait img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; }
.profile-body .portrait { width: 100px; height: 100px; margin-top: -46px; border: 4px solid white; font-size: 34px; }
.intro, .person div { flex: 1; min-width: 0; }
h1 { font-size: 24px; }
small { font-size: 11px; color: #9d4522; background: #fbead6; border-radius: 5px; padding: 2px 5px; vertical-align: middle; }
p { margin: 4px 0 0; font-size: 13px; color: #676b61; white-space: pre-line; }
.stats, .tabs { display: flex; align-items: center; }
.stats { border-top: 1px solid var(--line); padding: 16px 0; }
.stats a { flex: 1; text-align: center; color: #64675e; font-size: 13px; }
.stats a + a { border-left: 1px solid var(--line); }
.stats strong { color: #292b26; margin-right: 9px; font-size: 19px; font-variant-numeric: tabular-nums; }
.panel { margin-top: 22px; }
.panel .profile-articles { border: 0; border-radius: 0; padding: 0; }
.tabs { gap: 32px; border-bottom: 1px solid var(--line); padding: 0 30px; font-size: 15px; white-space: nowrap; overflow-x: auto; }
.history-tools { padding: 0 20px; justify-content: space-between; }
.tabs a { padding: 17px 0 15px; border-bottom: 2px solid transparent; }
.tabs [aria-current] { font-weight: 600; color: var(--accent); border-color: currentColor; }
.stats a:hover strong, .stats [aria-current] strong, a:hover, .warning, .feedback button, .activity > a { color: var(--accent); }
.return { margin-left: auto; }
.blank, .feedback { display: flex; justify-content: center; align-items: center; gap: 12px; color: #707368; font-size: 14px; padding: 30px 16px; }
.blank { min-height: 260px; flex-direction: column; }
.blank svg { color: #aaa28d; }
.warning { padding: 0 30px 14px; }
.warning button, .feedback button:not(.button) { text-decoration: underline; }
ul { list-style: none; margin: 0; padding: 0 30px; }
li + li { border-top: 1px solid var(--line); }
.person, article { padding: 20px 0; }
.reaction-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 4px 14px;
  margin-top: 8px; color: #64675e; font-size: 13px; }
.reaction-meta button { padding: 5px 0; color: var(--accent); font-weight: 600; }
.reaction-meta button:hover { text-decoration: underline; }
.reaction-meta [role="alert"] { color: var(--accent); flex-basis: 100%; }
.activity > strong, .activity > a { display: block; margin-top: 6px; }
.target-card { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center;
  gap: 10px; margin-top: 12px; padding: 16px; background: #faf9f6; border-radius: 12px; }
.target-card .person { padding: 0; gap: 12px; }
.target-card .button { padding: 8px 14px; }
.target-card [role="alert"] { grid-column: 1 / -1; color: var(--accent); }
.person > span:last-child { color: #8a8d82; }
@media(max-width: 600px) {
  .profile-page { margin-top: -10px; }
  .profile-body { padding: 0 18px 18px; display: grid; grid-template-columns: 1fr auto; gap: 10px; }
  .cover { height: 84px; }
  .profile-body .portrait { width: 78px; height: 78px; margin-top: -30px; }
  .profile-body > button, .profile-actions { grid-column: 2; grid-row: 1; margin-top: 10px; }
  .profile-body .button { padding: 7px 10px; }
  .intro { grid-column: 1 / -1; }
  h1 { font-size: 21px; }
  .stats strong { display: block; margin: 0; font-size: 17px; }
  .tabs { justify-content: space-between; padding: 0 14px; font-size: 13px; gap: 6px; }
  ul { padding: 0 16px; }
  .person { gap: 12px; }
  .target-card { padding: 12px; }
  .target-card .portrait { width: 38px; height: 38px; }
  .target-card .button { font-size: 12px; padding: 7px 9px; }
  .warning { padding: 0 18px 12px; }
}
</style>
