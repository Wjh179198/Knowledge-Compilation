<script setup>
import { nextTick, onMounted, reactive, ref, watch } from 'vue';
import { api } from './api.js';
import CommentEditor from './CommentEditor.vue';
import { commentParts } from './mentions.js';
import { profileUrl } from './profileRoute.js';
import { validAvatarUrl } from './validation.js';

const props = defineProps({
  articleId: String, authorId: String, currentUserId: String, token: String, count: Number,
});
const emit = defineEmits(['request-login', 'unauthorized', 'update-count']);
const deletingId = ref(null);
const deleteError = ref(null);
const editor = ref(null);
const draft = ref({ text: '', mentions: [] });
const target = ref(null);
const posting = ref(false);
const error = ref('');
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' });

function page() {
  return { items: [], cursor: null, more: true, loading: false, error: '', open: false };
}
const roots = reactive(page());
const threads = reactive({});

async function load(list, rootId = null) {
  if (list.loading || !list.more) return;
  list.loading = true;
  list.error = '';
  const token = props.token;
  try {
    const data = await api.comments(props.articleId, rootId, list.cursor, token);
    // 首次读取与发表可能同时完成，保留本地刚插入的评论。
    const seen = new Set(list.items.map(item => item.id));
    for (const item of data.items) {
      if (seen.has(item.id)) continue;
      seen.add(item.id);
      list.items.push(item);
      if (!rootId) threads[item.id] = page();
    }
    list.more = data.hasMore;
    list.cursor = data.nextCursor;
  } catch (failure) {
    if (failure.status === 401 && token && token === props.token) {
      emit('unauthorized', failure.message);
    }
    list.error = failure.message;
  } finally {
    list.loading = false;
  }
}
onMounted(() => load(roots));

function toggle(root) {
  const list = threads[root.id];
  list.open = !list.open;
  if (list.open && !list.items.length) load(list, root.id);
}

function reply(item) {
  if (!props.token) return emit('request-login');
  target.value = item;
  editor.value.focus();
}

watch(() => props.token, (token, previous) => {
  if (token && roots.error) load(roots);
  if (previous) {
    draft.value = { text: '', mentions: [] };
    target.value = null;
    error.value = '';
    deleteError.value = null;
  }
});

async function removeComment(root, item) {
  if (!props.token || item.authorId !== props.currentUserId || posting.value || deletingId.value) return;
  const thread = threads[root.id];
  const isRoot = item.id === root.id;
  const warning = isRoot ? '确定删除这条评论及其全部回复吗？' : '确定删除这条回复吗？';
  if (!window.confirm(warning + '删除后无法恢复。')) return;
  const token = props.token;
  deletingId.value = item.id;
  deleteError.value = null;
  try {
    const { commentCount } = await api.deleteComment(token, props.articleId, item.id);
    if (token !== props.token) return;
    if (isRoot) {
      roots.items = roots.items.filter(entry => entry.id !== item.id);
      delete threads[root.id];
    } else {
      thread.items = thread.items.filter(entry => entry.id !== item.id);
      root.replyCount = Math.max(0, root.replyCount - 1);
      if (!root.replyCount) thread.open = false;
    }
    if (target.value?.id === item.id || (isRoot && target.value?.rootCommentId === root.id)) {
      target.value = null;
    }
    emit('update-count', commentCount);
  } catch (failure) {
    if (token !== props.token) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else deleteError.value = { id: item.id, message: failure.message };
  } finally {
    deletingId.value = null;
  }
}

async function publish() {
  if (posting.value || deletingId.value) return;
  if (!props.token) return emit('request-login');
  const token = props.token;
  posting.value = true;
  error.value = '';
  try {
    const { comment, commentCount } = await api.postComment(
      token, props.articleId, draft.value.text, target.value, draft.value.mentions,
    );
    if (token !== props.token) return;
    const rootId = comment.rootCommentId;
    const list = rootId ? threads[rootId] : roots;
    if (!list.items.some(item => item.id === comment.id)) {
      list.items.unshift(comment);
      if (rootId) {
        const root = roots.items.find(item => item.id === rootId);
        if (root.replyCount === 0) list.more = false;
        root.replyCount++;
        list.open = true;
      } else {
        threads[comment.id] = page();
      }
    }
    emit('update-count', commentCount);
    draft.value = { text: '', mentions: [] };
    target.value = null;
    await nextTick();
    document.getElementById('comment-' + comment.id)?.scrollIntoView({ block: 'nearest' });
  } catch (failure) {
    if (token !== props.token) return;
    if (failure.status === 401) emit('unauthorized', failure.message);
    else error.value = failure.message;
  } finally {
    posting.value = false;
  }
}
</script>

