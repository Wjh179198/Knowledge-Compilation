package com.wjh.knowledge.compilation.article.service.impl;

import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO.BodyImage;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static com.wjh.knowledge.compilation.article.service.impl.ArticleServiceImpl.checkImageIsAvailable;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ArticleImageLineTest {
    private BodyImage image(Integer line) {
        BodyImage image = new BodyImage();
        image.setAfterLine(line);
        return image;
    }

    @Test
    public void allowsNoImagesAndBothEndsOfOneLine() {
        assertTrue(checkImageIsAvailable("a", null));
        assertTrue(checkImageIsAvailable("a", Collections.emptyList()));
        assertTrue(checkImageIsAvailable("a", Arrays.asList(image(0), image(1))));
    }

    @Test
    public void countsBlankAndTrailingLinesAndAllowsMultipleImagesAtOnePosition() {
        String body = "a\n\nb\n";
        assertTrue(checkImageIsAvailable(body, Arrays.asList(image(2), image(2), image(4))));
        assertFalse(checkImageIsAvailable(body, Arrays.asList(image(1), image(5))));
    }

    @Test
    public void rejectsMissingOrNegativePositions() {
        assertFalse(checkImageIsAvailable("a", Collections.singletonList(null)));
        assertFalse(checkImageIsAvailable("a", Collections.singletonList(image(null))));
        assertFalse(checkImageIsAvailable("a", Collections.singletonList(image(-1))));
    }
}
