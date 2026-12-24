package com.wjh.knowledge.compilation.article.vo;

import com.wjh.knowledge.compilation.article.entity.Article;
import lombok.Value;

import java.time.ZoneId;

@Value
public class FeedCursor implements Comparable<FeedCursor> {
    long time;
    long id;

    public static FeedCursor parse(String value) {
        if (value == null) return null;
        if (!value.matches("[0-9]{1,13}:[1-9][0-9]{0,18}")) {
            throw new IllegalArgumentException("游标无效");
        }
        int separator = value.indexOf(':');
        return new FeedCursor(Long.parseLong(value.substring(0, separator)), Long.parseLong(value.substring(separator + 1)));
    }

    public static FeedCursor from(Article article) {
        long time = article.getPublishedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return new FeedCursor(time, article.getId());
    }

    public String encode() {
        return time + ":" + id;
    }

    @Override
    public int compareTo(FeedCursor other) {
        int byTime = Long.compare(other.time, time);
        return byTime != 0 ? byTime : Long.compare(other.id, id);
    }
}
