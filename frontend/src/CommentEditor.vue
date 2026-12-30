<script setup>
import { computed, nextTick, onUnmounted, ref, watch } from 'vue';
import { api, COMMENT_LIMIT } from './api.js';
import { editDraft, insertMention, MENTION_LIMIT } from './mentions.js';
import { validAvatarUrl } from './validation.js';

const props = defineProps({ token: String, posting: Boolean, blocked: Boolean, replying: Boolean });
const emit = defineEmits(['unauthorized']);
const draft = defineModel({ required: true });
const editor = ref(null);
const length = computed(() => Array.from(draft.value.text.trim()).length);
const selected = computed(() => new Set(draft.value.mentions.map(item => item.userId)));
const picker = ref(null);
const matches = ref([]);
const active = ref(0);
const busy = ref(false);
const failure = ref('');
const cursor = ref(null);
const options = ref(null);
let selection, version = 0;

function close() {
  version++;
  picker.value = null;
}
onUnmounted(close);
watch(() => [props.token, props.posting], close);
defineExpose({ focus() { close(); editor.value.focus(); } });

async function load() {
  const request = version;
  busy.value = true;
  failure.value = '';
  try {
    const data = await api.mutualFollows(props.token, cursor.value);
    if (request !== version) return;
    const seen = new Set(matches.value.map(user => user.id));
    for (const user of data.items) {
      if (!seen.has(user.id)) matches.value.push(user);
      seen.add(user.id);
    }
    cursor.value = data.hasMore ? data.nextCursor : null;
  } catch (error) {
    if (request !== version) return;
    if (error.status === 401) emit('unauthorized', error.message);
    else failure.value = error.message;
  } finally {
    if (request === version) busy.value = false;
  }
}

function open(start, end) {
  close();
  const bounds = editor.value.getBoundingClientRect();
  const viewport = window.visualViewport;
  const above = bounds.top - (viewport?.offsetTop ?? 0);
  const below = (viewport?.height ?? window.innerHeight) - above - bounds.height - 50;
  picker.value = { start, end, above: below < 300 && above > below };
  active.value = 0;
  matches.value = [];
  cursor.value = null;
  load();
}

function toggle() {
  const field = editor.value;
  field.focus();
  if (picker.value) return close();
  const { selectionStart: start, selectionEnd: end } = field;
  if (field.value[start - 1] === '@' && start === end) return open(start - 1, start);
  selection = [start, end];
  field.setRangeText('@', start, end, 'end');
  input({ target: field });
}

function beforeInput({ target }) {
  selection = [target.selectionStart, target.selectionEnd];
}

function input({ target, isComposing }) {
  const { value, selectionStart: caret } = target;
  const old = draft.value;
  const [start, end] = selection || [caret, caret + old.text.length - value.length];
  selection = null;
  const removedEnd = caret + old.text.length - value.length;
  draft.value = editDraft(old, value, Math.min(start, caret), Math.max(end, removedEnd));
  if (isComposing) return close();
  checkTrigger(target);
}

function checkTrigger(target) {
  const caret = target.selectionStart;
  if (target.value[caret - 1] !== '@') return close();
  if (picker.value?.end !== caret) open(caret - 1, caret);
}

function limited(user) {
  return selected.value.size >= MENTION_LIMIT && !selected.value.has(user.id);
}

async function choose(user) {
  if (!picker.value || limited(user)) return;
  const { start, end } = picker.value;
  const next = insertMention(draft.value, start, end, user);
  if (!next) return;
  draft.value = next;
  close();
  await nextTick();
  const caret = start + user.nickname.length + 2;
  editor.value.focus();
  editor.value.setSelectionRange(caret, caret);
}

