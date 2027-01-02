<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import { api } from './api.js';
import { articleDraft, articleUrl, orderedImages, submitArticle } from './article.js';

const props = defineProps({ token: String, articleId: { type: String, default: null }, initialDraft: Object });
const emit = defineEmits(['unauthorized', 'saved', 'cancel']);
const draft = reactive(props.initialDraft ? {
  ...props.initialDraft, images: props.initialDraft.images.map(image => ({ ...image })),
} : articleDraft());
const editing = props.articleId !== null;
function snapshot() {
  return JSON.stringify([draft.title, draft.summary, draft.body, draft.cover?.url,
    draft.images.map(image => [image.url, image.afterLine])]);
}
const initial = snapshot();
const changed = computed(() => snapshot() !== initial);
function cancel() {
  if (!changed.value || window.confirm('放弃未保存的修改吗？')) emit('cancel');
}
const editor = ref(null);
const preview = ref(false);
const busy = ref(false);
const error = ref('');
const published = ref(null);
const lines = computed(() => draft.body.split('\n'));
const accept = 'image/jpeg,image/png,image/webp';
let active = true;

function removeCover() {
  if (draft.cover?.file) URL.revokeObjectURL(draft.cover.url);
  draft.cover = null;
}
function removeImage(index) {
  const [image] = draft.images.splice(index, 1);
  if (image.file) URL.revokeObjectURL(image.url);
}
function clearImages() {
  removeCover();
  while (draft.images.length) removeImage(draft.images.length - 1);
}
function warnBeforeLeaving(event) {
  if (props.token && !published.value && changed.value) {
    event.preventDefault();
    event.returnValue = true;
  }
}
onMounted(() => window.addEventListener('beforeunload', warnBeforeLeaving));
onUnmounted(() => {
  window.removeEventListener('beforeunload', warnBeforeLeaving);
  active = false;
  clearImages();
});

function choose(event, cover) {
  const files = Array.from(event.target.files);
  event.target.value = '';
  if (files.some(file => !accept.split(',').includes(file.type) || !file.size || file.size > 1024 * 1024)) {
    error.value = '请选择不超过 1 MB 的非空 JPG、PNG 或 WebP 图片。';
    return;
  }
  error.value = '';
  for (const file of files) {
    const image = { file, url: URL.createObjectURL(file) };
    if (cover) {
      removeCover();
      draft.cover = image;
    } else {
      const cursor = editor.value.selectionStart;
      image.afterLine = draft.body.slice(0, cursor).split('\n').length;
      draft.images.push(image);
    }
  }
}

const blocks = computed(() => {
  const result = [];
  let start = 0;
  for (const { image, afterLine } of orderedImages(draft.images, lines.value.length)) {
    if (afterLine > start) result.push({ text: lines.value.slice(start, afterLine).join('\n') });
    result.push(image);
    start = afterLine;
  }
  if (start < lines.value.length) result.push({ text: lines.value.slice(start).join('\n') });
  return result;
});
function togglePreview() {
  error.value = '';
  try {
    if (!preview.value) orderedImages(draft.images, lines.value.length);
    preview.value = !preview.value;
  } catch (e) { error.value = e.message; }
}
async function publish() {
  if (busy.value || !props.token || published.value) return;
  error.value = '';
  busy.value = true;
  const token = props.token;
  try {
    const current = () => active && props.token === token;
    const result = await submitArticle(api, token, draft, current, props.articleId);
    if (!current()) return;
    if (editing) return emit('saved', result);
    published.value = result;
    clearImages();
    if (active) window.scrollTo(0, 0);
  } catch (e) {
    error.value = e.message;
    if (active && e.status === 401 && props.token === token) emit('unauthorized', e.message);
  } finally { busy.value = false; }
}
function restart() {
  Object.assign(draft, { title: '', summary: '', body: '' });
  preview.value = false;
  published.value = null;
}
</script>

