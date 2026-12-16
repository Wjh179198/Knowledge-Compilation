<script setup>
import { computed, onBeforeUnmount, reactive, ref } from 'vue';
import { api } from './api.js';
import { validAvatarUrl, validNewPassword } from './validation.js';

const props = defineProps({
  user: { type: Object, required: true },
  token: { type: String, required: true },
});
const emit = defineEmits(['profile-saved', 'password-changed', 'unauthorized']);
const dialog = ref(null);
const mode = ref('profile');
const busy = ref(false);
const message = ref('');
const avatarInput = ref(null);
const avatarFile = ref(null);
const avatarPreview = ref('');
const profile = reactive({ nickname: '', avatarUrl: '', bio: '' });
const passwords = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' });
const editingProfile = computed(() => mode.value === 'profile');

function clearPasswords() {
  Object.assign(passwords, { oldPassword: '', newPassword: '', confirmPassword: '' });
}

function open(nextMode) {
  mode.value = nextMode;
  message.value = '';
  if (editingProfile.value) {
    Object.assign(profile, {
      nickname: props.user.nickname ?? '',
      avatarUrl: props.user.avatarUrl ?? '',
      bio: props.user.bio ?? '',
    });
  }
  dialog.value.showModal();
}

function resetAvatarSelection() {
  if (avatarPreview.value) URL.revokeObjectURL(avatarPreview.value);
  avatarPreview.value = '';
  avatarFile.value = null;
  if (avatarInput.value) avatarInput.value.value = '';
}

function selectAvatar(event) {
  const file = event.target.files?.[0];
  if (!file) return;
  message.value = '';
  if (!/\.(jpe?g|png|webp)$/i.test(file.name)
      || !['image/jpeg', 'image/png', 'image/webp'].includes(file.type)
      || file.size === 0 || file.size > 1024 * 1024) {
    event.target.value = '';
    message.value = '请选择不超过 1 MB 的 JPG、PNG 或 WebP 图片。';
    return;
  }
  if (avatarPreview.value) URL.revokeObjectURL(avatarPreview.value);
  avatarFile.value = file;
  avatarPreview.value = URL.createObjectURL(file);
}

function removeAvatar() {
  resetAvatarSelection();
  profile.avatarUrl = '';
  message.value = '';
}

function onClose() {
  clearPasswords();
  resetAvatarSelection();
}

onBeforeUnmount(resetAvatarSelection);

async function save() {
  if (busy.value) return;
  message.value = '';
  const profileBody = {
    nickname: profile.nickname.trim(),
    avatarUrl: profile.avatarUrl.trim() || null,
    bio: profile.bio.trim() || null,
  };
  if (editingProfile.value) {
    if (!profileBody.nickname || profileBody.nickname.length > 64) {
      message.value = '请输入 1–64 字的昵称。';
    } else if (!avatarFile.value && profileBody.avatarUrl && !validAvatarUrl(profileBody.avatarUrl)) {
      message.value = '请输入有效的 HTTP 或 HTTPS 头像链接。';
    } else if (profile.bio.length > 500) {
      message.value = '个人简介最多 500 字。';
    }
  } else if (!passwords.oldPassword) {
    message.value = '请输入原密码。';
  } else if (!validNewPassword(passwords.newPassword) || new TextEncoder().encode(passwords.newPassword).length > 72) {
    message.value = '新密码需为 8–64 位，包含字母和数字，且不超过 72 字节。';
  } else if (passwords.newPassword === passwords.oldPassword) {
    message.value = '新密码需与原密码不同。';
  } else if (passwords.newPassword !== passwords.confirmPassword) {
    message.value = '两次输入的新密码不一致。';
  }
  if (message.value) return;

  busy.value = true;
  try {
    if (editingProfile.value) {
      if (avatarFile.value) {
        profileBody.avatarUrl = await api.uploadAvatar(props.token, avatarFile.value);
        profile.avatarUrl = profileBody.avatarUrl;
        resetAvatarSelection();
      }
      const updated = await api.updateProfile(props.token, props.user.id, profileBody);
      dialog.value.close();
      emit('profile-saved', updated);
    } else {
      await api.changePassword(props.token, {
        oldPassword: passwords.oldPassword,
        newPassword: passwords.newPassword,
      });
      dialog.value.close();
      emit('password-changed');
    }
  } catch (error) {
    if (error.status === 401) {
      dialog.value.close();
      emit('unauthorized', error.message);
    } else {
      message.value = error.message;
    }
  } finally {
    busy.value = false;
    clearPasswords();
  }
}

function onCancel(event) {
  if (busy.value) event.preventDefault();
}

defineExpose({ open });
</script>

<template>
  <dialog ref="dialog" class="auth-dialog settings-dialog" aria-labelledby="settings-title"
          @cancel="onCancel" @close="onClose">
    <div class="auth-main">
      <button type="button" class="close-button" aria-label="关闭" :disabled="busy" @click="dialog.close()">×</button>
      <h2 id="settings-title">{{ editingProfile ? '编辑个人资料' : '修改密码' }}</h2>
      <form novalidate @submit.prevent="save">
        <template v-if="editingProfile">
          <div class="field">
            <label for="profile-nickname">昵称</label>
            <input id="profile-nickname" v-model="profile.nickname" autocomplete="nickname"
                   maxlength="64" required :disabled="busy" />
          </div>
          <div class="field">
            <label for="profile-avatar">头像</label>
            <div class="avatar-picker">
              <img v-if="avatarPreview || profile.avatarUrl" class="user-avatar"
                   :src="avatarPreview || profile.avatarUrl" alt="头像预览" width="56" height="56"
                   referrerpolicy="no-referrer" />
              <input id="profile-avatar" ref="avatarInput" type="file" accept="image/jpeg,image/png,image/webp"
                     :disabled="busy" aria-describedby="avatar-help" @change="selectAvatar" />
              <button v-if="avatarPreview || profile.avatarUrl" type="button" class="button subtle"
                      :disabled="busy" @click="removeAvatar">移除</button>
            </div>
            <small id="avatar-help" class="field-help">JPG、PNG 或 WebP，最大 1 MB。保存资料时上传。</small>
          </div>
          <div class="field">
            <label for="profile-bio">个人简介</label>
            <textarea id="profile-bio" v-model="profile.bio" rows="4" maxlength="500" :disabled="busy"></textarea>
          </div>
        </template>
        <template v-else>
          <div class="field">
            <label for="old-password">原密码</label>
            <input id="old-password" v-model="passwords.oldPassword" type="password"
                   autocomplete="current-password" required :disabled="busy" />
          </div>
          <div class="field">
            <label for="new-password">新密码</label>
            <input id="new-password" v-model="passwords.newPassword" type="password"
                   autocomplete="new-password" maxlength="64" required :disabled="busy" />
            <small class="field-help">8–64 位，包含字母和数字。修改成功后需重新登录。</small>
          </div>
          <div class="field">
            <label for="confirm-new-password">确认新密码</label>
            <input id="confirm-new-password" v-model="passwords.confirmPassword" type="password"
                   autocomplete="new-password" maxlength="64" required :disabled="busy" />
          </div>
        </template>
        <p v-if="message" class="form-message error" role="alert">{{ message }}</p>
        <button class="button primary submit-button" type="submit" :disabled="busy">
          {{ busy ? '正在保存…' : editingProfile ? '保存个人资料' : '更新密码' }}
        </button>
      </form>
    </div>
  </dialog>
</template>
