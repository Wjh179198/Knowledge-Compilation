package com.wjh.knowledge.compilation.gateway.filter;

import org.junit.Test;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class SearchAccessTest {
    @Test
    public void anonymousGetOnlyAllowsNumericArticleDetail() {
        for (String path : new String[]{"42", "42/comments", "42/comments?size=20&rootCommentId=301", "42/comments/1",
                "0/comments", "search/comments", "42/articleIds", "search", "feed", "publish"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/knowledge/compilation/article/" + path));
            filter.filter(exchange, forwarded -> {
                forwarded.getResponse().setStatusCode(HttpStatus.OK);
                return forwarded.getResponse().setComplete();
            }).block();
            assertEquals(path, "42".equals(path) ? HttpStatus.OK : HttpStatus.UNAUTHORIZED,
                    exchange.getResponse().getStatusCode());
        }
    }

    private final GatewayFilter filter = new TokenValidateGatewayFilterFactory(null)
            .apply(new TokenValidateGatewayFilterFactory.Config());

    @Test
    public void anonymousRequestsCanOnlyReadTheHomeListAmongTheseRoutes() {
        for (String route : new String[]{"article/list", "article/search", "user/search", "article/publish", "article/42/comments"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                    .post("/knowledge/compilation/" + route + "?page=1&size=20")
                    .header("X-User-Context", "untrusted"));
            filter.filter(exchange, forwarded -> {
                assertNull(forwarded.getRequest().getHeaders().getFirst("X-User-Context"));
                forwarded.getResponse().setStatusCode(HttpStatus.OK);
                return forwarded.getResponse().setComplete();
            }).block();
            assertEquals(route, route.equals("article/list") ? HttpStatus.OK : HttpStatus.UNAUTHORIZED,
                    exchange.getResponse().getStatusCode());
        }
    }
}
