<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import { api, FollowRelationship } from './api.js';
import { highlightText } from './searchHighlight.js';
import { validAvatarUrl } from './validation.js';
import { profileUrl } from './profileRoute.js';
import { articleUrl } from './article.js';

const props = defineProps({
  token: { type: String, default: '' },
  currentUserId: { type: [String, Number], default: null },
});
const emit = defineEmits(['request-login', 'unauthorized', 'preview']);

const MAX_KEYWORD_LENGTH = 64;
const PAGE_SIZE = 20;
const tabs = [
  { value: 'articles', label: '文章' },
  { value: 'users', label: '用户' },
];
const relationshipLabels = {
  [FollowRelationship.NOT_FOLLOWING]: '未关注',
  [FollowRelationship.FOLLOWING]: '已关注',
  [FollowRelationship.FOLLOWER]: '对方已关注你',
  [FollowRelationship.MUTUAL]: '互关',
  [FollowRelationship.SELF]: '本人',
};

function readLocation() {
  const params = new URLSearchParams(window.location.search);
  const keyword = (params.get('q') || '').trim().slice(0, MAX_KEYWORD_LENGTH).trimEnd();
  return {
    keyword,
    type: keyword && params.get('type') === 'users' ? 'users' : 'articles',
  };
}

const initial = readLocation();
const keyword = ref(initial.keyword);
const input = ref(initial.keyword);
const type = ref(initial.type);
const results = ref([]);
const isArticles = computed(() => type.value === 'articles');
const loginRequired = computed(() => Boolean(keyword.value) && !props.token);
const resultLabel = computed(() => isArticles.value ? '文章' : '用户');
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium' });
const loading = ref(false);
const error = ref('');
const hasMore = ref(false);
const followErrors = reactive(new Map());
const pendingFollows = reactive(new Map());
let page = 0;
let searchVersion = 0;

async function loadResults() {
  if (loading.value || loginRequired.value) return;
  const version = searchVersion;
  const nextPage = page + 1;
  const token = props.token;
  loading.value = true;
  error.value = '';
  try {
    if (!isArticles.value) {
      const pending = [...pendingFollows.values()]
        .filter(operation => operation.token === token)
        .map(operation => operation.request);
      await Promise.allSettled(pending);
      if (version !== searchVersion || token !== props.token) return;
    }
    const search = isArticles.value ? api.searchArticles : api.searchUsers;
    const result = keyword.value
      ? await search(keyword.value, nextPage, PAGE_SIZE, token)
      : await api.listArticles(nextPage, PAGE_SIZE, token);
    if (version !== searchVersion || token !== props.token) return;
    const seenIds = new Set(results.value.map(item => item.id));
    for (const item of result.items) {
      if (seenIds.has(item.id)) continue;
      results.value.push(item);
      seenIds.add(item.id);
    }
    page = nextPage;
    hasMore.value = result.hasMore;
  } catch (failure) {
    if (version === searchVersion && token === props.token) {
      if (failure.status === 401 && token) emit('unauthorized', failure.message);
      else error.value = failure.message;
    }
  } finally {
    if (version === searchVersion) loading.value = false;
  }
}

function refreshResults() {
  searchVersion++;
  results.value = [];
  page = 0;
  loading.value = false;
  error.value = '';
  hasMore.value = false;
  followErrors.clear();
  void loadResults();
}

function showSearch(nextKeyword, nextType) {
  keyword.value = nextKeyword;
  input.value = nextKeyword;
  type.value = nextType;
  refreshResults();
}

function canFollow(user) {
  return user.relationship !== FollowRelationship.SELF &&
    String(props.currentUserId) !== user.id &&
    (!props.token || Object.hasOwn(relationshipLabels, user.relationship));
}

function isFollowing(user) {
  return user.relationship === FollowRelationship.FOLLOWING ||
    user.relationship === FollowRelationship.MUTUAL;
}

function isChangingFollow(userId) {
  return pendingFollows.get(userId)?.token === props.token;
}

function followButtonLabel(user) {
  if (isChangingFollow(user.id)) return '处理中…';
  if (isFollowing(user)) return '取关';
  return user.relationship === FollowRelationship.FOLLOWER ? '回关' : '关注';
}

async function toggleFollow(user) {
  if (!canFollow(user) || isChangingFollow(user.id)) return;
  const token = props.token;
  if (!token) {
    emit('request-login');
    return;
  }

  const version = searchVersion;
  followErrors.delete(user.id);
  const request = api.setUserFollow(token, user.id, !isFollowing(user));
  pendingFollows.set(user.id, { token, request });
  try {
    const result = await request;
    if (token !== props.token || isArticles.value) return;
    const current = results.value.find(item => item.id === user.id);
    if (current) {
      current.relationship = result.relationship;
      current.followerCount = result.followerCount;
    }
  } catch (failure) {
    if (token !== props.token) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else if (version === searchVersion) followErrors.set(user.id, failure.message);
  } finally {
    if (pendingFollows.get(user.id)?.request === request) pendingFollows.delete(user.id);
  }
}

