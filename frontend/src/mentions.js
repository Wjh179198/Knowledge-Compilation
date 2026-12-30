export const MENTION_LIMIT = 5;

// textarea.selectionStart、JavaScript slice 和 Java substring 都使用 UTF-16 偏移。
export function validMentions(text, mentions) {
  if (!Array.isArray(mentions)) return false;
  const users = new Set();
  let previousEnd = 0;
  for (const item of mentions) {
    if (!item || typeof item.userId !== 'string' || !/^[1-9]\d{0,18}$/.test(item.userId) ||
        typeof item.nickname !== 'string' || !item.nickname.trim() ||
        !Number.isInteger(item.start) || !Number.isInteger(item.end) ||
        item.start < previousEnd || item.end <= item.start || item.end > text.length ||
        text.slice(item.start, item.end) !== '@' + item.nickname) return false;
    previousEnd = item.end;
    users.add(item.userId);
  }
  return users.size <= MENTION_LIMIT;
}

// 用编辑前的选区区分相同文本的不同位置，避免给重名用户绑定错误的 ID。
export function editDraft(draft, text, start, end) {
  const old = draft.text;
  let left = 0;
  while (left < start && left < old.length && old[left] === text[left]) left++;
  let right = old.length;
  const delta = text.length - old.length;
  while (right > end && right + delta > left && old[right - 1] === text[right + delta - 1]) right--;
  const mentions = [];
  for (const item of draft.mentions) {
    if (item.end <= left) mentions.push(item);
    else if (item.start >= right) {
      mentions.push({ ...item, start: item.start + delta, end: item.end + delta });
    }
    // 编辑覆盖到的提及解除绑定，保留剩余正文。
  }
  return { text, mentions };
}

export function insertMention(draft, start, end, user) {
  const label = '@' + user.nickname;
  const text = draft.text.slice(0, start) + label + ' ' + draft.text.slice(end);
  const next = editDraft(draft, text, start, end);
  next.mentions.push({ userId: user.id, nickname: user.nickname, start, end: start + label.length });
  next.mentions.sort((a, b) => a.start - b.start);
  return validMentions(text, next.mentions) ? next : null;
}

export function commentParts(text, mentions) {
  if (!mentions?.length || !validMentions(text, mentions)) return [{ text }];
  const parts = [];
  let offset = 0;
  for (const { start, end, userId } of mentions) {
    if (offset < start) parts.push({ text: text.slice(offset, start) });
    parts.push({ text: text.slice(start, end), userId });
    offset = end;
  }
  if (offset < text.length) parts.push({ text: text.slice(offset) });
  return parts;
}
