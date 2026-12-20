<script setup>
import { onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import { api, FollowRelationship } from './api.js';
import { highlightNickname } from './searchHighlight.js';
import { validAvatarUrl } from './validation.js';
import { profileUrl } from './profileRoute.js';

const props = defineProps({
  token: { type: String, default: '' },
  currentUserId: { type: [String, Number], default: null },
});
const emit = defineEmits(['request-login', 'unauthorized', 'preview']);

const MAX_KEYWORD_LENGTH = 64;
const PAGE_SIZE = 20;
const tabs = [
  { value: 'users', label: '用户' },
  { value: 'articles', label: '文章' },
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
  return {
    keyword: (params.get('q') || '').trim().slice(0, MAX_KEYWORD_LENGTH).trimEnd(),
    type: params.get('type') === 'articles' ? 'articles' : 'users',
  };
}

const initial = readLocation();
const keyword = ref(initial.keyword);
const input = ref(initial.keyword);
const type = ref(initial.type);
const users = ref([]);
const loading = ref(false);
const error = ref('');
const hasMore = ref(false);
const followErrors = reactive(new Map());
const pendingFollows = reactive(new Map());
let page = 0;
let searchVersion = 0;

async function loadUsers() {
  if (loading.value) return;
  const version = searchVersion;
  const nextPage = page + 1;
  const token = props.token;
  loading.value = true;
  error.value = '';
  try {
    const pending = [...pendingFollows.values()]
      .filter(operation => operation.token === token)
      .map(operation => operation.request);
    await Promise.allSettled(pending);
    if (version !== searchVersion || token !== props.token) return;
    const result = await api.searchUsers(keyword.value, nextPage, PAGE_SIZE, token);
    if (version !== searchVersion || token !== props.token) return;
    const seenIds = new Set(users.value.map(user => user.id));
    for (const user of result.items) {
      if (seenIds.has(user.id)) continue;
      users.value.push(user);
      seenIds.add(user.id);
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
  users.value = [];
  page = 0;
  loading.value = false;
  error.value = '';
  hasMore.value = false;
  followErrors.clear();
  if (keyword.value && type.value === 'users') void loadUsers();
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
    if (token !== props.token) return;
    const current = users.value.find(item => item.id === user.id);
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
    if (nextType === 'articles') url.searchParams.set('type', nextType);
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
  if (nextKeyword) navigate(nextKeyword, type.value);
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
      aria-label="用户昵称"
      placeholder="输入用户昵称"
      :maxlength="MAX_KEYWORD_LENGTH"
      required
    />
    <button class="button primary" type="submit">搜索</button>
  </form>

  <slot v-if="!keyword" />
  <section v-else aria-labelledby="search-title">
    <nav class="search-tabs" aria-label="结果类型">
      <a
        v-for="tab in tabs"
        :key="tab.value"
        :href="searchUrl(keyword, tab.value).href"
        :aria-current="type === tab.value ? 'page' : undefined"
        @click="selectType($event, tab.value)"
      >{{ tab.label }}</a>
    </nav>

    <div v-if="type === 'articles'" class="empty-state search-empty">
      <h3>暂无文章结果</h3>
    </div>
    <div v-else :aria-busy="loading">
      <ul v-if="users.length" class="search-users">
        <li v-for="user in users" :key="user.id" class="search-user">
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
                  v-for="(part, index) in highlightNickname(user.nickname || '知集用户', keyword)"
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
        <button class="button subtle" type="button" @click="loadUsers">重试</button>
      </div>
      <p v-else-if="loading" class="search-feedback" role="status">正在搜索用户…</p>
      <div v-else-if="!users.length" class="empty-state search-empty">
        <h3 role="status">没有找到匹配的用户</h3>
      </div>
      <div v-else-if="hasMore" class="search-feedback">
        <button class="button subtle" type="button" @click="loadUsers">加载更多</button>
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

.search-users {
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

.search-user + .search-user {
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

.search-user-name mark {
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
</style>