<template>
  <section v-if="published" class="empty-state" role="status">
    <h1>文章已发布</h1>
    <p>{{ draft.title }}</p>
    <div class="actions"><a class="button subtle" href="/">返回首页</a>
      <a class="button subtle" :href="articleUrl(published.id)">查看文章</a>
      <button class="button primary" @click="restart">再写一篇</button></div>
  </section>
  <section v-else class="writer" aria-label="文章编辑器">
    <div class="toolbar">
      <h1>{{ preview ? '文章预览' : editing ? '修改文章' : '写文章' }}</h1>
      <div class="actions">
        <button v-if="editing" class="button subtle" :disabled="busy" @click="cancel">取消</button>
        <button class="button subtle" :disabled="busy" @click="togglePreview">{{ preview ? '继续编辑' : '预览' }}</button>
        <button class="button primary" :disabled="busy || (editing && !changed)" @click="publish">
          {{ editing ? (busy ? '保存中…' : '保存修改') : (busy ? '发布中…' : '发表文章') }}
        </button>
      </div>
    </div>
    <p v-if="error" role="alert" class="form-message error">{{ error }}</p>
    <article v-if="preview" class="paper reading">
      <img v-if="draft.cover" :src="draft.cover.url" alt="文章封面" />
      <h2>{{ draft.title || '未命名文章' }}</h2>
      <p v-if="draft.summary" class="abstract">{{ draft.summary }}</p>
      <template v-for="(block, index) in blocks" :key="index">
        <img v-if="block.url" :src="block.url" :alt="block.file?.name || '正文插图'" />
        <div v-else class="text">{{ block.text }}</div>
      </template>
    </article>
    <fieldset v-show="!preview" :disabled="busy" class="layout">
      <div class="paper">
        <input v-model="draft.title" class="headline" maxlength="200" aria-label="文章标题" placeholder="输入文章标题" />
        <div class="tools">
          <button @click="$refs.pictures.click()">＋ 插入图片</button>
          <small>{{ lines.length }} 行 · {{ draft.body.length }} 字符</small>
        </div>
        <input ref="pictures" hidden type="file" multiple :accept="accept" @change="choose($event, false)" />
        <textarea ref="editor" v-model="draft.body" class="body" aria-label="文章正文" placeholder="从这里开始写正文，图片将插在光标所在行之后…" />
        <template v-if="draft.images.length">
          <small>填 0 放在文首，同一行按列表顺序显示。修改正文后请核对行号。</small>
          <div v-for="(image, index) in draft.images" :key="index" class="picture">
            <img :src="image.url" :alt="image.file?.name || '正文插图'" />
            <label>第 <input v-model.number="image.afterLine" type="number" min="0" :max="lines.length" /> 行后</label>
            <button @click="removeImage(index)">移除</button>
          </div>
        </template>
      </div>
      <aside class="paper">
        <h2>文章封面 <small>选填</small></h2>
        <input ref="coverFile" hidden type="file" :accept="accept" @change="choose($event, true)" />
        <button class="cover" @click="$refs.coverFile.click()">
          <img v-if="draft.cover" :src="draft.cover.url" alt="更换封面" />
          <span v-else>＋ 添加封面</span>
        </button>
        <button v-if="draft.cover" @click="removeCover">移除封面</button>
        <small>封面和插图支持 JPG、PNG、WebP，每张不超过 1 MB。</small>
        <h2><label for="summary">文章摘要</label> <small>{{ draft.summary.length }} / 500</small></h2>
        <textarea id="summary" v-model="draft.summary" rows="5" maxlength="500" placeholder="选填，简要介绍文章内容" />
      </aside>
    </fieldset>
  </section>
</template>

<style scoped>
.toolbar,.tools,.actions,.picture,h2 { display:flex; align-items:center; justify-content:space-between; gap:12px }
.toolbar,.actions { margin-bottom:24px }
.toolbar .actions { margin:0 }
.toolbar,.toolbar .actions { flex-wrap:wrap }
.layout { display:grid; grid-template-columns:minmax(0,1fr) 310px; gap:22px; align-items:start; border:0; padding:0; margin:0; min-width:0 }
.paper { background:white; padding:26px; border:1px solid var(--line); border-radius:14px; min-width:0 }
.headline,textarea { display:block; font:inherit; color:inherit; width:100%; border:0; padding:0; resize:vertical }
.headline { font-size:26px; font-weight:600; padding:8px 0 18px }
.tools,.picture { border-top:1px solid var(--line); padding:12px 0; font-size:14px }
.tools button,.picture button,aside button { color:var(--accent); font-size:14px }
.body { min-height:380px; line-height:2; padding:12px 0 }
small { color:#696c64; font-weight:400; font-size:12px }
.picture img { width:58px; height:46px; object-fit:cover; border-radius:6px }
.picture input { width:68px }
aside h2 { margin:0 0 12px; font-size:16px }
aside>small { display:block; margin:12px 0 26px }
.cover { display:grid; place-items:center; width:100%; aspect-ratio:1.9; background:#faf8f4; padding:0; border:1px dashed #d6c8bb; border-radius:9px; overflow:hidden }
.cover img { width:100%; height:100%; min-height:0; object-fit:cover }
#summary,.picture input { padding:9px; border:1px solid var(--line); border-radius:7px; font-size:14px }
.reading { max-width:810px; margin:auto; overflow-wrap:anywhere; line-height:2 }
.reading img { display:block; max-width:100%; margin:18px auto }
.abstract { color:var(--muted); border-left:3px solid var(--line); padding-left:14px }
.text,.abstract { white-space:pre-wrap; min-height:2em }
@media(max-width:820px) {
  .layout { grid-template-columns:minmax(0,1fr) }
  .paper { padding:16px }
  .button { font-size:13px; padding:9px 12px }
  .body { min-height:260px }
}
</style>