<template>
  <section class="comments" aria-labelledby="comments-title">
    <h2 id="comments-title">评论 <span>{{ count }}</span></h2>
    <form v-if="token" @submit.prevent="publish">
      <div v-if="target" class="actions">
        <span>回复 {{ target.authorNickname }}</span>
        <button type="button" :disabled="posting" @click="target = null">取消回复</button>
      </div>
      <CommentEditor v-model="draft" ref="editor" :token="token" :posting="posting" :blocked="!!deletingId"
                     :replying="!!target" @unauthorized="emit('unauthorized', $event)" />
      <p v-if="error" role="alert">{{ error }}</p>
    </form>
    <p v-else class="guest"><button @click="emit('request-login')">登录</button>后参与讨论</p>

    <div v-for="root in roots.items" :key="root.id" class="thread">
      <div v-for="item in threads[root.id].open ? [root, ...threads[root.id].items] : [root]"
           :key="item.id" :id="'comment-' + item.id" class="entry" :class="{ nested: item.rootCommentId }">
        <a class="avatar" :href="profileUrl(item.authorId)" :aria-label="item.authorNickname + '的主页'">
          {{ Array.from(item.authorNickname || '知')[0] }}
          <img v-if="validAvatarUrl(item.authorAvatarUrl)" :src="item.authorAvatarUrl" alt=""
               loading="lazy" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
        </a>
        <div class="text">
          <a class="name" :href="profileUrl(item.authorId)">{{ item.authorNickname || '知集用户' }}</a>
          <small v-if="item.authorId === authorId">作者</small>
          <template v-if="item.rootCommentId">
            回复 <a :href="profileUrl(item.replyToUserId)">{{ item.replyToNickname }}</a>
          </template>
          <p>
            <template v-for="(part, i) in commentParts(item.content, item.mentions)" :key="i">
              <a v-if="part.userId" class="mention" :href="profileUrl(part.userId)">{{ part.text }}</a>
              <template v-else>{{ part.text }}</template>
            </template>
          </p>
          <time :datetime="item.createdAt">{{ dateFormat.format(new Date(item.createdAt)) }}</time>
          <button :disabled="posting" @click="reply(item)">回复</button>
          <button v-if="token && item.authorId === currentUserId"
                  :disabled="posting || !!deletingId || threads[root.id].loading"
                  @click="removeComment(root, item)">
            {{ deletingId === item.id ? '删除中…' : '删除' }}
          </button>
          <button v-if="!item.rootCommentId && root.replyCount" :aria-expanded="threads[root.id].open"
                  @click="toggle(root)">
            {{ threads[root.id].open ? '收起回复' : '展开 ' + root.replyCount + ' 条回复' }}
          </button>
          <p v-if="deleteError?.id === item.id" role="alert">{{ deleteError.message }}</p>
        </div>
      </div>
      <div v-if="threads[root.id].open" class="nested">
        <p v-if="threads[root.id].error" role="alert">{{ threads[root.id].error }}</p>
        <button v-if="threads[root.id].more" :disabled="threads[root.id].loading || !!deletingId"
                @click="load(threads[root.id], root.id)">
          {{ threads[root.id].loading ? '加载中…' : threads[root.id].error ? '重新加载回复' : '查看更多回复' }}
        </button>
      </div>
    </div>
    <div class="end">
      <p v-if="roots.error" role="alert">{{ roots.error }}</p>
      <p v-if="roots.loading" role="status">正在加载评论…</p>
      <button v-else-if="roots.more" @click="load(roots)">{{ roots.error ? '重新加载评论' : '加载更多评论' }}</button>
      <p v-else-if="!roots.items.length">还没有评论，来分享你的看法吧。</p>
    </div>
  </section>
</template>

<style scoped>
.comments { margin-top: 32px; font-size: 14px; }
h2 { font-size: 20px; }
h2 span, time, .end, .guest, .actions { color: var(--muted); font-size: 13px; font-weight: 400; }
form, .guest { padding: 16px; background: white; border: 1px solid var(--line); border-radius: 12px; margin-bottom: 20px; }
form:focus-within { border-color: var(--accent); }
.mention { color: var(--accent); font-weight: 600; }
.mention:hover { text-decoration: underline; }
.actions, .entry { display: flex; gap: 12px; }
.actions { justify-content: space-between; align-items: center; }
.thread { border-bottom: 1px solid var(--line); padding: 16px 0; }
.avatar { width: 36px; height: 36px; flex: none; border-radius: 50%; display: grid; place-items: center; position: relative; }
.avatar img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; border-radius: inherit; }
.avatar, small { background: #f7e9e3; color: var(--accent); }
small { margin: 0 6px; padding: 2px 5px; border-radius: 4px; }
.name { font-weight: 600; }
.text { min-width: 0; }
.text p { white-space: pre-wrap; margin: 6px 0; font-size: 15px; line-height: 1.8; }
.nested { margin-left: clamp(20px, 6vw, 48px); }
.entry.nested { margin-top: 16px; }
button:not(.primary), .text a:hover, .warning, [role="alert"] { color: var(--accent); }
button:not(.primary) { font-size: 13px; padding: 6px; }
.end { text-align: center; margin-top: 18px; }
</style>