function keydown(event) {
  if (!picker.value || event.isComposing || event.keyCode === 229) return;
  if (event.key === 'Escape' || ['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return close();
  const count = matches.value.length;
  if (!count || event.shiftKey) return;
  if (event.key === 'Enter') {
    event.preventDefault();
    choose(matches.value[active.value]);
  } else if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
    event.preventDefault();
    active.value = (active.value + (event.key === 'ArrowDown' ? 1 : -1) + count) % count;
    options.value.children[active.value].scrollIntoView({ block: 'nearest' });
  }
}
</script>

<template>
  <div class="composer" @focusout="!$event.currentTarget.contains($event.relatedTarget) && close()"
       @keydown.esc="!$event.isComposing && close()">
    <textarea ref="editor" :value="draft.text" rows="3" :disabled="posting" aria-label="评论内容"
              :placeholder="replying ? '写下你的回复…' : '分享你的看法…'"
              aria-autocomplete="list" :aria-controls="picker ? 'mutual-options' : undefined"
              :aria-activedescendant="picker && matches.length ? 'mutual-' + matches[active].id : undefined"
              @beforeinput="beforeInput" @input="input" @compositionend="checkTrigger($event.target)"
              @click="close" @keydown="keydown"></textarea>
    <div v-if="picker" class="picker" :class="{ above: picker.above }" @mousedown.prevent>
      <div class="heading">
        <strong>互关好友</strong>
        <span>已提及 {{ selected.size }} / {{ MENTION_LIMIT }} 人</span>
        <button type="button" aria-label="关闭互关列表" @click="close">×</button>
      </div>
      <div ref="options" id="mutual-options" role="listbox" aria-label="互关好友">
        <button v-for="(user, i) in matches" :id="'mutual-' + user.id" :key="user.id" type="button"
                role="option" :aria-selected="active === i" :disabled="limited(user)" tabindex="-1"
                @mouseenter="active = i" @click="choose(user)">
          <span class="portrait">
            {{ Array.from(user.nickname)[0] }}
            <img v-if="validAvatarUrl(user.avatarUrl)" :src="user.avatarUrl" alt=""
                 referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
          </span>
          <span class="nickname">{{ user.nickname }} <small>ID {{ user.id }}</small></span>
          <small v-if="user.isVerified" class="verified">认证</small>
          <small class="relation">{{ selected.has(user.id) ? '已提及' : '互关' }}</small>
        </button>
      </div>
      <div v-if="failure" role="alert">{{ failure }} <button type="button" @click="editor.focus(); load()">重试</button></div>
      <div v-else-if="busy" role="status">正在加载好友…</div>
      <div v-else-if="!matches.length" role="status">还没有互关好友</div>
      <button v-else-if="cursor" class="more" type="button" @click="editor.focus(); load()">加载更多</button>
    </div>
    <div class="toolbar">
      <button type="button" class="trigger" :disabled="posting" :aria-expanded="!!picker"
              @mousedown.prevent @click="toggle"><b>@</b> 提及好友</button>
      <span :class="{ warning: length > COMMENT_LIMIT }">{{ length }} / {{ COMMENT_LIMIT }}</span>
      <button class="button primary" :disabled="posting || blocked || !length || length > COMMENT_LIMIT">
        {{ posting ? '发表中…' : replying ? '发表回复' : '发表评论' }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.composer { position: relative; }
textarea { display: block; resize: vertical; width: 100%; min-height: 80px; font: inherit; color: inherit; border: none; outline: none; margin: 6px 0; }
.toolbar, .heading, [role="option"] { display: flex; align-items: center; gap: 10px; }
.toolbar, .picker { font-size: 13px; color: var(--muted); }
.toolbar { flex-wrap: wrap; }
.trigger { margin-right: auto; padding: 4px 0; }
.trigger b { font-size: 17px; vertical-align: middle; }
.trigger, .warning, .verified, .more, [role="alert"] button { color: var(--accent); }
.picker { position: absolute; z-index: 3; top: calc(100% + 6px); left: 0; width: min(100%, 330px); background: white; border: 1px solid var(--line); border-radius: 12px; padding: 6px; box-shadow: 0 8px 28px #3123151a; }
.picker.above { top: auto; bottom: calc(100% + 6px); }
.heading { padding: 2px 6px 6px; border-bottom: 1px solid var(--line); }
.heading strong, .nickname { color: #292b26; }
.heading button { margin-left: auto; font-size: 18px; }
[role="listbox"] { max-height: min(34vh, 230px); overflow: auto; overscroll-behavior: contain; }
[role="option"] { width: 100%; border-radius: 7px; padding: 8px; text-align: left; }
[aria-selected="true"] { background: #f8f1ed; }
.nickname { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; font-weight: 600; }
.nickname small { display: block; color: var(--muted); font-weight: 400; }
.relation { margin-left: auto; }
small { flex: none; }
.portrait { flex: none; width: 31px; height: 31px; display: grid; place-items: center; background: #f7e9e3; color: var(--accent); border-radius: 50%; position: relative; }
.portrait img { position: absolute; width: 100%; height: 100%; border-radius: inherit; object-fit: cover; }
[role="status"], [role="alert"], .more { width: 100%; text-align: center; padding: 9px; }
@media(max-width: 420px) { .toolbar { gap: 6px; } .primary { padding: 9px 10px; } }
</style>