function searchUrl(nextKeyword, nextType) {
  const url = new URL(window.location.href);
  url.searchParams.delete('q');
  url.searchParams.delete('type');
  if (nextKeyword) {
    url.searchParams.set('q', nextKeyword);
    if (nextType === 'users') url.searchParams.set('type', nextType);
  }
  return url;
}

function navigate(nextKeyword, nextType) {
  const url = searchUrl(nextKeyword, nextType);
  if (url.href !== window.location.href) window.history.pushState(null, '', url);
  showSearch(nextKeyword, nextType);
}

function submit() {
  const nextKeyword = input.value.trim();
  if (!nextKeyword) return;
  navigate(nextKeyword, type.value);
  if (loginRequired.value) emit('request-login');
}

function selectType(event, nextType) {
  if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  event.preventDefault();
  if (type.value !== nextType) navigate(keyword.value, nextType);
}

function syncLocation() {
  const location = readLocation();
  showSearch(location.keyword, location.type);
}

watch(() => props.token, refreshResults);

onMounted(() => {
  window.addEventListener('popstate', syncLocation);
  syncLocation();
});

onUnmounted(() => {
  searchVersion++;
  window.removeEventListener('popstate', syncLocation);
});
</script>

<template>
  <slot v-if="!keyword" name="intro" />
  <h1 v-else id="search-title" class="search-title">搜索结果</h1>

  <form class="search-form" role="search" @submit.prevent="submit">
    <input
      v-model="input"
      type="search"
      :aria-label="isArticles ? '文章关键词' : '用户昵称'"
      :placeholder="isArticles ? '输入文章关键词' : '输入用户昵称'"
      :maxlength="MAX_KEYWORD_LENGTH"
      required
    />
    <button class="button primary" type="submit">搜索</button>
  </form>

  <section :class="{ 'article-section': !keyword }" :aria-labelledby="keyword ? 'search-title' : 'articles-title'">
    <div v-if="!keyword" class="section-heading">
      <h2 id="articles-title">热门文章</h2>
      <span>按点赞、收藏和评论综合排序</span>
    </div>
    <nav v-else class="search-tabs" aria-label="结果类型">
      <a
        v-for="tab in tabs"
        :key="tab.value"
        :href="searchUrl(keyword, tab.value).href"
        :aria-current="type === tab.value ? 'page' : undefined"
        @click="selectType($event, tab.value)"
      >{{ tab.label }}</a>
    </nav>

    <div v-if="loginRequired" class="empty-state search-empty">
      <h3>登录后即可搜索{{ resultLabel }}</h3>
      <button class="button primary" type="button" @click="emit('request-login')">登录 / 注册</button>
    </div>
    <div v-else :aria-busy="loading">
      <ul v-if="isArticles && results.length" class="search-list">
        <li v-for="article in results" :key="article.id">
          <article class="search-article">
            <div class="article-info">
              <h2><a :href="articleUrl(article.id)">
                <component
                  :is="part.highlighted ? 'mark' : 'span'"
                  v-for="(part, index) in highlightText(article.title, keyword)"
                  :key="index"
                >{{ part.text }}</component>
              </a></h2>
              <p v-if="article.summary?.trim() || article.articlePrefix" class="article-summary">
                <component
                  :is="part.highlighted ? 'mark' : 'span'"
                  v-for="(part, index) in highlightText(article.summary?.trim() || article.articlePrefix, keyword)"
                  :key="index"
                >{{ part.text }}</component>
              </p>
              <div class="article-meta">
                <a :href="profileUrl(article.authorId)">{{ article.authorNickname || '知集用户' }}</a>
                <time :datetime="article.publishedAt">{{ dateFormat.format(new Date(article.publishedAt)) }}</time>
                <span>{{ article.likeCount ?? 0 }} 赞</span>
                <span>{{ article.commentCount ?? 0 }} 评论</span>
                <span>{{ article.favoriteCount ?? 0 }} 收藏</span>
              </div>
            </div>
            <img v-if="validAvatarUrl(article.coverImagePath)" :key="article.coverImagePath"
              :src="article.coverImagePath" class="article-cover" alt="" loading="lazy"
              referrerpolicy="no-referrer" @error="$event.currentTarget.hidden = true" />
          </article>
        </li>
      </ul>
      <ul v-else-if="results.length" class="search-list">
        <li v-for="user in results" :key="user.id" class="search-user">
          <a class="search-avatar" :href="profileUrl(user.id)" :aria-label="user.nickname + '的主页'" @click="emit('preview', user)">
            {{ Array.from(user.nickname || '知')[0] }}
            <img
              v-if="validAvatarUrl(user.avatarUrl)"
              :src="user.avatarUrl"
              alt=""
              width="48"
              height="48"
              loading="lazy"
              referrerpolicy="no-referrer"
              @error="$event.currentTarget.hidden = true"
            />
          </a>
          <div class="search-user-details">
            <div class="search-user-name">
              <a :href="profileUrl(user.id)" @click="emit('preview', user)"><strong>
                <component
                  :is="part.highlighted ? 'mark' : 'span'"
                  v-for="(part, index) in highlightText(user.nickname || '知集用户', keyword)"
                  :key="index"
                >{{ part.text }}</component>
              </strong></a>
              <span v-if="user.isVerified" class="search-verified">大V</span>
            </div>
            <div class="search-user-counts">
              <span>{{ user.followerCount }} 粉丝</span>
              <span>{{ user.articleCount }} 文章</span>
              <span v-if="token && Object.hasOwn(relationshipLabels, user.relationship)" role="status">
                {{ relationshipLabels[user.relationship] }}
              </span>
            </div>
            <p
              v-if="followErrors.has(user.id)"
              :id="`follow-error-${user.id}`"
              class="search-follow-error"
              role="alert"
            >{{ followErrors.get(user.id) }}</p>
          </div>
          <button
            v-if="canFollow(user)"
            class="button search-follow"
            :class="isFollowing(user) ? 'subtle' : 'primary'"
            :disabled="isChangingFollow(user.id)"
            :aria-describedby="followErrors.has(user.id) ? `follow-error-${user.id}` : undefined"
            type="button"
            @click="toggleFollow(user)"
          >{{ followButtonLabel(user) }}</button>
        </li>
      </ul>
      <div v-if="error" class="search-feedback">
        <p role="alert">{{ error }}</p>
        <button class="button subtle" type="button" @click="loadResults">重试</button>
      </div>
      <p v-else-if="loading" class="search-feedback" role="status">
        {{ keyword ? '正在搜索' + resultLabel + '…' : '正在加载文章…' }}
      </p>
      <div v-else-if="!results.length" class="empty-state search-empty">
        <h3 role="status">{{ keyword ? '没有找到匹配的' + resultLabel : '暂无文章' }}</h3>
      </div>
      <div v-else-if="hasMore" class="search-feedback">
        <button class="button subtle" type="button" @click="loadResults">加载更多</button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.search-user-name a:hover { color: var(--accent); }
