<script setup>
import { onUnmounted, ref, watch } from 'vue';
import ArticleList from './ArticleList.vue';
import { api } from './api.js';

const props = defineProps({
  token: { type: String, default: '' },
  restoring: Boolean,
});
const emit = defineEmits(['request-login', 'unauthorized']);
const articles = ref([]);
const loading = ref(false);
const error = ref('');
const retryRefresh = ref(false);
const hasMore = ref(false);
const seen = new Set();
let cursor = null;
let version = 0;

async function load(refresh = false) {
  if (!props.token || loading.value) return;
  const requestVersion = version;
  retryRefresh.value = refresh;
  loading.value = true;
  error.value = '';
  try {
    const page = await api.followingFeed(props.token, refresh ? null : cursor);
    if (requestVersion !== version) return;
    if (refresh) {
      articles.value = [];
      seen.clear();
    }
    for (const article of page.items) {
      if (seen.has(article.id)) continue;
      seen.add(article.id);
      articles.value.push(article);
    }
    cursor = page.nextCursor;
    hasMore.value = page.hasMore;
  } catch (failure) {
    if (requestVersion !== version) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else error.value = failure.message;
  } finally {
    if (requestVersion === version) loading.value = false;
  }
}

watch(() => props.token, () => {
  version++;
  articles.value = [];
  seen.clear();
  cursor = null;
  loading.value = false;
  error.value = '';
  hasMore.value = false;
  void load();
}, { immediate: true });

onUnmounted(() => { version++; });
</script>

<template>
  <section aria-labelledby="following-title">
    <div class="feed-heading">
      <div>
        <h1 id="following-title">关注</h1>
        <p>你关注的作者发布的文章，按发布时间从新到旧排列</p>
      </div>
      <button v-if="token" class="button subtle" type="button" :disabled="loading" @click="load(true)">刷新</button>
    </div>
    <p v-if="restoring" role="status">正在读取账号…</p>
    <div v-else-if="!token" class="empty-state">
      <h3>登录后查看关注作者的最新文章</h3>
      <button type="button" class="button primary" @click="emit('request-login')">登录 / 注册</button>
    </div>
    <div v-else :aria-busy="loading">
      <ArticleList v-if="articles.length" :articles="articles" />
      <div v-if="error" class="feed-feedback">
        <p role="alert">{{ error }}</p>
        <button type="button" class="button subtle" @click="load(retryRefresh)">重试</button>
      </div>
      <p v-else-if="loading" class="feed-feedback" role="status">正在加载文章…</p>
      <div v-else-if="!articles.length && !hasMore" class="empty-state">
        <h3>暂时没有关注作者的文章</h3>
        <a class="button primary" href="/">去首页发现作者</a>
      </div>
      <div v-else-if="hasMore" class="feed-feedback">
        <p v-if="!articles.length">本页暂无可展示的文章，可继续查看更早的文章。</p>
        <button type="button" class="button subtle" @click="load()">加载更多</button>
      </div>
      <p v-else class="feed-feedback" role="status">已看完全部文章</p>
    </div>
  </section>
</template>

<style scoped>
.feed-heading { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 24px; }
.feed-heading .button { flex: none; }
.feed-heading p, .feed-feedback { color: var(--muted); font-size: 14px; }
.feed-heading p { margin: 8px 0 0; }
.feed-feedback { margin: 24px 0; text-align: center; }
.empty-state .button { margin-top: 10px; }
</style>
