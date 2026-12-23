package com.wjh.knowledge.compilation.article.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.constant.KafkaConstant;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.entity.ArticleBodyImage;
import com.wjh.knowledge.compilation.article.entity.ArticleContent;
import com.wjh.knowledge.compilation.article.entity.ArticleStats;
import com.wjh.knowledge.compilation.article.mapper.ArticleBodyImageMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleContentMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleStatsMapper;
import com.wjh.knowledge.compilation.article.service.ArticleService;
import com.wjh.knowledge.compilation.article.vo.client.ArticleVO;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ArticleServiceImpl implements ArticleService {

    @Autowired
    private ArticleMapper articleMapper;
    @Autowired
    private ArticleBodyImageMapper articleBodyImageMapper;
    @Autowired
    private ArticleStatsMapper articleStatsMapper;
    @Autowired
    private ArticleContentMapper articleContentMapper;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private UserAudienceClient users;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String publishArticle(ArticlePublishDTO articlePublishDTO) {
        String body = articlePublishDTO.getBody();
        if (body == null || body.trim().isEmpty()) {
            throw new IllegalArgumentException("文章正文不能为空");
        }
        body = body.replace("\r\n", "\n").replace('\r', '\n');
        if (!checkImageIsAvailable(body, articlePublishDTO.getBodyImages())) {
            throw new IllegalArgumentException("图片行号必须在 0 到正文总行数之间");
        }
        OffsetDateTime publishedAt = OffsetDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        Article article = Article.builder().authorId(UserContext.getUserContext().getId())
                .title(trim(articlePublishDTO.getTitle()))
                .summary(trim(articlePublishDTO.getSummary()))
                .coverImagePath(articlePublishDTO.getCoverImagePath())
                .publishedAt(publishedAt.toLocalDateTime()).build();
        articleMapper.insert(article);
        Long articleId = article.getId();
        articleContentMapper.insert(ArticleContent.builder().articleId(articleId).body(body).build());
        if (articlePublishDTO.getBodyImages() != null && !articlePublishDTO.getBodyImages().isEmpty()) {
            List<ArticleBodyImage> images = articlePublishDTO.getBodyImages().stream().map(image -> ArticleBodyImage.builder()
                    .articleId(articleId)
                    .afterLine(image.getAfterLine())
                    .sortOrder(image.getSortOrder())
                    .imagePath(image.getImagePath()).build()).collect(Collectors.toList());
            articleBodyImageMapper.batchInsert(images);
        }
        articleStatsMapper.insert(ArticleStats.builder().articleId(articleId).viewCount(0L).commentCount(0L).favoriteCount(0L).likeCount(0L).updatedAt(LocalDateTime.now()).build());
        ArticleToElasticsearchVO message = ArticleToElasticsearchVO.builder()
                .id(String.valueOf(articleId))
                .articlePrefix(articlePrefix(body))
                .publishedAt(publishedAt.toInstant().toString())
                .title(trim(articlePublishDTO.getTitle()))
                .summary(trim(articlePublishDTO.getSummary()))
                .coverImagePath(articlePublishDTO.getCoverImagePath())
                .authorNickname(UserContext.getUserContext().getNickname())
                .authorId(UserContext.getUserContext().getId().toString())
                .commentCount(0L)
                .likeCount(0L)
                .favoriteCount(0L).build();
        // 本地写入完成后调用用户服务。RPC 失败时回滚文章，不发送发布消息。
        users.incrementArticleCount(article.getAuthorId());
        events.publishEvent(message);
        return String.valueOf(articleId);
    }

    @Override
    public List<ArticleVO> getArticleIdsByUserId(String userId, int size, Long beforeId, boolean recent) {
        QueryWrapper<Article> query = new QueryWrapper<Article>()
                .select("id", "published_at").eq("author_id", Long.valueOf(userId));
        if (recent) {
            query.orderByDesc("published_at", "id");
        } else {
            query.lt(beforeId != null, "id", beforeId).orderByDesc("id");
        }
        List<Article> articleList = articleMapper.selectList(query.last("LIMIT " + size));
        return articleList.stream().map(article -> ArticleVO.builder().articleId(String.valueOf(article.getId())).publishTime(article.getPublishedAt()).build()).collect(Collectors.toList());
    }

    // 提交后再发送，避免消费者读取不到新文章。相同作者的消息进入同一分区。
    @TransactionalEventListener
    public void sendPublication(ArticleToElasticsearchVO article) {
        kafkaTemplate.send(KafkaConstant.ARTICLE_PUBLISH_TOPIC_NAME, article.getAuthorId(), JSON.toJSONString(article))
                .addCallback(result -> {}, error -> log.error("文章发布消息发送失败 articleId={}", article.getId(), error));
    }

    static String articlePrefix(String body) {
        int end = 0;
        for (int count = 0; count < 50 && end < body.length(); count++) {
            end += Character.charCount(body.codePointAt(end));
        }
        return body.substring(0, end);
    }

    static boolean checkImageIsAvailable(String body, List<ArticlePublishDTO.BodyImage> images) {
        if (images == null || images.isEmpty()) {
            return true;
        }
        // 0 表示文首。每个 LF 增加一行，包括末尾的空行。
        int lineCount = 1;
        for (int i = 0; i < body.length(); i++) {
            if (body.charAt(i) == '\n') {
                lineCount++;
            }
        }
        for (ArticlePublishDTO.BodyImage image : images) {
            Integer afterLine = image == null ? null : image.getAfterLine();
            if (afterLine == null || afterLine < 0 || afterLine > lineCount) {
                return false;
            }
        }
        return true;
    }

    private String trim (String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return "";
        }
        return keyword.trim();
    }
}
