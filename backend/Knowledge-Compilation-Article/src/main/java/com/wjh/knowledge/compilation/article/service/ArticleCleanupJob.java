package com.wjh.knowledge.compilation.article.service;

import com.wjh.knowledge.compilation.article.mapper.ArticleCleanupMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Component
public class ArticleCleanupJob {
    private static final int BATCH_SIZE = 1000;

    private static final int MAX_BATCHES = 10;

    private final ArticleCleanupMapper mapper;

    private final TransactionTemplate transaction;

    public ArticleCleanupJob(ArticleCleanupMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Scheduled(fixedDelayString = "${article.cleanup.delay-ms:1000}")
    public void run() {
        for (int i = 0; i < MAX_BATCHES; i++) {
            AtomicReference<Long> current = new AtomicReference<>();
            try {
                transaction.execute(status -> {
                    Long id = mapper.lockNext();
                    if (id == null) return null;
                    current.set(id);
                    cleanBatch(id);
                    return null;
                });
                if (current.get() == null) return;
            } catch (RuntimeException failure) {
                log.error("文章分批清理失败 articleId={}", current.get(), failure);
                if (current.get() == null) return;
                // 本批事务已回滚，在事务外延迟重试，避免阻塞其他文章。
                mapper.retryLater(current.get());
            }
        }
    }

    // 三张表共用一个批次上限。已提交的行不再出现，无需记录分页游标。
    private void cleanBatch(long id) {
        int remaining = BATCH_SIZE - mapper.deleteLikes(id, BATCH_SIZE);
        if (remaining > 0) remaining -= mapper.deleteFavorites(id, remaining);
        if (remaining > 0) remaining -= mapper.deleteComments(id, remaining);
        if (remaining > 0) {
            mapper.finish(id);
        } else {
            mapper.requeue(id);
        }
    }
}
