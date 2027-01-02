package com.wjh.knowledge.compilation.article.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.article.constant.KafkaConstant;
import com.wjh.knowledge.compilation.article.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.ArticleCommentDTO;
import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.dto.UserContextDTO;
import com.wjh.knowledge.compilation.article.entity.*;
import com.wjh.knowledge.compilation.article.enums.ActivityTargetType;
import com.wjh.knowledge.compilation.article.enums.ActivityTypeEnum;
import com.wjh.knowledge.compilation.article.enums.NotificationTypeEnum;
import com.wjh.knowledge.compilation.article.mapper.*;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.service.ArticleService;
import com.wjh.knowledge.compilation.article.vo.*;
import com.wjh.knowledge.compilation.article.vo.client.ActivityEvent;
import com.wjh.knowledge.compilation.article.vo.client.ArticleVO;
import com.wjh.knowledge.compilation.article.vo.client.UserAccountVO;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleDeleteVO;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import com.wjh.knowledge.compilation.article.vo.kafka.NotificationMessage;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.elasticsearch.action.get.MultiGetItemResponse;
import org.elasticsearch.action.get.MultiGetRequest;
import org.elasticsearch.action.get.MultiGetResponse;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.lucene.search.function.CombineFunction;
import org.elasticsearch.common.lucene.search.function.FieldValueFactorFunction;
import org.elasticsearch.common.lucene.search.function.FunctionScoreQuery;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.index.query.QueryBuilder;
import org.elasticsearch.index.query.functionscore.FunctionScoreQueryBuilder;
import org.elasticsearch.index.query.functionscore.ScoreFunctionBuilders;
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.SearchHits;
import org.elasticsearch.search.builder.SearchSourceBuilder;
import org.elasticsearch.search.sort.SortOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ArticleServiceImpl implements ArticleService {

    private static final int MAX_PAGE_SIZE = 50;

    private static final int MAX_SEARCH_RESULT = 10000;

    private static final float LIKE_SCORE_WEIGHT = 0.04f;

    private static final float FAVORITE_SCORE_WEIGHT = 0.08f;

    private static final float COMMENT_SCORE_WEIGHT = 0.06f;

    private static final float MAX_ENGAGEMENT_BOOST = 1.0f;

    private static final DefaultRedisScript<Long> USER_ARTICLE_HISTORY;

    static {
        USER_ARTICLE_HISTORY = new DefaultRedisScript<>();
        USER_ARTICLE_HISTORY.setLocation(new ClassPathResource("user_history.lua"));
        USER_ARTICLE_HISTORY.setResultType(Long.class);
    }

    @Autowired
    private ArticleMapper articleMapper;
    @Autowired
    private ArticleCleanupMapper articleCleanupMapper;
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
    @Autowired
    private RestHighLevelClient restHighLevelClient;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private ThreadPoolExecutor threadPoolExecutor;
    @Autowired
    private ArticleCommentMapper articleCommentMapper;
    @Autowired
    private ArticleLikeMapper articleLikeMapper;
    @Autowired
    private ArticleFavoriteMapper articleFavoriteMapper;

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
        users.insertActivity(ActivityEvent.builder()
                .actorUserId(UserContext.getUserContext().getId())
                .actionType(ActivityTypeEnum.ARTICLE_PUBLISH.code)
                .targetType(ActivityTargetType.ARTICLE.code)
                .targetId(articleId)
                .targetTitleSnapshot(trim(articlePublishDTO.getTitle()))
                .visibility(1)
                .createdAt(LocalDateTime.now())
                .articleId(articleId).build());
        events.publishEvent(message);
        return String.valueOf(articleId);
    }

    @Override
    public ArticleDetailVO getArticleDetail(long id) {
        ArticleDetailVO articleDetailVO = new ArticleDetailVO();
        CompletableFuture<Void> articleFuture = CompletableFuture.runAsync(() -> {
            Article article = articleMapper.selectOne(new QueryWrapper<Article>().eq("id", id));
            if (article != null) {
                articleDetailVO.setId(String.valueOf(article.getId()));
                articleDetailVO.setAuthorId(String.valueOf(article.getAuthorId()));
                articleDetailVO.setTitle(article.getTitle());
                articleDetailVO.setSummary(article.getSummary());
                articleDetailVO.setPublishedAt(article.getPublishedAt().toString());
                articleDetailVO.setCoverImagePath(article.getCoverImagePath());
                Result<UserAccountVO> result = users.getUserInfo(article.getAuthorId());
                if (result.getCode().equals(200) && result.getData() != null) {
                    articleDetailVO.setAuthorNickname(result.getData().getNickname());
                    articleDetailVO.setAuthorAvatarUrl(result.getData().getAvatarUrl());
                }
            }
        }, threadPoolExecutor);
        CompletableFuture<Void> articleStatsFuture = CompletableFuture.runAsync(() -> {
            ArticleStats articleStats = articleStatsMapper.selectOne(new QueryWrapper<ArticleStats>().eq("article_id", id));
            if (articleStats != null) {
                articleDetailVO.setViewCount(articleStats.getViewCount());
                articleDetailVO.setLikeCount(articleStats.getLikeCount());
                articleDetailVO.setFavoriteCount(articleStats.getFavoriteCount());
                articleDetailVO.setCommentCount(articleStats.getCommentCount());
            }
        }, threadPoolExecutor);
        CompletableFuture<Void> articleBodyFuture = CompletableFuture.runAsync(() -> {
            List<ArticleBodyImage> articleBodyImages = articleBodyImageMapper.selectList(new QueryWrapper<ArticleBodyImage>().eq("article_id", id));
            if (articleBodyImages != null && !articleBodyImages.isEmpty()) {
                articleDetailVO.setBodyImages(new ArrayList<>());
                articleBodyImages.sort((bodyImage1, bodyImage2) -> {
                    if (!Objects.equals(bodyImage1.getAfterLine(), bodyImage2.getAfterLine())) {
                        return bodyImage1.getAfterLine() - bodyImage2.getAfterLine();
                    }
                    return bodyImage1.getSortOrder() - bodyImage2.getSortOrder();
                });
                for (ArticleBodyImage articleBodyImage : articleBodyImages) {
                    articleDetailVO.getBodyImages().add(ArticleDetailVO.BodyImage.builder()
                            .imagePath(articleBodyImage.getImagePath())
                            .afterLine(articleBodyImage.getAfterLine())
                            .sortOrder(articleBodyImage.getSortOrder()).build());
                }
            } else {
                articleDetailVO.setBodyImages(Collections.emptyList());
            }
            ArticleContent articleContent = articleContentMapper.selectOne(new QueryWrapper<ArticleContent>().eq("article_id", id));
            articleDetailVO.setBody(articleContent.getBody());
        }, threadPoolExecutor);
        CompletableFuture.allOf(articleFuture, articleStatsFuture, articleBodyFuture).join();
        if (articleDetailVO.getId() == null) {
            throw new RuntimeException("文章不存在");
        }
        UserContextDTO userContext = UserContext.getUserContext();
        if (userContext == null) {
            return articleDetailVO;
        }
        Long currentUserId = userContext.getId();
        long currentTimeMillis = System.currentTimeMillis();
        Long result = stringRedisTemplate.execute(
                USER_ARTICLE_HISTORY,
                Collections.singletonList(RedisKeyConstant.USER_ARTICLE_HISTORY + currentUserId.toString()),
                String.valueOf(currentTimeMillis),
                String.valueOf(id)
        );
        if (!result.equals(1L)) {
            log.error("Failed to update user article history: {}", result);
        }
        return articleDetailVO;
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

    @Override
    public ArticleSearchVO searchArticles(String keyword, Integer page, Integer size) {
        keyword = trim(keyword);
        if (keyword.isEmpty() || keyword.length() > 64) {
            throw new IllegalArgumentException("搜索关键字为空或者长度超过64");
        }
        return queryArticles(QueryBuilders.matchQuery("title", keyword), page, size);
    }

    @Override
    public ArticleSearchVO listArticles(Integer page, Integer size) {
        return queryArticles(QueryBuilders.matchAllQuery(), page, size);
    }

    @Override
    public ArticleFeedVO getArticleFeed(Integer size, String cursor) throws IOException {
        if (size == null || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("页大小无效");
        }
        FeedCursor before = FeedCursor.parse(cursor);
        long viewer = UserContext.getUserContext().getId();
        CompletableFuture<NavigableSet<FeedCursor>> inboxFuture = CompletableFuture.supplyAsync(
                () -> readInbox(viewer, before), threadPoolExecutor);
        CompletableFuture<NavigableSet<FeedCursor>> verifiedFuture = CompletableFuture.supplyAsync(
                () -> verifiedArticles(viewer, before, size + 1), threadPoolExecutor);

        CompletableFuture.allOf(inboxFuture, verifiedFuture).join();
        NavigableSet<FeedCursor> candidates = inboxFuture.join();
        candidates.addAll(verifiedFuture.join());

        // 按候选文章分页，ES 缺失文档时不补查，也不影响下一页起点。
        Set<String> ids = new LinkedHashSet<>();
        FeedCursor last = null;
        ArticleFeedVO result = new ArticleFeedVO();
        result.setHasMore(false);
        for (FeedCursor key : candidates) {
            String id = Long.toString(key.getId());
            if (ids.contains(id)) continue;
            if (ids.size() == size) {
                result.setHasMore(true);
                result.setNextCursor(last.encode());
                break;
            }
            ids.add(id);
            last = key;
        }
        result.setItems(ids.isEmpty() ? Collections.emptyList() : loadFeedDocuments(new ArrayList<>(ids)));
        return result;
    }

    @Override
    public ArticleFeedVO getArticleFeedByAuthor(Long authorId, Integer size, String cursor) throws IOException {
        if (size == null || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("页大小无效");
        }
        FeedCursor before = FeedCursor.parse(cursor);
        Result<UserAccountVO> accountVOResult = users.getUserInfo(authorId);
        if (!accountVOResult.getCode().equals(200) || accountVOResult.getData() == null) {
            log.warn("用户不存在: {}", authorId);
            throw new RuntimeException("用户不存在");
        }
        SearchSourceBuilder sourceBuilder = authorArticleSource(authorId, size, before);
        SearchResponse response = restHighLevelClient.search(new SearchRequest(new String[]{ElasticsearchConstant.ARTICLE_INDEX_NAME}, sourceBuilder), RequestOptions.DEFAULT);
        List<ArticleToElasticsearchVO> items = extract(response);
        ArticleFeedVO result = new ArticleFeedVO();
        result.setHasMore(items.size() > size);
        if (result.getHasMore()) {
            Object[] sort = response.getHits().getHits()[size - 1].getSortValues();
            result.setNextCursor(sort[0] + ":" + sort[1]);
            items = items.subList(0, size);
        }
        result.setItems(items);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PostCommentVO postComment(Long articleId, ArticleCommentDTO articleCommentDTO) {
        Article article = lockArticleForInteraction(articleId);
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        String content = articleCommentDTO.getContent();
        if (content == null || content.isEmpty()) {
            log.warn("评论内容为空: {}", articleId);
            throw new RuntimeException("评论内容为空");
        }
        if (!checkComment(articleCommentDTO)) {
            throw new RuntimeException("评论格式错误");
        }
        String parentCommentId = articleCommentDTO.getParentCommentId();
        ArticleComment parentComment = null;
        if (parentCommentId != null) {
            parentComment = articleCommentMapper.selectOne(new QueryWrapper<ArticleComment>()
                    .eq("id", parentCommentId).eq("article_id", articleId));
            if (parentComment == null) {
                log.warn("父评论不存在: {}", parentCommentId);
                throw new RuntimeException("父评论不存在");
            }
        }
        ArticleComment articleComment = new ArticleComment();
        articleComment.setArticleId(articleId);
        articleComment.setAuthorId(UserContext.getUserContext().getId());
        articleComment.setParentCommentId(parentComment != null ? parentComment.getId() : null);
        articleComment.setRootCommentId(parentComment != null ? (parentComment.getRootCommentId() != null ? parentComment.getRootCommentId() : parentComment.getId()) : null);
        articleComment.setContent(articleCommentDTO.getContent());
        articleComment.setAuthorNickname(UserContext.getUserContext().getNickname());
        articleComment.setAuthorAvatarUrl(UserContext.getUserContext().getAvatarUrl());
        articleComment.setLikeCount(0L);
        articleComment.setReplyToUserId(parentComment != null ? parentComment.getAuthorId() : null);
        articleComment.setReplyCount(0L);
        articleComment.setReplyToUserNickname(parentComment != null ? parentComment.getAuthorNickname() : null);
        articleComment.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        articleCommentMapper.insert(articleComment);
        if (articleStatsMapper.incrementCommentCount(articleId) != 1) {
            throw new IllegalStateException("文章统计不存在 articleId=" + articleId);
        }
        Long commentCount = articleStatsMapper.selectCommentCount(articleId);
        if (articleComment.getRootCommentId() != null &&
                articleCommentMapper.incrementReplyCount(articleId, articleComment.getRootCommentId()) != 1) {
            throw new IllegalStateException("根评论不存在 rootId=" + articleComment.getRootCommentId());
        }
        // 写入动态
        ActivityEvent activityEvent = ActivityEvent.builder().articleId(articleId)
                .actorUserId(UserContext.getUserContext().getId())
                .actionType(parentComment != null ? ActivityTypeEnum.REPLY.code : ActivityTypeEnum.ARTICLE_COMMENT.code)
                .targetId(parentComment != null ? parentComment.getId() : articleId)
                .targetType(parentComment != null ? ActivityTargetType.COMMENT.code : ActivityTargetType.ARTICLE.code)
                .visibility(1)
                .contentExcerptSnapshot(StringUtils.left(articleComment.getContent(), 100))
                .targetTitleSnapshot(article.getTitle())
                .createdAt(articleComment.getCreatedAt()).build();
        Result<Long> insertActivity = users.insertActivity(activityEvent);
        if (!insertActivity.getCode().equals(200)) {
            log.warn("插入动态失败: {}", activityEvent);
            throw new RuntimeException("插入动态失败");
        }
        events.publishEvent(articleComment);
        // 发送通知
        Long receiverUserId = parentComment != null ? parentComment.getAuthorId() : article.getAuthorId();
        List<String> mentions = articleCommentDTO.getMentions() != null && !articleCommentDTO.getMentions().isEmpty()
                ? articleCommentDTO.getMentions().stream().map(ArticleCommentDTO.Mentions::getUserId).collect(Collectors.toList()) : Collections.emptyList();
        boolean selfTarget = receiverUserId.equals(articleComment.getAuthorId());
        if (!selfTarget || !mentions.isEmpty()) {
            // 自评或自回复只通知被提及的好友，首位好友的 ID 同时用作 Kafka 消息键。
            int type = parentComment != null ? NotificationTypeEnum.COMMENT_REPLY.code : NotificationTypeEnum.ARTICLE_COMMENT.code;
            if (selfTarget) {
                receiverUserId = Long.valueOf(mentions.get(0));
                type = NotificationTypeEnum.MENTION_COMMENT.code;
                mentions = mentions.subList(1, mentions.size());
            }
            events.publishEvent(NotificationMessage.builder().eventId(insertActivity.getData())
                    .notificationType(type)
                    .receiverUserId(receiverUserId)
                    .mentions(mentions)
                    .createdAt(articleComment.getCreatedAt()).build());
        }
        ArticleCommentVO articleCommentVO = ArticleCommentVO.builder().id(articleComment.getId().toString())
                .authorId(articleComment.getAuthorId().toString())
                .articleId(articleId.toString())
                .authorNickname(UserContext.getUserContext().getNickname())
                .authorAvatarUrl(UserContext.getUserContext().getAvatarUrl())
                .content(content)
                .createdAt(articleComment.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toString())
                .parentCommentId(parentCommentId)
                .rootCommentId(articleComment.getRootCommentId() != null ? articleComment.getRootCommentId().toString() : null)
                .replyToUserId(articleComment.getReplyToUserId() != null ? articleComment.getReplyToUserId().toString() : null)
                .replyToNickname(articleComment.getReplyToUserNickname())
                .replyCount(0).build();
        return PostCommentVO.builder().commentCount(commentCount).comment(articleCommentVO).build();
    }

    @Override
    public CommentFeedVO getArticleComments(Long articleId, Integer size, String cursor, Long rootCommentId) {
        if (size == null || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("页大小无效");
        }
        boolean isExisted = articleMapper.selectCount(new QueryWrapper<Article>().eq("id", articleId)) > 0;
        if (!isExisted) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        QueryWrapper<ArticleComment> query = new QueryWrapper<ArticleComment>().eq("article_id", articleId);
        if (rootCommentId == null) {
            query.isNull("root_comment_id");
        } else {
            query.eq("root_comment_id", rootCommentId);
        }
        FeedCursor before = FeedCursor.parse(cursor);
        if (before != null) {
            LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(before.getTime()), ZoneId.systemDefault());
            query.and(q -> q.lt("created_at", time)
                    .or(same -> same.eq("created_at", time).lt("id", before.getId())));
        }
        List<ArticleComment> comments = articleCommentMapper.selectList(
                query.orderByDesc("created_at", "id").last("LIMIT " + (size + 1)));
        boolean hasMore = comments.size() > size;
        String nextCursor = null;
        if (hasMore) {
            comments = comments.subList(0, size);
            ArticleComment last = comments.get(size - 1);
            long millis = last.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            nextCursor = new FeedCursor(millis, last.getId()).encode();
        }
        return CommentFeedVO.builder()
                .items(comments.stream().map(comment -> ArticleCommentVO.builder()
                        .id(comment.getId().toString())
                        .authorId(comment.getAuthorId().toString())
                        .articleId(articleId.toString())
                        .authorNickname(comment.getAuthorNickname())
                        .authorAvatarUrl(comment.getAuthorAvatarUrl())
                        .content(comment.getContent())
                        .createdAt(comment.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toString())
                        .parentCommentId(comment.getParentCommentId() != null ? comment.getParentCommentId().toString() : null)
                        .rootCommentId(comment.getRootCommentId() != null ? comment.getRootCommentId().toString() : null)
                        .replyToUserId(comment.getReplyToUserId() != null ? comment.getReplyToUserId().toString() : null)
                        .replyToNickname(comment.getReplyToUserNickname())
                        .replyCount(comment.getReplyCount().intValue()).build()).collect(Collectors.toList()))
                .hasMore(hasMore)
                .nextCursor(nextCursor)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleLikeVO likeArticle(Long articleId) {
        Article article = lockArticleForInteraction(articleId);
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        ArticleLike articleLike = ArticleLike.builder().articleId(articleId).userId(UserContext.getUserContext().getId()).createdAt(LocalDateTime.now()).build();
        try {
            articleLikeMapper.insert(articleLike);
        } catch (DuplicateKeyException e) {
            throw new RuntimeException("请勿重复点赞");
        }
        articleStatsMapper.incrementLikeCount(articleId);

        ActivityEvent activityEvent = ActivityEvent.builder().actorUserId(UserContext.getUserContext().getId()).actionType(ActivityTypeEnum.ARTICLE_LIKE.code)
                .targetId(articleId).targetType(ActivityTargetType.ARTICLE.code).articleId(articleId).visibility(1)
                .targetTitleSnapshot(article.getTitle()).createdAt(articleLike.getCreatedAt()).build();
        Result<Long> insertedActivity = users.insertActivity(activityEvent);
        if (!insertedActivity.getCode().equals(200)) {
            log.warn("动态插入失败: {}", activityEvent);
            throw new RuntimeException("插入动态失败");
        }
        if (!article.getAuthorId().equals(UserContext.getUserContext().getId())) {
            events.publishEvent(NotificationMessage.builder().eventId(insertedActivity.getData())
                    .notificationType(NotificationTypeEnum.ARTICLE_LIKE.code)
                    .receiverUserId(article.getAuthorId())
                    .createdAt(articleLike.getCreatedAt()).build());
        }
        events.publishEvent(articleLike);
        Long likeCount = articleStatsMapper.selectLikeCount(articleId);
        return ArticleLikeVO.builder().articleId(articleId.toString()).liked(true).likeCount(likeCount.intValue()).build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleLikeVO unlikeArticle(Long articleId) {
        Article article = articleMapper.selectOne(new QueryWrapper<Article>().eq("id", articleId));
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        Long userId = UserContext.getUserContext().getId();
        int delete = articleLikeMapper.delete(new QueryWrapper<ArticleLike>().eq("article_id", articleId).eq("user_id", userId));
        if (delete == 0) {
            log.warn("取消点赞失败: {}", articleId);
            throw new RuntimeException("取消点赞失败, 请检查文章是否已点赞");
        }
        articleStatsMapper.decrementLikeCount(articleId);
        Long likeCount = articleStatsMapper.selectLikeCount(articleId);
        users.deleteArticleActivity(userId, articleId, ActivityTypeEnum.ARTICLE_LIKE.code);
        events.publishEvent(ArticleLike.builder().articleId(articleId).userId(userId).build());
        return ArticleLikeVO.builder().articleId(articleId.toString()).liked(false).likeCount(likeCount.intValue()).build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public ArticleFavoriteVO favoriteArticle(Long articleId) {
        Article article = lockArticleForInteraction(articleId);
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        Long userId = UserContext.getUserContext().getId();
        ArticleFavorite articleFavorite = ArticleFavorite.builder().articleId(articleId).userId(userId).createdAt(LocalDateTime.now()).build();
        try {
            articleFavoriteMapper.insert(articleFavorite);
        } catch (DuplicateKeyException e) {
            // 同一用户重复收藏，只返回当前收藏数。
            return getArticleFavoriteVO(articleId, true);
        }
        if (articleStatsMapper.incrementFavoriteCount(articleId) != 1) {
            throw new RuntimeException("更新文章收藏数失败");
        }

        ActivityEvent activityEvent = ActivityEvent.builder().actorUserId(userId).actionType(ActivityTypeEnum.ARTICLE_COLLECT.code)
                .targetId(articleId).targetType(ActivityTargetType.ARTICLE.code).articleId(articleId).visibility(0)
                .targetTitleSnapshot(article.getTitle()).createdAt(articleFavorite.getCreatedAt()).build();
        Result<Long> insertedActivity = users.insertActivity(activityEvent);
        if (insertedActivity == null || !Integer.valueOf(200).equals(insertedActivity.getCode()) || insertedActivity.getData() == null) {
            log.warn("动态插入失败: {}", activityEvent);
            throw new RuntimeException("插入动态失败");
        }
        if (!article.getAuthorId().equals(userId)) {
            events.publishEvent(NotificationMessage.builder().eventId(insertedActivity.getData())
                    .notificationType(NotificationTypeEnum.ARTICLE_FAVORITE.code)
                    .receiverUserId(article.getAuthorId())
                    .createdAt(articleFavorite.getCreatedAt()).build());
        }
        events.publishEvent(articleFavorite);
        return getArticleFavoriteVO(articleId, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public ArticleFavoriteVO unfavoriteArticle(Long articleId) {
        Article article = articleMapper.selectOne(new QueryWrapper<Article>().eq("id", articleId));
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        Long userId = UserContext.getUserContext().getId();
        int delete = articleFavoriteMapper.delete(new QueryWrapper<ArticleFavorite>().eq("article_id", articleId).eq("user_id", userId));
        if (delete > 0) {
            if (articleStatsMapper.decrementFavoriteCount(articleId) != 1) {
                throw new RuntimeException("更新文章收藏数失败");
            }
            users.deleteArticleActivity(userId, articleId, ActivityTypeEnum.ARTICLE_COLLECT.code);
            events.publishEvent(ArticleFavorite.builder().articleId(articleId).userId(userId).build());
        }
        return getArticleFavoriteVO(articleId, false);
    }

    private ArticleFavoriteVO getArticleFavoriteVO(Long articleId, boolean favorited) {
        Long favoriteCount = articleStatsMapper.selectFavoriteCount(articleId);
        if (favoriteCount == null) {
            throw new RuntimeException("文章收藏数不存在");
        }
        return ArticleFavoriteVO.builder().articleId(articleId.toString()).favorited(favorited).favoriteCount(Math.toIntExact(favoriteCount)).build();
    }

    @Override
    public ArticleReactionVO getArticleReactions(Long articleId) {
        Article article = articleMapper.selectOne(new QueryWrapper<Article>().eq("id", articleId));
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        boolean liked = articleLikeMapper.selectCount(new QueryWrapper<ArticleLike>().eq("article_id", articleId).eq("user_id", UserContext.getUserContext().getId())) > 0;
        boolean favorited = articleFavoriteMapper.selectCount(new QueryWrapper<ArticleFavorite>().eq("article_id", articleId).eq("user_id", UserContext.getUserContext().getId())) > 0;
        ArticleStats articleStats = articleStatsMapper.selectOne(new QueryWrapper<ArticleStats>().eq("article_id", articleId));
        return ArticleReactionVO.builder()
                .articleId(articleId.toString())
                .liked(liked)
                .likeCount(articleStats.getLikeCount())
                .favorited(favorited)
                .favoriteCount(articleStats.getFavoriteCount())
                .build();
    }

    @Override
    public ArticleFeedVO getArticleCollections(Long userId, Integer size, String cursor) throws IOException {
        Long currentUserId = UserContext.getUserContext().getId();
        if (!userId.equals(currentUserId)) {
            throw new IllegalArgumentException("无权限访问");
        }
        if (size == null || size <= 0 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("分页大小无效");
        }
        LambdaQueryWrapper<ArticleFavorite> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        lambdaQueryWrapper.eq(ArticleFavorite::getUserId, userId);
        if (StringUtils.isNotBlank(cursor)) {
            lambdaQueryWrapper.lt(ArticleFavorite::getId, Long.valueOf(cursor));
        }
        lambdaQueryWrapper.isNotNull(ArticleFavorite::getArticleId);
        lambdaQueryWrapper.orderByDesc(ArticleFavorite::getId);
        lambdaQueryWrapper.last("limit " + (size + 1));
        List<ArticleFavorite> articleFavorites = articleFavoriteMapper.selectList(lambdaQueryWrapper);
        ArticleFeedVO articleFeedVO = new ArticleFeedVO();
        if (articleFavorites.isEmpty()) {
            articleFeedVO.setItems(Collections.emptyList());
            articleFeedVO.setHasMore(false);
            return articleFeedVO;
        }
        boolean hasMore = articleFavorites.size() > size;
        if (hasMore) {
            articleFavorites.remove(articleFavorites.size() - 1);
        }
        List<String> articleIdList = articleFavorites.stream().filter(articleFavorite -> articleFavorite.getArticleId() != null)
                .map(articleFavorite -> articleFavorite.getArticleId().toString()).collect(Collectors.toList());
        if (articleIdList.isEmpty()) {
            return articleFeedVO;
        }
        List<ArticleToElasticsearchVO> articleToElasticsearchVOList = loadFeedDocuments(articleIdList);
        String nextCursor = hasMore ? String.valueOf(articleFavorites.get(articleFavorites.size() - 1)) : null;
        articleFeedVO.setItems(articleToElasticsearchVOList);
        articleFeedVO.setHasMore(hasMore);
        articleFeedVO.setNextCursor(nextCursor);
        return articleFeedVO;
    }

    @Override
    public ArticleFeedVO getArticleLikedArticles(Long userId, Integer size, String cursor) throws IOException {
        if (size == null || size <= 0 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("分页大小无效");
        }
        LambdaQueryWrapper<ArticleLike> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        lambdaQueryWrapper.eq(ArticleLike::getUserId, userId);
        if (StringUtils.isNotBlank(cursor)) {
            lambdaQueryWrapper.lt(ArticleLike::getId, Long.valueOf(cursor));
        }
        lambdaQueryWrapper.isNotNull(ArticleLike::getArticleId);
        lambdaQueryWrapper.orderByDesc(ArticleLike::getId);
        lambdaQueryWrapper.last("limit " + (size + 1));
        List<ArticleLike> articleLikeList = articleLikeMapper.selectList(lambdaQueryWrapper);
        ArticleFeedVO articleFeedVO = new ArticleFeedVO();
        if (articleLikeList.isEmpty()) {
            articleFeedVO.setItems(Collections.emptyList());
            articleFeedVO.setHasMore(false);
            return articleFeedVO;
        }
        boolean hasMore = articleLikeList.size() > size;
        if (hasMore) {
            articleLikeList.remove(articleLikeList.size() - 1);
        }
        List<String> articleIdList = articleLikeList.stream().filter(articleLike -> articleLike.getArticleId() != null)
                .map(articleLike -> articleLike.getArticleId().toString()).collect(Collectors.toList());
        if (articleIdList.isEmpty()) {
            return articleFeedVO;
        }
        List<ArticleToElasticsearchVO> articleToElasticsearchVOList = loadFeedDocuments(articleIdList);
        String nextCursor = hasMore ? String.valueOf(articleLikeList.get(articleLikeList.size() - 1)) : null;
        articleFeedVO.setItems(articleToElasticsearchVOList);
        articleFeedVO.setHasMore(hasMore);
        articleFeedVO.setNextCursor(nextCursor);
        return articleFeedVO;
    }

    // 共享锁允许并发互动，物理删除会等待已开始的写入提交，避免清理完成后再插入。
    private Article lockArticleForInteraction(Long articleId) {
        return articleMapper.selectOne(new QueryWrapper<Article>().eq("id", articleId).last("FOR SHARE"));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteArticle(Long articleId) {
        Article article = articleMapper.selectById(articleId);
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new RuntimeException("文章不存在");
        }
        Long currentUserId = UserContext.getUserContext().getId();
        if (!currentUserId.equals(article.getAuthorId())) {
            log.warn("无权限删除文章: {}", articleId);
            throw new RuntimeException("无权限删除文章");
        }
        if (articleMapper.deleteById(articleId) != 1) {
            throw new RuntimeException("文章已删除");
        }
        articleCleanupMapper.enqueue(articleId);
        articleContentMapper.delete(new QueryWrapper<ArticleContent>().eq("article_id", articleId));
        articleBodyImageMapper.delete(new QueryWrapper<ArticleBodyImage>().eq("article_id", articleId));
        users.decrementArticleCount(currentUserId);
        kafkaTemplate.send(KafkaConstant.ARTICLE_DELETE_TOPIC_NAME, JSON.toJSONString(ArticleDeleteVO.builder()
                .articleId(articleId.toString()).authorId(currentUserId.toString())
                .isVerified(UserContext.getUserContext().getIsVerified()).build()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CommentDeleteVO deleteComment(Long articleId, Long commentId) {
        Article article = articleMapper.selectById(articleId);
        if (article == null) {
            log.warn("文章不存在: {}", articleId);
            throw new IllegalArgumentException("文章不存在");
        }
        Long currentUserId = UserContext.getUserContext().getId();
        Long articleAuthorId = article.getAuthorId();
        ArticleComment articleComment = articleCommentMapper.selectById(commentId);
        if (articleComment == null) {
            log.warn("评论不存在: {}", commentId);
            throw new IllegalArgumentException("评论不存在");
        }
        Long commentAuthorId = articleComment.getAuthorId();
        if (!currentUserId.equals(articleAuthorId) && !currentUserId.equals(commentAuthorId)) {
            log.warn("无权限删除评论: {}", commentId);
            throw new IllegalArgumentException("无权限删除评论");
        }
        if (!articleComment.getArticleId().equals(articleId)) {
            log.warn("评论不属于文章: {}", commentId);
            throw new IllegalArgumentException("评论不属于文章");
        }
        int deleteCount;
        if (articleComment.getRootCommentId() == null) {
            deleteCount = articleCommentMapper.delete(new LambdaQueryWrapper<ArticleComment>()
                    .eq(ArticleComment::getArticleId, articleId)
                    .and(wrapper -> wrapper.eq(ArticleComment::getId, commentId)
                            .or().eq(ArticleComment::getRootCommentId, commentId)));
            articleCommentMapper.decrementReplyCount(commentId);
        } else {
            deleteCount = articleCommentMapper.delete(new LambdaQueryWrapper<ArticleComment>()
                    .eq(ArticleComment::getArticleId, articleId)
                    .eq(ArticleComment::getId, commentId));
        }
        if (articleStatsMapper.decrementCommentCount(articleId, deleteCount) != 1) {
            throw new RuntimeException("评论已删除");
        }
        ArticleStats articleStats = articleStatsMapper.selectOne(new QueryWrapper<ArticleStats>().eq("article_id", articleId));
        return CommentDeleteVO.builder()
                .articleId(articleId.toString())
                .commentId(commentId.toString())
                .commentCount(articleStats.getCommentCount())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateArticle(Long id, ArticlePublishDTO articleUpdateDTO) {
        Article article = articleMapper.selectById(id);
        if (article == null) {
            log.warn("文章不存在: {}", id);
            throw new IllegalArgumentException("文章不存在");
        }
        if (!UserContext.getUserContext().getId().equals(article.getAuthorId())) {
            log.warn("无权限更新文章: {}", id);
            throw new IllegalArgumentException("无权限更新文章");
        }
        String body = articleUpdateDTO.getBody();
        if (body == null || body.isEmpty()) {
            throw new IllegalArgumentException("文章内容不能为空");
        }
        body = body.replace("\r\n", "\n").replace('\r', '\n');
        if (!checkImageIsAvailable(body, articleUpdateDTO.getBodyImages())) {
            throw new IllegalArgumentException("图片行号必须在 0 到正文总行数之间");
        }
        LambdaUpdateWrapper<Article> lambdaUpdateWrapper = new LambdaUpdateWrapper<>();
        lambdaUpdateWrapper.set(StringUtils.isNotBlank(articleUpdateDTO.getTitle()), Article::getTitle, trim(articleUpdateDTO.getTitle()));
        lambdaUpdateWrapper.set(StringUtils.isNotBlank(articleUpdateDTO.getSummary()), Article::getSummary, trim(articleUpdateDTO.getSummary()));
        lambdaUpdateWrapper.set(StringUtils.isNotBlank(articleUpdateDTO.getCoverImagePath()), Article::getCoverImagePath, articleUpdateDTO.getCoverImagePath());
        lambdaUpdateWrapper.eq(Article::getId, id);
        if (articleMapper.update(null, lambdaUpdateWrapper) != 1) {
            throw new RuntimeException("文章已更新");
        }
        if (StringUtils.isNotBlank(articleUpdateDTO.getBody())) {
            articleContentMapper.updateContent(body, id);
        }
        if (articleUpdateDTO.getBodyImages() != null && !articleUpdateDTO.getBodyImages().isEmpty()) {
            articleBodyImageMapper.delete(new QueryWrapper<ArticleBodyImage>().eq("article_id", id));
            List<ArticleBodyImage> articleBodyImageList = articleUpdateDTO.getBodyImages().stream().map(bodyImage -> ArticleBodyImage.builder().articleId(id)
                    .afterLine(bodyImage.getAfterLine())
                    .sortOrder(bodyImage.getSortOrder())
                    .imagePath(bodyImage.getImagePath()).build()).collect(Collectors.toList());
            articleBodyImageMapper.batchInsert(articleBodyImageList);
        }
        UpdateRequest updateRequest = new UpdateRequest(ElasticsearchConstant.ARTICLE_INDEX_NAME, id.toString());
        updateRequest.doc("title", trim(articleUpdateDTO.getTitle()));
        updateRequest.doc("articlePrefix", articlePrefix(body));
        updateRequest.doc("coverImagePath", articleUpdateDTO.getCoverImagePath());
        updateRequest.doc("summary", trim(articleUpdateDTO.getSummary()));
        try {
            restHighLevelClient.update(updateRequest, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public ArticleHistoryFeed getArticleHistory(Integer size, String cursor) {
        if (size == null || size <= 0 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Invalid page size");
        }
        Long currentUserId = UserContext.getUserContext().getId();
        String key = RedisKeyConstant.USER_ARTICLE_HISTORY + currentUserId.toString();
        double before = cursor == null ? Double.POSITIVE_INFINITY : Double.parseDouble(cursor);
        List<String> articleIds = new ArrayList<>();
        Map<String, Double> typedTupleMap = new HashMap<>();
        List<String> removedArticles = new ArrayList<>();
        while (articleIds.size() < size + 1) {
            int toFetch = size + 1 - articleIds.size();
            int offset = toFetch == size + 1 ? 0 : 1;
            Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet().reverseRangeByScoreWithScores(key, 0, before, offset, toFetch);
            if (typedTuples == null || typedTuples.isEmpty()) break;
            Set<Long> articleIdSet = new HashSet<>();
            for (ZSetOperations.TypedTuple<String> typedTuple : typedTuples) {
                typedTupleMap.put(typedTuple.getValue(), typedTuple.getScore());
                articleIdSet.add(Long.parseLong(Objects.requireNonNull(typedTuple.getValue())));
            }
            List<Article> articleList = articleMapper.selectList(new LambdaQueryWrapper<Article>().select(Article::getId).in(Article::getId, articleIdSet));
            Set<String> existingIds = articleList.stream().map(article -> article.getId().toString()).collect(Collectors.toSet());
            int count = 0;
            for (ZSetOperations.TypedTuple<String> typedTuple : typedTuples) {
                if (existingIds.contains(typedTuple.getValue())) {
                    articleIds.add(typedTuple.getValue());
                } else {
                    removedArticles.add(typedTuple.getValue());
                    count++;
                }
            }
            if (count == 0 && articleIds.size() < size + 1) break;
            before = typedTuples.stream().map(ZSetOperations.TypedTuple::getScore).filter(Objects::nonNull).min(Double::compare).orElse(Double.POSITIVE_INFINITY);
        }
        if (!removedArticles.isEmpty()) {
            stringRedisTemplate.opsForZSet().remove(key, removedArticles.toArray());
        }
        if (articleIds.isEmpty()) {
            return ArticleHistoryFeed.builder().items(Collections.emptyList()).nextCursor(null).hasMore(false).build();
        }
        boolean hasMore = articleIds.size() > size;
        String nextCursor = hasMore ? String.valueOf(typedTupleMap.get(articleIds.get(articleIds.size() - 1))) : null;
        if (hasMore) {
            articleIds.remove(articleIds.size() - 1);
        }
        try {
            List<ArticleToElasticsearchVO> articleToElasticsearchVOList = loadFeedDocuments(articleIds);
            List<ArticleHistoryVO> items = articleToElasticsearchVOList.stream().map(articleToElasticsearchVO -> ArticleHistoryVO.builder().id(articleToElasticsearchVO.getId())
                    .authorId(articleToElasticsearchVO.getAuthorId())
                    .authorNickname(articleToElasticsearchVO.getAuthorNickname())
                    .title(articleToElasticsearchVO.getTitle())
                    .summary(articleToElasticsearchVO.getSummary())
                    .articlePrefix(articleToElasticsearchVO.getArticlePrefix())
                    .publishedAt(articleToElasticsearchVO.getPublishedAt())
                    .coverImagePath(articleToElasticsearchVO.getCoverImagePath())
                    .likeCount(articleToElasticsearchVO.getLikeCount())
                    .commentCount(articleToElasticsearchVO.getCommentCount())
                    .favoriteCount(articleToElasticsearchVO.getFavoriteCount())
                    .viewedAt(Instant.ofEpochMilli(typedTupleMap.get(articleToElasticsearchVO.getId()).longValue()).toString())
                    .build()).collect(Collectors.toList());
            return ArticleHistoryFeed.builder().items(items).nextCursor(nextCursor).hasMore(hasMore).build();
        } catch (IOException e) {
            throw new RuntimeException("Failed to load feed documents");
        }
    }

    static SearchSourceBuilder authorArticleSource(long authorId, int size, FeedCursor before) {
        SearchSourceBuilder source = new SearchSourceBuilder()
                .query(QueryBuilders.termQuery("authorId", Long.toString(authorId)))
                .sort("publishedAt", SortOrder.DESC)
                .sort("id", SortOrder.DESC)
                .size(size + 1);
        if (before != null) {
            source.searchAfter(new Object[]{before.getTime(), Long.toString(before.getId())});
        }
        return source;
    }

    private NavigableSet<FeedCursor> readInbox(long viewer, FeedCursor before) {
        // 收件箱最多 1000 条。包含游标同毫秒的所有成员，再按数字 ID 排序和过滤。
        double max = before == null ? Double.POSITIVE_INFINITY : before.getTime();
        Set<ZSetOperations.TypedTuple<String>> rows = stringRedisTemplate.opsForZSet()
                .reverseRangeByScoreWithScores(RedisKeyConstant.USER_FOLLOW_ARTICLE_KEY + viewer, 0, max);
        NavigableSet<FeedCursor> inbox = new TreeSet<>();
        addCandidates(inbox, rows, before);
        return inbox;
    }

    private void addCandidates(NavigableSet<FeedCursor> candidates,
                               Set<ZSetOperations.TypedTuple<String>> rows, FeedCursor before) {
        if (rows == null) return;
        for (ZSetOperations.TypedTuple<String> row : rows) {
            if (row == null || row.getScore() == null || row.getValue() == null) continue;
            long id;
            try {
                id = Long.parseLong(row.getValue());
            } catch (NumberFormatException ignored) {
                continue;
            }
            FeedCursor key = new FeedCursor(row.getScore().longValue(), id);
            if (before == null || key.compareTo(before) > 0) candidates.add(key);
        }
    }

    @SuppressWarnings("unchecked")
    private NavigableSet<FeedCursor> verifiedArticles(long viewer, FeedCursor before, int limit) {
        Set<String> authors = stringRedisTemplate.opsForSet().members(RedisKeyConstant.USER_FOLLOW_VERIFY_KEY + viewer);
        NavigableSet<FeedCursor> articles = new TreeSet<>();
        if (authors == null || authors.isEmpty()) return articles;

        double max = before == null ? Double.POSITIVE_INFINITY : before.getTime() - 1;
        List<Object> results = stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (String author : authors) {
                byte[] key = (RedisKeyConstant.VERIFIED_AUTHOR_ARTICLES_KEY + author).getBytes(StandardCharsets.UTF_8);
                // 单独取游标所在毫秒，避免已展示的 ID 占满 LIMIT，漏掉更早的文章。
                if (before != null) {
                    connection.zRevRangeByScoreWithScores(key, before.getTime(), before.getTime());
                }
                connection.zRevRangeByScoreWithScores(key, 0, max, 0, limit);
            }
            return null;
        });
        for (Object result : results) {
            addCandidates(articles, (Set<ZSetOperations.TypedTuple<String>>) result, before);
        }
        return articles;
    }

    List<ArticleToElasticsearchVO> loadFeedDocuments(List<String> ids) throws IOException {
        MultiGetRequest request = new MultiGetRequest();
        ids.forEach(id -> request.add(ElasticsearchConstant.ARTICLE_INDEX_NAME, id));
        MultiGetResponse response = restHighLevelClient.mget(request, RequestOptions.DEFAULT);
        List<ArticleToElasticsearchVO> documents = new ArrayList<>();
        for (MultiGetItemResponse item : response.getResponses()) {
            if (item.isFailed()) throw new IOException("读取文章索引失败: " + item.getId());
            if (!item.getResponse().isExists()) continue;
            documents.add(JSON.parseObject(item.getResponse().getSourceAsString(), ArticleToElasticsearchVO.class));
        }
        return documents;
    }

    private ArticleSearchVO queryArticles(QueryBuilder match, Integer page, Integer size) {
        if (page == null || page < 1) {
            throw new IllegalArgumentException("页码不能为空或者小于1");
        }
        if (size == null || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("页大小不能为空或者小于1，或者大于" + MAX_PAGE_SIZE);
        }
        long offset = (long) (page - 1) * size;
        if (offset >= MAX_SEARCH_RESULT) {
            return ArticleSearchVO.builder().items(Collections.emptyList()).hasMore(false).build();
        }
        int fetchSize = Math.min(size + 1, MAX_SEARCH_RESULT - (int) offset);

        SearchSourceBuilder sourceBuilder = articleSearchSource(match).from((int) offset).size(fetchSize);
        try {
            SearchResponse response = restHighLevelClient.search(new SearchRequest(new String[]{ElasticsearchConstant.ARTICLE_INDEX_NAME}, sourceBuilder), RequestOptions.DEFAULT);
            List<ArticleToElasticsearchVO> articleList = extract(response);
            boolean hasMore = articleList.size() > size;
            if (hasMore) {
                articleList.remove(articleList.size() - 1);
            }
            return ArticleSearchVO.builder().items(articleList).hasMore(hasMore).build();
        } catch (IOException e) {
            log.error("文章搜索失败", e);
            throw new RuntimeException("文章搜索失败, 请稍后重试");
        }
    }

    static SearchSourceBuilder articleSearchSource(QueryBuilder match) {
        FunctionScoreQueryBuilder.FilterFunctionBuilder[] functions = {
                engagementScore("likeCount", LIKE_SCORE_WEIGHT),
                engagementScore("favoriteCount", FAVORITE_SCORE_WEIGHT),
                engagementScore("commentCount", COMMENT_SCORE_WEIGHT)
        };
        // 首页与搜索共用互动加分，首页所有文章的基础分相同。
        FunctionScoreQueryBuilder query = QueryBuilders.functionScoreQuery(match, functions)
                .scoreMode(FunctionScoreQuery.ScoreMode.SUM)
                .boostMode(CombineFunction.SUM)
                .maxBoost(MAX_ENGAGEMENT_BOOST);
        return new SearchSourceBuilder().query(query)
                .sort("_score", SortOrder.DESC)
                .sort("id", SortOrder.DESC);
    }

    private static FunctionScoreQueryBuilder.FilterFunctionBuilder engagementScore(String field, float weight) {
        return new FunctionScoreQueryBuilder.FilterFunctionBuilder(
                ScoreFunctionBuilders.fieldValueFactorFunction(field)
                        .modifier(FieldValueFactorFunction.Modifier.LN1P)
                        .missing(0)
                        .setWeight(weight));
    }

    private List<ArticleToElasticsearchVO> extract (SearchResponse response) {
        SearchHits searchHits = response.getHits();
        if (searchHits == null) {
            return Collections.emptyList();
        }
        if (searchHits.getTotalHits() != null) {
            log.info("文章搜索条数: {}", searchHits.getTotalHits().value);
        }
        List<ArticleToElasticsearchVO> articleList = new ArrayList<>();
        SearchHit[] hits = searchHits.getHits();
        if (hits != null) {
            for (SearchHit hit : hits) {
                String sourceAsString = hit.getSourceAsString();
                ArticleToElasticsearchVO articleToElasticsearchVO = JSON.parseObject(sourceAsString, ArticleToElasticsearchVO.class);
                articleList.add(articleToElasticsearchVO);
            }
        }
        return articleList;
    }

    // 提交后再发送，避免消费者读取不到新文章。相同作者的消息进入同一分区。
    @TransactionalEventListener
    public void sendPublication(ArticleToElasticsearchVO article) {
        kafkaTemplate.send(KafkaConstant.ARTICLE_PUBLISH_TOPIC_NAME, article.getAuthorId(), JSON.toJSONString(article))
                .addCallback(result -> {}, error -> log.error("文章发布消息发送失败 articleId={}", article.getId(), error));
    }

    // 评论计数提交后再通知消费者，同一篇文章的评论和回复使用相同的分区键。
    @TransactionalEventListener
    public void sendCommentPublication(ArticleComment comment) {
        kafkaTemplate.send(KafkaConstant.COMMENT_PUBLISH_TOPIC_NAME,
                        comment.getArticleId().toString(), comment.getId().toString())
                .addCallback(result -> {}, error -> log.error("评论消息发送失败 articleId={} commentId={}",
                        comment.getArticleId(), comment.getId(), error));
    }

    @TransactionalEventListener
    public void sendArticleLike(ArticleLike articleLike) {
        String articleId = articleLike.getArticleId().toString();
        kafkaTemplate.send(KafkaConstant.ARTICLE_LIKE_TOPIC_NAME, articleId, articleId)
                .addCallback(result -> {}, error -> log.error("文章点赞消息发送失败 articleId={}", articleId, error));
    }

    // 收藏和取消收藏提交后，同一篇文章使用相同的分区键。
    @TransactionalEventListener
    public void sendArticleFavorite(ArticleFavorite articleFavorite) {
        String articleId = articleFavorite.getArticleId().toString();
        kafkaTemplate.send(KafkaConstant.ARTICLE_FAVORITE_TOPIC_NAME, articleId, articleId)
                .addCallback(result -> {}, error -> log.error("文章收藏消息发送失败 articleId={}", articleId, error));
    }

    // 通知提交后再通知消费者
    @TransactionalEventListener
    public void sendNotification(NotificationMessage notificationMessage) {
        kafkaTemplate.send(KafkaConstant.NOTIFICATION_TOPIC_NAME, notificationMessage.getReceiverUserId().toString(), JSON.toJSONString(notificationMessage))
                .addCallback(result -> {}, error -> log.error("通知消息发送失败 eventId={} receiverUserId={}",
                        notificationMessage.getEventId(), notificationMessage.getReceiverUserId(), error));
    }

    private boolean checkComment (ArticleCommentDTO articleCommentDTO) {
        int length = articleCommentDTO.getContent().length();
        if (length == 0 || length > 1000) {
            return false;
        }
        List<ArticleCommentDTO.Mentions> mentions = articleCommentDTO.getMentions();
        Set<String> mentionSet = new HashSet<>();
        if (mentions != null && !mentions.isEmpty()) {
            if (mentions.size() > 5) {
                return false;
            }
            for (ArticleCommentDTO.Mentions mention : mentions) {
                if (mention.getUserId().equals(UserContext.getUserContext().getId().toString())) {
                    return false;
                }
                if (mentionSet.contains(mention.getUserId())) {
                    return false;
                }
                mentionSet.add(mention.getUserId());
            }
        }
        return true;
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
