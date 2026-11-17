package com.enterprise.brain.task.po.adapter.kingdee;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 测试用的假金蝶 ERP —— 通过 ClientHttpRequestFactory 拦截所有 HTTP 请求，
 * 不依赖真实网络，且线程安全（支持并发登录的单飞锁测试）。
 */
class StubErpServer implements ClientHttpRequestFactory {

    /** 一次响应 */
    record StubResponse(int status, String body, List<String> setCookies) {
        static StubResponse ok(String body, String... cookies) {
            return new StubResponse(200, body, List.of(cookies));
        }

        static StubResponse error(String body) {
            return new StubResponse(200, body, List.of());
        }
    }

    /** 请求处理器 */
    interface Handler {
        StubResponse handle(String url, String requestBody, HttpHeaders requestHeaders) throws IOException;
    }

    private final List<String> urls = Collections.synchronizedList(new ArrayList<>());
    private volatile Handler handler = (url, body, headers) -> StubResponse.ok("{}");

    void setHandler(Handler handler) {
        this.handler = handler;
    }

    /** 所有请求过的 URL（按顺序） */
    List<String> urls() {
        synchronized (urls) {
            return new ArrayList<>(urls);
        }
    }

    /** 统计 URL 包含指定片段的请求次数 */
    int count(String pathFragment) {
        synchronized (urls) {
            return (int) urls.stream().filter(u -> u.contains(pathFragment)).count();
        }
    }

    /** 最近一次请求的 body */
    String lastBodyContaining(String pathFragment) {
        synchronized (requestBodies) {
            for (int i = requestBodies.size() - 1; i >= 0; i--) {
                if (requestUrls.get(i).contains(pathFragment)) {
                    return requestBodies.get(i);
                }
            }
        }
        return null;
    }

    private final List<String> requestBodies = Collections.synchronizedList(new ArrayList<>());
    private final List<String> requestUrls = Collections.synchronizedList(new ArrayList<>());

    @Override
    public ClientHttpRequest createRequest(URI uri, HttpMethod httpMethod) {
        urls.add(uri.toString());
        return new MockClientHttpRequest(httpMethod, uri) {
            @Override
            protected ClientHttpResponse executeInternal() throws IOException {
                String body = getBodyAsString();
                requestUrls.add(uri.toString());
                requestBodies.add(body);

                StubResponse stub = handler.handle(uri.toString(), body, getHeaders());

                MockClientHttpResponse response = new MockClientHttpResponse(
                        stub.body() == null ? new byte[0] : stub.body().getBytes(StandardCharsets.UTF_8),
                        HttpStatus.valueOf(stub.status()));
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                for (String cookie : stub.setCookies()) {
                    response.getHeaders().add(HttpHeaders.SET_COOKIE, cookie);
                }
                return response;
            }
        };
    }
}
