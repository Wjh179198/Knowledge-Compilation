package com.wjh.knowledge.compilation.article;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.wjh.knowledge.compilation.article.entity.ArticleBodyImage;
import com.wjh.knowledge.compilation.article.entity.ArticleContent;
import com.wjh.knowledge.compilation.article.entity.ArticleStats;
import com.wjh.knowledge.compilation.article.mapper.ArticleBodyImageMapper;
import org.apache.ibatis.session.SqlSession;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ArticleMapperTest {
    @Test
    public void registersCrudWithCorrectPrimaryKeys() {
        MybatisConfiguration config = new MybatisConfiguration();
        new MybatisSqlSessionFactoryBuilder().build(config);
        config.addMappers(ArticleBodyImageMapper.class.getPackage().getName());
        assertEquals(8, config.getMapperRegistry().getMappers().size());
        for (Class<?> mapper : config.getMapperRegistry().getMappers()) {
            String prefix = mapper.getName() + ".";
            for (String method : new String[]{"insert", "selectList", "update", "delete"}) {
                assertTrue(prefix + method, config.hasStatement(prefix + method));
            }
        }
        assertEquals("article_id", TableInfoHelper.getTableInfo(ArticleContent.class).getKeyColumn());
        assertEquals("article_id", TableInfoHelper.getTableInfo(ArticleStats.class).getKeyColumn());
        assertTrue(!TableInfoHelper.getTableInfo(ArticleBodyImage.class).havePK());

        SqlSession session = mock(SqlSession.class, invocation -> {
            Object[] args = invocation.getArguments();
            if (args.length == 2 && args[0] instanceof String) {
                String sql = config.getMappedStatement((String) args[0]).getBoundSql(args[1])
                        .getSql().replaceAll("\\s+", " ");
                if ("delete".equals(invocation.getMethod().getName())) {
                    assertTrue(sql, sql.contains("article_id = ? AND after_line = ? AND sort_order = ?"));
                    return 1;
                }
                assertTrue(sql, sql.contains("article_id = ?"));
                assertTrue(sql, sql.contains("ORDER BY after_line ASC,sort_order ASC"));
                return java.util.Collections.emptyList();
            }
            return null;
        });
        when(session.getConfiguration()).thenReturn(config);
        ArticleBodyImageMapper images = config.getMapper(ArticleBodyImageMapper.class, session);
        assertTrue(images.selectByArticleId(1L).isEmpty());
        assertEquals(1, images.deleteAt(1L, 0, 1));
    }
}