.search-title {
  margin-bottom: 20px;
}

.search-form {
  display: flex;
  gap: 10px;
  max-width: 540px;
  margin-bottom: 28px;
}

.search-form input {
  flex: 1;
  min-width: 0;
  color: inherit;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 9px 14px;
}

.search-form button {
  flex: none;
}

.search-tabs {
  display: flex;
  gap: 28px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--line);
}

.search-tabs a {
  padding: 8px 2px;
  color: var(--muted);
  border-bottom: 2px solid transparent;
}

.search-tabs [aria-current='page'] {
  color: var(--accent);
  border-color: var(--accent);
  font-weight: 600;
}

.search-list {
  margin: 0;
  padding: 0;
  list-style: none;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
}

.search-user {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 16px;
}

.search-list > li + li {
  border-top: 1px solid var(--line);
}

.search-avatar {
  position: relative;
  flex: 0 0 48px;
  height: 48px;
  display: grid;
  place-items: center;
  overflow: hidden;
  border-radius: 50%;
  background: #f5eee8;
  color: var(--accent);
  font-weight: 600;
}

.search-avatar img {
  position: absolute;
  inset: 0;
  object-fit: cover;
}

.search-user-details {
  min-width: 0;
  flex: 1;
}

.search-follow {
  flex: none;
  padding: 8px 12px;
}

.search-follow-error {
  margin: 6px 0 0;
  color: var(--accent);
  font-size: 13px;
  overflow-wrap: anywhere;
}

.search-user-name,
.search-user-counts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  overflow-wrap: anywhere;
}

.search-list mark {
  color: #8d321f;
  background: #f8e4d6;
  border-radius: 3px;
}

.search-user-counts {
  margin-top: 3px;
  color: #66695e;
  font-size: 13px;
}

.search-verified {
  padding: 1px 7px;
  border-radius: 4px;
  background: #f5eee8;
  color: var(--accent);
  font-size: 12px;
}

.search-empty {
  min-height: 250px;
}

.search-feedback {
  margin: 20px 0;
  text-align: center;
}

.search-article {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 20px;
}

.article-info {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}

.article-info h2 {
  margin: 0;
  font-size: 18px;
  line-height: 1.5;
}

.article-summary {
  margin: 6px 0 0;
  color: var(--muted);
  line-height: 1.65;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.article-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  margin-top: 10px;
  color: var(--muted);
  font-size: 13px;
}

.article-meta a { color: var(--accent); }
.article-meta a:hover { text-decoration: underline; }

.article-cover {
  width: min(26%, 156px);
  aspect-ratio: 3 / 2;
  object-fit: cover;
  border-radius: 8px;
}

@media (max-width: 540px) {
  .search-article { padding: 14px; gap: 10px; align-items: flex-start; }
  .article-cover { aspect-ratio: 1; }
  .article-info h2 { font-size: 16px; }
  .article-meta { gap: 4px 10px; }
}
</style>
