<script setup>
import { computed, ref, watch } from 'vue';
import { api } from './api.js';
import ArticleComments from './ArticleComments.vue';
import ArticleReactions from './ArticleReactions.vue';
import ArticleEditor from './ArticleEditor.vue';
import { articleBlocks, articleDraft } from './article.js';
import { profileUrl } from './profileRoute.js';
import { validAvatarUrl } from './validation.js';

const props = defineProps({
  id: { type: String, required: true }, token: String, restoring: Boolean, currentUserId: String,
});
const emit = defineEmits(['request-login', 'unauthorized', 'deleted']);
const deleting = ref(false);
const deleteError = ref('');
const ownArticle = computed(() => props.token && props.currentUserId === article.value?.authorId);
const article = ref(null);
const editDraft = ref(null);
const saved = ref(false);
function startEdit() {
  if (!ownArticle.value || deleting.value) return;
  saved.value = false;
  deleteError.value = '';
  try {
    editDraft.value = articleDraft(article.value);
    window.scrollTo(0, 0);
  } catch (failure) {
    deleteError.value = failure.message;
  }
}
function finishEdit(changes) {
  if (changes) {
    Object.assign(article.value, changes);
    saved.value = true;
  }
  editDraft.value = null;
  window.scrollTo(0, 0);
}
const error = ref(null);
const blocks = computed(() => articleBlocks(article.value.body, article.value.bodyImages));
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'long', timeStyle: 'short' });

async function load(token = props.token) {
  error.value = null;
  try {
    article.value = await api.articleDetail(props.id, token);
  } catch (failure) {
    if (failure.status === 401 && token) {
      if (token === props.token) emit('unauthorized', failure.message);
      return load('');
    }
    error.value = failure;
  }
}
async function removeArticle() {
  if (!ownArticle.value || deleting.value) return;
  if (!window.confirm('确定删除这篇文章吗？文章及其所有评论将不可见，删除后无法恢复。')) return;
  const token = props.token;
  deleting.value = true;
  deleteError.value = '';
  try {
    await api.deleteArticle(token, props.id);
    if (token === props.token) emit('deleted');
  } catch (failure) {
    if (token !== props.token) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else deleteError.value = failure.message;
  } finally {
    deleting.value = false;
  }
}
// 等账号恢复后再查询详情，避免先以游客身份读取再重复计数。
watch(() => props.restoring, restoring => {
  if (!restoring) void load();
}, { immediate: true });
</script>

<template>
  <section v-if="error" class="empty-state">
    <h1 role="alert">{{ error.message }}</h1>
    <a v-if="error.status === 404" class="button primary" href="/">返回首页</a>
    <button v-else type="button" class="button primary" @click="load()">重新加载</button>
  </section>
  <p v-else-if="!article" role="status">正在加载文章…</p>
  <ArticleEditor v-if="editDraft" v-show="ownArticle" :token="ownArticle ? token : ''"
                 :article-id="id" :initial-draft="editDraft" @saved="finishEdit" @cancel="finishEdit()"
                 @unauthorized="emit('unauthorized', $event)" />
  <article v-if="article" v-show="!editDraft || !ownArticle" class="reader">
    <header>
      <p v-if="saved" role="status">文章已更新</p>
      <h1>{{ article.title }}</h1>
      <div class="byline">
        <a :href="profileUrl(article.authorId)">
          <img v-if="validAvatarUrl(article.authorAvatarUrl)" :src="article.authorAvatarUrl"
               alt="" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
          {{ article.authorNickname || '知集用户' }}
        </a>
        <time :datetime="article.publishedAt">{{ dateFormat.format(new Date(article.publishedAt)) }}</time>
        <span>{{ article.viewCount }} 阅读</span>
        <button v-if="ownArticle" :disabled="deleting" @click="startEdit">修改文章</button>
        <button v-if="ownArticle" :disabled="deleting" @click="removeArticle">
          {{ deleting ? '删除中…' : '删除文章' }}
        </button>
      </div>
      <p v-if="ownArticle && deleteError" role="alert">{{ deleteError }}</p>
      <p v-if="article.summary" class="summary">{{ article.summary }}</p>
    </header>
    <img v-if="validAvatarUrl(article.coverImagePath)" class="cover" :src="article.coverImagePath"
         alt="" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
    <div class="body">
      <template v-for="(block, index) in blocks" :key="index">
        <p v-if="block.text !== undefined">{{ block.text }}</p>
        <img v-else-if="validAvatarUrl(block.imagePath)" :src="block.imagePath" alt="正文插图"
             loading="lazy" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
      </template>
    </div>
    <ArticleReactions :article="article" :token="token" :restoring="restoring"
                      @request-login="emit('request-login')" @unauthorized="emit('unauthorized', $event)" />
    <p v-if="restoring" role="status">正在加载评论…</p>
    <p v-else-if="!token">
      <button type="button" class="button subtle" @click="emit('request-login')">登录后查看评论和回复</button>
    </p>
    <ArticleComments v-else :article-id="id" :author-id="article.authorId" :token="token"
                     :current-user-id="currentUserId" :count="article.commentCount ?? 0"
                     @update-count="article.commentCount = $event"
                     @request-login="emit('request-login')" @unauthorized="emit('unauthorized', $event)" />
  </article>
</template>

<style scoped>
.reader { max-width: 780px; margin: 0 auto; overflow-wrap: anywhere; }
.byline button, [role="alert"] { color: var(--accent); }
h1 { line-height: 1.4; margin-bottom: 20px; }
.byline { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 20px; font-size: 14px; color: var(--muted); }
.byline a { display: inline-flex; align-items: center; gap: 10px; color: var(--accent); font-weight: 600; }
.byline img { width: 36px; height: 36px; border-radius: 50%; object-fit: cover; }
.summary { margin: 28px 0; padding: 4px 18px; border-left: 3px solid var(--accent); color: #626359; line-height: 1.85; }
.body { margin-top: 32px; font-size: clamp(16px, 2vw, 18px); line-height: 1.95; }
.body p { margin: 0; min-height: 1.95em; white-space: pre-wrap; }
.cover, .body img { max-width: 100%; height: auto; border-radius: 10px; }
.cover:not([hidden]), .body img:not([hidden]) { display: block; margin: 24px auto; }
</style>
