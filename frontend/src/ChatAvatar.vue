<script setup>
import { validAvatarUrl } from './validation.js';
defineProps({ user: Object });
</script>

<template>
  <span class="chat-avatar" aria-hidden="true">
    {{ Array.from(user.nickname || '知')[0] }}
    <img v-if="validAvatarUrl(user.avatarUrl)" :key="user.avatarUrl" :src="user.avatarUrl" alt=""
         loading="lazy" referrerpolicy="no-referrer" @error="$event.target.hidden = true" />
  </span>
</template>

<style scoped>
.chat-avatar { display: grid; place-items: center; background: #f7e9e3; color: var(--accent); font-weight: 600; width: 42px; aspect-ratio: 1; border-radius: 50%; position: relative; flex: none; }
img { position: absolute; inset: 0; border-radius: inherit; width: 100%; height: 100%; object-fit: cover; }
</style>
