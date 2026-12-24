<script setup>
import { highlightText } from './searchHighlight.js';
import { validAvatarUrl } from './validation.js';
import { profileUrl } from './profileRoute.js';
import { articleUrl } from './article.js';

defineProps({
  articles: { type: Array, required: true },
  keyword: { type: String, default: '' },
});
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium' });
</script>

<template>
  <ul class="search-list">
    <li v-for="article in articles" :key="article.id">
      <article class="search-article">
        <div class="article-info">
          <h2><a class="article-link" :href="articleUrl(article.id)">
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
</template>

<style scoped>
.search-list {
  margin: 0;
  padding: 0;
  list-style: none;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
}

.search-list > li + li {
  border-top: 1px solid var(--line);
}

.search-list mark {
  color: #8d321f;
  background: #f8e4d6;
  border-radius: 3px;
}

.search-article {
  position: relative;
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

.article-link::after { content: ''; position: absolute; inset: 0; }
.article-link:hover { color: var(--accent); }
.article-meta a { position: relative; z-index: 1; color: var(--accent); }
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
